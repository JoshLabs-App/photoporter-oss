import Photos
import SwiftUI
import UIKit

/// The one item on the wire right now. Every item is read twice, once to hash
/// and once to send, so the phase says which pass the bytes belong to.
struct Transfer {
    let name: String
    let done: Int64
    let total: Int64
    let hashing: Bool

    var fraction: Double {
        total <= 0 ? 0 : min(1, max(0, Double(done) / Double(total)))
    }
}

/// A pass reports every 64 KB from a background thread, far more often than the
/// screen can use. This forwards a few a second, plus the last one, which is
/// what puts the bar at full.
private final class ProgressSink: @unchecked Sendable {
    private static let gap: TimeInterval = 0.2

    private let total: Int64
    private let publish: @Sendable (Int64) -> Void
    private let lock = NSLock()
    private var last = Date.distantPast

    init(total: Int64, publish: @escaping @Sendable (Int64) -> Void) {
        self.total = total
        self.publish = publish
    }

    func report(_ done: Int64) {
        let forward = lock.withLock { () -> Bool in
            let now = Date()
            guard done >= total || now.timeIntervalSince(last) >= ProgressSink.gap else {
                return false
            }
            last = now
            return true
        }
        if forward { publish(done) }
    }
}

/// Mirrors the Android `SendService` loop, minus the foreground service: on iOS
/// the app has to stay on screen, so the loop lives with the view instead.
@MainActor
final class SendModel: ObservableObject {
    @Published var statusText = ""
    /// Nil between items: the send screen falls back to the queue count.
    @Published var transfer: Transfer?
    @Published var running = false
    @Published var pendingCount = 0
    @Published var pendingFileCount = 0
    @Published var sentCount = 0
    @Published var deletedCount = 0
    @Published var rows: [PhotoRow] = []
    @Published var tab = PhotoStatus.pending
    @Published var access = PHPhotoLibrary.authorizationStatus(for: .readWrite)
    /// What the last hand-pick added, shown until the next one.
    @Published var pickNote = ""
    @Published var stagingFiles = false
    /// Bumped whenever stored settings change, so the view reads them again.
    @Published var tick = 0

    let prefs = Prefs.shared
    private let ledger: Ledger
    private let gate = NetworkGate()
    private var loop: Task<Void, Never>?
    private var stagingTask: Task<([PhotoRow], Int), Never>?
    private var activeFileTask: Task<String, Error>?
    private var cancelFilesGen: UInt64 = 0
    private var autoDeleteTried = false

    private static let probeGap: TimeInterval = 30
    private static let rebindGap: TimeInterval = 15
    private static let listLimit = 200

    init() {
        let folder = URL.applicationSupportDirectory.appending(path: "phonexfer", directoryHint: .isDirectory)
        ledger = Ledger(url: folder.appending(path: "ledger.sqlite"))
    }

    var limitedAccess: Bool { access == .limited }
    var readyToSend: Bool { access == .authorized || access == .limited }

    func requestAccess() async {
        access = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        await refresh()
    }

    func start() {
        guard loop == nil, readyToSend else { return }
        running = true
        UIApplication.shared.isIdleTimerDisabled = true
        loop = Task { await runLoop() }
    }

    /// Backgrounding or locking the phone stops us; nothing runs unattended.
    func stop() {
        loop?.cancel()
        loop = nil
        activeFileTask?.cancel()
        activeFileTask = nil
        running = false
        UIApplication.shared.isIdleTimerDisabled = false
        statusText = ""
        transfer = nil
    }

    func refresh() async {
        pendingCount = await ledger.count(PhotoStatus.pending)
        pendingFileCount = await ledger.count(PhotoStatus.pending, kind: ItemKind.file)
        sentCount = await ledger.count(PhotoStatus.sent)
        deletedCount = await ledger.count(PhotoStatus.deleted)
        rows = await ledger.list(tab, limit: SendModel.listLimit)
    }

    func select(tab: String) async {
        self.tab = tab
        await refresh()
    }

    func savePairing(_ text: String) async {
        guard let pairing = Pairing.parse(text) else { return }
        prefs.destToken = pairing.token
        prefs.destHost = pairing.host
        prefs.destPort = pairing.port
        prefs.rememberPeer(token: pairing.token, name: "", host: pairing.host, port: pairing.port)
        tick += 1
        _ = await reachable()
        tick += 1
    }

    func selectPeer(_ token: String) {
        prefs.selectPeer(token: token)
        tick += 1
    }

    func toggleAutoDelete() {
        prefs.autoDelete.toggle()
        autoDeleteTried = false
        tick += 1
    }

