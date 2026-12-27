import Photos

enum PhotoScan {
    /// No album picked means only photos added after sending was switched on, and
    /// iOS has no folder to name them after, so they land where the camera would.
    static let defaultAlbum = "Camera"

    /// Chosen albums mean every photo in them, old ones included; with none
    /// chosen, only photos added after the send role was turned on.
    static func newRows(watchSince: Date, albumIds: [String], known: Set<String>) -> [PhotoRow] {
        var out: [PhotoRow] = []
        var seen = known
        if albumIds.isEmpty {
            let options = PhotoAlbums.mediaNewestFirst()
            options.predicate = NSPredicate(
                format: "\(PhotoAlbums.mediaTypes) AND creationDate >= %@",
                watchSince as NSDate,
            )
            PHAsset.fetchAssets(with: options).enumerateObjects { asset, _, _ in
                append(asset, album: defaultAlbum, seen: &seen, into: &out)
            }
            return out
        }
        for albumId in albumIds {
            guard let collection = PhotoAlbums.collection(albumId) else { continue }
            let album = safeAlbumName(collection.localizedTitle ?? defaultAlbum)
            PHAsset.fetchAssets(in: collection, options: PhotoAlbums.mediaNewestFirst())
                .enumerateObjects { asset, _, _ in
                    append(asset, album: album, seen: &seen, into: &out)
                }
        }
        return out
    }

    /// Hand-picked photos: exactly these, once, whatever the source albums say.
    static func rows(assetIds: [String], known: Set<String>) -> [PhotoRow] {
        var out: [PhotoRow] = []
        var seen = known
        PHAsset.fetchAssets(withLocalIdentifiers: assetIds, options: nil)
            .enumerateObjects { asset, _, _ in
                append(asset, album: defaultAlbum, seen: &seen, into: &out)
            }
        return out
    }

    private static func append(
        _ asset: PHAsset,
        album: String,
        seen: inout Set<String>,
        into out: inout [PhotoRow],
    ) {
        let id = asset.localIdentifier
        guard seen.insert(id).inserted else { return }
        out.append(
            PhotoRow(
                assetId: id,
                filename: originalFilename(asset),
                album: album,
                size: 0,
                dateTaken: (asset.creationDate ?? Date()).timeIntervalSince1970,
                sha256: nil,
                status: PhotoStatus.pending,
                lastError: nil,
            ),
        )
    }

    /// Only unknown assets reach this, so the per-asset resource lookup stays rare.
    private static func originalFilename(_ asset: PHAsset) -> String {
        let resources = PHAssetResource.assetResources(for: asset)
        let picked = PhotoExport.mainResource(resources)
        let fallback = asset.mediaType == .video ? fallbackVideoName : fallbackPhotoName
        return safeFileName(picked?.originalFilename ?? fallback, fallback: fallback)
    }
}
