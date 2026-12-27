import Foundation

/// Same keys and meanings as the Android `Prefs`, so both sides behave alike.
final class Prefs {
    static let shared = Prefs()

    private let store = UserDefaults.standard

    private enum Key {
        static let autoDelete = "auto_delete"
        static let destHost = "dest_host"
        static let destPort = "dest_port"
        static let destToken = "dest_token"
        static let peers = "peers"
        static let watchSince = "watch_since"
        static let device = "device"
        static let sourceAlbumIds = "src_buckets"
        static let sourceAlbumNames = "src_bucket_names"
    }

    // Album names can hold commas, never newlines.
    private static let nameSep = "\n"

    var autoDelete: Bool {
        get { store.bool(forKey: Key.autoDelete) }
        set { store.set(newValue, forKey: Key.autoDelete) }
    }

    var destHost: String {
        get { store.string(forKey: Key.destHost) ?? "" }
        set { store.set(newValue, forKey: Key.destHost) }
    }

    var destPort: Int {
        get {
            let stored = store.integer(forKey: Key.destPort)
            return stored == 0 ? Proto.port : stored
        }
        set { store.set(newValue, forKey: Key.destPort) }
    }

    var destToken: String {
        get { store.string(forKey: Key.destToken) ?? "" }
        set { store.set(newValue, forKey: Key.destToken) }
    }

    var destReady: Bool {
        !destHost.isEmpty && !destToken.isEmpty && (1...65535).contains(destPort)
    }

    /// Every receiver paired so far, newest first. The active one is dest*.
    var peers: [Peer] {
        let raw = store.string(forKey: Key.peers) ?? ""
        let list = decodePeers(raw)
        let encoded = encodePeers(list)
        if encoded != raw {
            store.set(encoded, forKey: Key.peers)
        }
        reconcileDest(list)
        return list
    }

    var destName: String {
        peers.first(where: { $0.token == destToken })?.name ?? ""
    }

    /// Remembers where a receiver is now, and its name once we learn it.
    func rememberPeer(token: String, name: String, host: String, port: Int) {
        guard !token.isEmpty else { return }
        let updated = upsertPeer(peers, Peer(token: token, name: name, host: host, port: port))
        store.set(encodePeers(updated), forKey: Key.peers)
        // Scanning / pinging selects this receiver; keep dest* aligned with the row.
        destToken = token
        destHost = host
        destPort = port
    }

    /// Switch which remembered phone gets the photos from now on.
    func selectPeer(token: String) {
        guard let peer = peers.first(where: { $0.token == token }) else { return }
        destToken = peer.token
        destHost = peer.host
        destPort = peer.port
    }

    /// If a rescan collapsed the active row away, point dest* at the survivor.
    private func reconcileDest(_ list: [Peer]) {
        if list.contains(where: { $0.token == destToken }) { return }
        let replacement = list.first(where: { $0.host == destHost && $0.port == destPort })
            ?? list.first
        guard let replacement else { return }
        destToken = replacement.token
        destHost = replacement.host
        destPort = replacement.port
    }

    var watchSince: Date {
        get { Date(timeIntervalSince1970: store.double(forKey: Key.watchSince)) }
        set { store.set(newValue.timeIntervalSince1970, forKey: Key.watchSince) }
    }

    func ensureWatchSince() {
        if store.double(forKey: Key.watchSince) <= 0 {
            watchSince = Date()
        }
    }

    var deviceName: String {
        get {
            if let stored = store.string(forKey: Key.device), !stored.isEmpty { return stored }
            let name = safeDeviceName(Prefs.modelIdentifier())
            store.set(name, forKey: Key.device)
            return name
        }
        set { store.set(safeDeviceName(newValue), forKey: Key.device) }
    }

    var sourceAlbumIds: [String] {
        store.stringArray(forKey: Key.sourceAlbumIds) ?? []
    }

    var sourceAlbumNames: [String] {
        let raw = store.string(forKey: Key.sourceAlbumNames) ?? ""
        return raw.isEmpty ? [] : raw.components(separatedBy: Prefs.nameSep)
    }

    func setSources(_ albums: [(id: String, name: String)]) {
        store.set(albums.map(\.id), forKey: Key.sourceAlbumIds)
        store.set(albums.map(\.name).joined(separator: Prefs.nameSep), forKey: Key.sourceAlbumNames)
    }

    /// Android sends `Build.MODEL`; the closest stable equivalent here is the model id.
    private static func modelIdentifier() -> String {
        if let simulated = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] {
            return simulated
        }
        var size = 0
        sysctlbyname("hw.machine", nil, &size, nil, 0)
        guard size > 0 else { return "iPhone" }
        var chars = [CChar](repeating: 0, count: size)
        sysctlbyname("hw.machine", &chars, &size, nil, 0)
        return String(cString: chars)
    }
}