    /// Changing the album set drops the queue but keeps sent/deleted history.
    func saveSources(_ albums: [(id: String, name: String)]) async {
        prefs.setSources(albums)
        await ledger.deletePending()
        tick += 1
        await scan()
        await refresh()
    }

    func deleteSent() async {
        // Only library photos are ours to delete; picked files are not.
        let ids = await ledger.ids(PhotoStatus.sent, kind: ItemKind.photo)
        let removed = await PhotoDelete.delete(assetIds: ids)
        for id in removed {
            await ledger.setStatus(id, PhotoStatus.deleted)
        }
        await refresh()
    }

    // MARK: - Hand-picked sends

    /// One shot: these go in the queue now and are not remembered as a source.
    func addFiles(_ urls: [URL]) async {
        guard !urls.isEmpty else { return }
        await enqueue { Outbox.stage(files: urls) }
    }

    func addFolder(_ url: URL) async {
        await enqueue { Outbox.stage(folder: url) }
    }

    func addPhotos(_ assetIds: [String]) async {
        guard !assetIds.isEmpty else { return }
        let known = await ledger.knownIds()
        let rows = await Task.detached {
            PhotoScan.rows(assetIds: assetIds, known: known)
        }.value
        await store(rows, skipped: 0)
    }

    /// Copying a folder in can take a while, so say something before it starts.
    private func enqueue(_ work: @Sendable @escaping () -> ([PhotoRow], Int)) async {
        let gen = cancelFilesGen
        stagingFiles = true
        pickNote = L("picked_working")
        let task = Task.detached(operation: work)
        stagingTask = task
        let (rows, skipped) = await task.value
        if stagingTask == task { stagingTask = nil }
        guard cancelFilesGen == gen else {
            rows.forEach { Outbox.remove($0.assetId) }
            return
        }
        stagingFiles = false
        await store(rows, skipped: skipped)
    }

    /// Cancels any in-flight or queued one-shot files/folders and drops their copies.
    func cancelPickedFiles() async {
        cancelFilesGen &+= 1
        stagingTask?.cancel()
        stagingTask = nil
        stagingFiles = false
        activeFileTask?.cancel()
        activeFileTask = nil
        let ids = await ledger.ids(PhotoStatus.pending, kind: ItemKind.file)
        await ledger.deletePendingFiles()
        for id in ids {
            Outbox.remove(id)
        }
        pickNote = ""
        transfer = nil
        await refresh()
    }

    private func store(_ rows: [PhotoRow], skipped: Int) async {
        await ledger.insertIgnore(rows)
        pickNote = skipped > 0
            ? L("picked_added", rows.count) + L("picked_skipped", skipped)
            : L("picked_added", rows.count)
        await refresh()
        start()
    }

    // MARK: - Loop

    private func runLoop() async {
        prefs.ensureWatchSince()
        await scan()
        await refresh()
        var nextProbe = Date.distantPast
        while !Task.isCancelled {
            if !prefs.destReady {
                statusText = L("notify_need_pair")
                await pause(2)
                continue
            }
            if !gate.allowed() {
                statusText = L("notify_need_net")
                await pause(2)
                continue
            }
            // The saved address goes stale on a new lease, and one mDNS round can
            // be lost, so keep checking instead of giving up after the first try.
            if Date() >= nextProbe {
                if !(await reachable()) { await rebind() }
                nextProbe = Date().addingTimeInterval(SendModel.probeGap)
            }
            await scan()
            guard let next = await ledger.nextPending() else {
                await drained()
                await pause(1.5)
                continue
            }
            statusText = L("notify_sending", next.filename)
            await sendOne(next)
            await refresh()
        }
    }

    private func drained() async {
        statusText = L("notify_idle", pendingCount)
        guard prefs.autoDelete, !autoDeleteTried, sentCount > 0 else { return }
        // One system prompt per drain: asking again every second would be rude.
        autoDeleteTried = true
        await deleteSent()
    }

    private func sendOne(_ row: PhotoRow) async {
        guard row.isPhoto else {
            await sendFile(row)
            return
        }
        do {
            let exported = try await PhotoExport.writeOriginal(assetId: row.assetId)
            defer {
                try? FileManager.default.removeItem(at: exported.url)
                transfer = nil
            }
            let url = exported.url
            let name = exported.filename
            let hashing = begin(name, total: exported.size, hashing: true)
            let sha = try await Task.detached {
                try Hashing.sha256Hex(fileAt: url) { hashing.report($0) }
            }.value
            let sending = begin(name, total: exported.size, hashing: false)
            let client = SendClient(host: prefs.destHost, port: prefs.destPort, token: prefs.destToken)
            try await client.putPhoto(
                fileURL: url,
                device: prefs.deviceName,
                filename: name,
                album: row.album,
                sha256: sha,
                onBytes: { sending.report($0) },
            )
            await ledger.setStatus(row.assetId, PhotoStatus.sent, sha256: sha, size: exported.size)
            autoDeleteTried = false
        } catch {
            await failed(row, error)
        }
    }

