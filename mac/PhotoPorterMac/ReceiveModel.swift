import AppKit
import Combine
import Foundation
import SwiftUI

@MainActor
final class ReceiveModel: ObservableObject {
    @Published private(set) var ip = "—"
    @Published private(set) var receivedCount = 0
    @Published private(set) var inbox = Inbox(folders: [], recent: [])
    @Published private(set) var pairingCode = ""
    @Published private(set) var qrImage: Image?

    private let prefs = ReceivePrefs.shared
    private var server: ReceiveServer?
    private var bonjour = BonjourRegister()
    private var refreshTask: Task<Void, Never>?

    /// The inbox belongs to the app, not to the window. A window-owned model is
    /// released the moment the window closes, which tore down the listener and
    /// left senders stuck on a port nobody was reading.
    static let shared = ReceiveModel()

    var deviceName: String { prefs.deviceName }
    var port: Int { prefs.receivePort }

    private init() {
        Task { @MainActor in self.start() }
    }

    func start() {
        ip = NetworkGate.localIpv4() ?? "—"
        receivedCount = prefs.receivedCount
        refreshPairingCode()

        server?.stop()
        let srv = ReceiveServer(
            token: prefs.receiveToken,
            port: port,
            device: prefs.deviceName,
        ) { [weak self] in
            Task { @MainActor in self?.onReceived() }
        }
        server = srv
        srv.start()
        bonjour.start(name: prefs.deviceName, port: port)
        refreshInbox()

        refreshTask?.cancel()
        refreshTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                self?.tick()
            }
        }
    }

    func stop() {
        refreshTask?.cancel()
        refreshTask = nil
        server?.stop()
        server = nil
        bonjour.stop()
    }

    private func tick() {
        let next = NetworkGate.localIpv4() ?? "—"
        guard next != ip else { return }
        ip = next
        refreshPairingCode()
    }

    private func refreshPairingCode() {
        let next = Pairing(token: prefs.receiveToken, host: ip, port: port).encode()
        guard next != pairingCode else { return }
        pairingCode = next
        qrImage = QrCode.image(for: next)
    }

    private func onReceived() {
        prefs.bumpReceived()
        receivedCount = prefs.receivedCount
        refreshInbox()
    }

    private func refreshInbox() {
        inbox = InboxQuery.read()
    }

    func open(_ item: InboxItem) {
        NSWorkspace.shared.open(item.url)
    }

    func revealInFinder(at url: URL) {
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        NSWorkspace.shared.open(url)
    }

    func revealInFinder(_ item: InboxItem) {
        NSWorkspace.shared.activateFileViewerSelecting([item.url])
    }

    var inboxRoots: [InboxQuery.Root] { InboxQuery.inboxRoots() }
}
