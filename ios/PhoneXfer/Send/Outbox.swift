import Foundation

/// What one hand-pick put in the queue, and what was left out for being too big.
struct Picked {
    let added: Int
    let skipped: Int

    static let none = Picked(added: 0, skipped: 0)
}

/// Hand-picked files are copied in here first: a security-scoped URL does not
/// survive a relaunch, and the queue has to still make sense after one. A copy
/// is dropped as soon as the receiver has acknowledged it.
enum Outbox {
    /// Loose picks have no folder of their own, so they land side by side.
    static let looseFolder = "Files"

    static let folder = URL.applicationSupportDirectory
        .appending(path: "phonexfer/outbox", directoryHint: .isDirectory)

    static func url(for name: String) -> URL { folder.appending(path: name) }

    static func remove(_ name: String) {
        try? FileManager.default.removeItem(at: url(for: name))
    }

    static func exists(_ name: String) -> Bool {
        FileManager.default.fileExists(atPath: url(for: name).path)
    }

    enum Staged {
        case ready(PhotoRow)
        case noRoom
        case failed
    }

    /// A copy needs room for itself, so that — not a fixed ceiling — is the limit.
    static func hasRoom(for size: Int64) -> Bool {
        let values = try? URL.applicationSupportDirectory
            .resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        guard let available = values?.volumeAvailableCapacityForImportantUsage else { return true }
        return available - Proto.spaceReserveBytes > size
    }

    static func stage(_ source: URL, album: String) -> Staged {
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }
        let values = try? source.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey])
        let size = Int64(values?.fileSize ?? 0)
        guard size > 0 else { return .failed }
        guard size <= Proto.maxBytes, hasRoom(for: size) else { return .noRoom }
        let name = UUID().uuidString
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        do {
            try FileManager.default.copyItem(at: source, to: url(for: name))
        } catch {
            return .failed
        }
        let modified = values?.contentModificationDate ?? Date()
        return .ready(
            PhotoRow(
                assetId: name,
                filename: safeFileName(source.lastPathComponent, fallback: fallbackFileName),
                album: safeAlbumName(album.isEmpty ? looseFolder : album),
                size: size,
                dateTaken: modified.timeIntervalSince1970,
                sha256: nil,
                status: PhotoStatus.pending,
                lastError: nil,
                kind: ItemKind.file,
            ),
        )
    }

    static func stage(
        files urls: [URL],
        isCancelled: @Sendable () -> Bool = { false },
    ) -> ([PhotoRow], Int) {
        var rows: [PhotoRow] = []
        var skipped = 0
        for url in urls {
            if isCancelled() || Task.isCancelled {
                rows.forEach { remove($0.assetId) }
                return ([], 0)
            }
            switch stage(url, album: looseFolder) {
            case let .ready(row): rows.append(row)
            case .noRoom: skipped += 1
            case .failed: break
            }
        }
        return (rows, skipped)
    }

    /// Subfolders keep their own name, since a receiver folder cannot nest.
    static func stage(
        folder root: URL,
        isCancelled: @Sendable () -> Bool = { false },
    ) -> ([PhotoRow], Int) {
        let scoped = root.startAccessingSecurityScopedResource()
        defer { if scoped { root.stopAccessingSecurityScopedResource() } }
        guard let walker = FileManager.default.enumerator(
            at: root,
            includingPropertiesForKeys: [.isDirectoryKey],
            options: [.skipsHiddenFiles],
        ) else {
            return ([], 0)
        }
        var rows: [PhotoRow] = []
        var skipped = 0
        for case let url as URL in walker {
            if isCancelled() || Task.isCancelled {
                rows.forEach { remove($0.assetId) }
                return ([], 0)
            }
            let isDirectory = (try? url.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) ?? false
            if isDirectory { continue }
            switch stage(url, album: url.deletingLastPathComponent().lastPathComponent) {
            case let .ready(row): rows.append(row)
            case .noRoom: skipped += 1
            case .failed: break
            }
        }
        return (rows, skipped)
    }
}
