import Foundation

/// Receive-side prefs — same keys as Android so behavior matches.
final class ReceivePrefs {
    static let shared = ReceivePrefs()

    private let store = UserDefaults.standard

    private enum Key {
        static let receivePort = "rx_port"
        static let receiveToken = "rx_token"
        static let receivedCount = "rx_count"
        static let device = "device"
    }

    var receivePort: Int {
        get {
            let stored = store.integer(forKey: Key.receivePort)
            return stored == 0 ? Proto.port : stored
        }
        set { store.set(newValue, forKey: Key.receivePort) }
    }

    var receiveToken: String {
        if let existing = store.string(forKey: Key.receiveToken), !existing.isEmpty {
            return existing
        }
        let token = Pairing.newToken()
        store.set(token, forKey: Key.receiveToken)
        return token
    }

    var receivedCount: Int {
        get { store.integer(forKey: Key.receivedCount) }
        set { store.set(newValue, forKey: Key.receivedCount) }
    }

    func bumpReceived() {
        receivedCount += 1
    }

    var deviceName: String {
        get {
            if let stored = store.string(forKey: Key.device), !stored.isEmpty { return stored }
            let name = safeDeviceName(ReceivePrefs.hostName())
            store.set(name, forKey: Key.device)
            return name
        }
        set { store.set(safeDeviceName(newValue), forKey: Key.device) }
    }

    private static func hostName() -> String {
        Host.current().localizedName ?? "Mac"
    }
}
