import Photos

struct AlbumInfo: Identifiable, Equatable, Sendable {
    let id: String
    let name: String
    let count: Int
    let coverAssetId: String?
}

enum PhotoAlbums {
    /// Recents first, then the albums the user made, matching what Photos shows.
    static func albums() -> [AlbumInfo] {
        var out: [AlbumInfo] = []
        let recents = PHAssetCollection.fetchAssetCollections(
            with: .smartAlbum,
            subtype: .smartAlbumUserLibrary,
            options: nil,
        )
        recents.enumerateObjects { collection, _, _ in
            if let info = describe(collection) { out.append(info) }
        }
        let userAlbums = PHAssetCollection.fetchAssetCollections(with: .album, subtype: .any, options: nil)
        userAlbums.enumerateObjects { collection, _, _ in
            if let info = describe(collection) { out.append(info) }
        }
        return out
    }

    static func assetIds(albumId: String, limit: Int) -> [String] {
        guard let collection = collection(albumId) else { return [] }
        var out: [String] = []
        let assets = PHAsset.fetchAssets(in: collection, options: mediaNewestFirst())
        assets.enumerateObjects { asset, _, stop in
            out.append(asset.localIdentifier)
            if out.count >= limit { stop.pointee = true }
        }
        return out
    }

    static func collection(_ albumId: String) -> PHAssetCollection? {
        PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [albumId], options: nil).firstObject
    }

    /// One gallery to the user: an album's videos travel with its photos.
    static let mediaTypes = "(mediaType == \(PHAssetMediaType.image.rawValue) " +
        "OR mediaType == \(PHAssetMediaType.video.rawValue))"

    static func mediaNewestFirst() -> PHFetchOptions {
        let options = PHFetchOptions()
        options.predicate = NSPredicate(format: mediaTypes)
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        return options
    }

    private static func describe(_ collection: PHAssetCollection) -> AlbumInfo? {
        let assets = PHAsset.fetchAssets(in: collection, options: mediaNewestFirst())
        guard assets.count > 0 else { return nil }
        return AlbumInfo(
            id: collection.localIdentifier,
            name: collection.localizedTitle ?? collection.localIdentifier,
            count: assets.count,
            coverAssetId: assets.firstObject?.localIdentifier,
        )
    }
}
