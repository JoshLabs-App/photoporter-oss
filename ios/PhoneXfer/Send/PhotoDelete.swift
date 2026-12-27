import Photos

enum PhotoDelete {
    /// iOS always asks the user, so this is a batch: one prompt, many photos.
    /// Refusing leaves them as sent, which is what the ledger promises.
    static func delete(assetIds: [String]) async -> [String] {
        guard !assetIds.isEmpty else { return [] }
        let assets = PHAsset.fetchAssets(withLocalIdentifiers: assetIds, options: nil)
        var found: [PHAsset] = []
        assets.enumerateObjects { asset, _, _ in found.append(asset) }
        guard !found.isEmpty else { return [] }
        let removed = found.map(\.localIdentifier)
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.deleteAssets(found as NSArray)
            }
            return removed
        } catch {
            return []
        }
    }
}