    private func sendFile(_ row: PhotoRow) async {
        let gen = cancelFilesGen
        let url = Outbox.url(for: row.assetId)
        // Without its copy the one shot can never happen, so it leaves the queue
        // instead of blocking everything behind it.
        guard Outbox.exists(row.assetId) else {
            await ledger.delete(row.assetId)
            return
        }
        defer {
            activeFileTask = nil
            transfer = nil
        }
        let hashing = begin(row.filename, total: row.size, hashing: true)
        let host = prefs.destHost
        let port = prefs.destPort
        let token = prefs.destToken
        let device = prefs.deviceName
        let filename = row.filename
        let album = row.album
        let size = row.size
        let task = Task<String, Error> { [weak self] in
            let hashTask = Task.detached {
                try Hashing.sha256Hex(fileAt: url) { hashing.report($0) }
            }
            let sha = try await withTaskCancellationHandler {
                try await hashTask.value
            } onCancel: {
                hashTask.cancel()
            }
            try Task.checkCancellation()
            let sending = self?.begin(filename, total: size, hashing: false)
            let client = SendClient(host: host, port: port, token: token)
            try await client.putFile(
                fileURL: url,
                device: device,
                filename: filename,
                folder: album,
                sha256: sha,
                onBytes: { sending?.report($0) },
            )
            return sha
        }
        activeFileTask = task
        do {
            let sha = try await task.value
            guard cancelFilesGen == gen else { return }
            await ledger.setStatus(row.assetId, PhotoStatus.sent, sha256: sha)
            Outbox.remove(row.assetId)
        } catch {
            if cancelFilesGen != gen || error is CancellationError || (error as? URLError)?.code == .cancelled {
                return
            }
            await failed(row, error)
        }
    }

    /// Puts the bar at the start of a pass and hands back what moves it along.
    /// A straggler from the pass before is dropped rather than pulling it back.
    private func begin(_ name: String, total: Int64, hashing: Bool) -> ProgressSink {
        transfer = Transfer(name: name, done: 0, total: total, hashing: hashing)
        return ProgressSink(total: total) { [weak self] done in
            Task { @MainActor in
                guard let self, let current = self.transfer,
                      current.name == name, current.hashing == hashing else { return }
                self.transfer = Transfer(name: name, done: done, total: total, hashing: hashing)
            }
        }
    }

    private func failed(_ row: PhotoRow, _ error: Error) async {
        let reason = String(String(describing: error).prefix(200))
        await ledger.setStatus(row.assetId, PhotoStatus.pending, error: reason)
        if !(await reachable()) { await rebind() }
        await pause(3)
    }

    private func scan() async {
        let watchSince = prefs.watchSince
        let albumIds = prefs.sourceAlbumIds
        let known = await ledger.knownIds()
        let found = await Task.detached {
            PhotoScan.newRows(watchSince: watchSince, albumIds: albumIds, known: known)
        }.value
        await ledger.insertIgnore(found)
    }

    private func reachable() async -> Bool {
        let client = SendClient(host: prefs.destHost, port: prefs.destPort, token: prefs.destToken)
        guard let name = await client.ping() else { return false }
        prefs.rememberPeer(token: prefs.destToken, name: name, host: prefs.destHost, port: prefs.destPort)
        tick += 1
        return true
    }

    /// Same token, new address: the receiver moved, the pairing did not.
    private var lastRebind = Date.distantPast

    private func rebind() async {
        guard Date().timeIntervalSince(lastRebind) >= SendModel.rebindGap else { return }
        lastRebind = Date()
        statusText = L("notify_finding")
        let token = prefs.destToken
        let candidates = await Discovery.find()
        let hit = await pickEndpoint(candidates) { endpoint in
            await SendClient(host: endpoint.host, port: endpoint.port, token: token).ping() != nil
        }
        guard let hit else { return }
        prefs.destHost = hit.host
        prefs.destPort = hit.port
        _ = await reachable()
    }

    private func pause(_ seconds: Double) async {
        try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
    }
}

func L(_ key: String, _ args: CVarArg...) -> String {
    let format = NSLocalizedString(key, comment: "")
    return args.isEmpty ? format : String(format: format, arguments: args)
}
