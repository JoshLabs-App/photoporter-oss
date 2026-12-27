import Photos

enum PhotoExport {
    enum Failure: Error {
        case missingAsset
        case missingResource
        case writeFailed
        case noRoom(Int64)
        case tooBig(Int64)
    }

    struct Exported {
        let url: URL
        let filename: String
        let size: Int64
    }

    /// The bytes the user would see in Photos. A video has no photo resource and
    /// a photo has no video one, and either can carry edits alongside the
    /// original, so the main resource is named rather than guessed at by order.
    static func mainResource(_ resources: [PHAssetResource]) -> PHAssetResource? {
        let ranked: [PHAssetResourceType] = [.photo, .video, .fullSizePhoto, .fullSizeVideo]
        for type in ranked {
            if let hit = resources.first(where: { $0.type == type }) { return hit }
        }
        return resources.first
    }

    /// Copies the original bytes out to a temp file. iCloud-only items are
    /// fetched first, which is why network access is allowed here.
    ///
    /// A video can be larger than the free space on the phone, so the copy is
    /// streamed against a budget instead of written in one call: going over
    /// stops it early rather than filling the disk and failing at the end.
    static func writeOriginal(assetId: String) async throws -> Exported {
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [assetId], options: nil).firstObject else {
            throw Failure.missingAsset
        }
        let resources = PHAssetResource.assetResources(for: asset)
        guard let resource = mainResource(resources) else {
            throw Failure.missingResource
        }
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("xfer-\(UUID().uuidString).bin")
        try? FileManager.default.removeItem(at: url)
        guard FileManager.default.createFile(atPath: url.path, contents: nil),
              let handle = try? FileHandle(forWritingTo: url)
        else {
            throw Failure.writeFailed
        }
        let sink = Sink(handle: handle, budget: min(Proto.maxBytes, room()))
        do {
            try await stream(resource, into: sink)
        } catch {
            sink.close()
            try? FileManager.default.removeItem(at: url)
            throw error
        }
        sink.close()
        let bytes = sink.written
        guard !sink.overBudget else {
            try? FileManager.default.removeItem(at: url)
            throw Failure.noRoom(bytes)
        }
        guard !sink.broken else {
            try? FileManager.default.removeItem(at: url)
            throw Failure.writeFailed
        }
        guard bytes > 0 else {
            try? FileManager.default.removeItem(at: url)
            throw Failure.tooBig(bytes)
        }
        let fallback = asset.mediaType == .video ? fallbackVideoName : fallbackPhotoName
        return Exported(
            url: url,
            filename: safeFileName(resource.originalFilename, fallback: fallback),
            size: bytes,
        )
    }

    /// What this phone can spare for one copy, keeping the usual reserve free.
    private static func room() -> Int64 {
        let values = try? FileManager.default.temporaryDirectory
            .resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        guard let available = values?.volumeAvailableCapacityForImportantUsage else {
            return Proto.maxBytes
        }
        return max(0, available - Proto.spaceReserveBytes)
    }

    private static func stream(_ resource: PHAssetResource, into sink: Sink) async throws {
        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            PHAssetResourceManager.default().requestData(
                for: resource,
                options: options,
                dataReceivedHandler: { sink.append($0) },
                completionHandler: { error in
                    if let error {
                        continuation.resume(throwing: error)
                    } else {
                        continuation.resume()
                    }
                },
            )
        }
    }

    /// Photos hands chunks over on its own queue, so the running total is locked.
    private final class Sink: @unchecked Sendable {
        private let handle: FileHandle
        private let budget: Int64
        private let lock = NSLock()
        private var bytes: Int64 = 0
        private var over = false
        private var failed = false

        init(handle: FileHandle, budget: Int64) {
            self.handle = handle
            self.budget = budget
        }

        var written: Int64 { lock.withLock { bytes } }
        var overBudget: Bool { lock.withLock { over } }
        var broken: Bool { lock.withLock { failed } }

        func append(_ chunk: Data) {
            lock.withLock {
                guard !over, !failed else { return }
                if bytes + Int64(chunk.count) > budget {
                    over = true
                    return
                }
                do {
                    try handle.write(contentsOf: chunk)
                    bytes += Int64(chunk.count)
                } catch {
                    failed = true
                }
            }
        }

        func close() {
            lock.withLock { try? handle.close() }
        }
    }
}
