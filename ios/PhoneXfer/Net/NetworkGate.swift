import Foundation
import Network

/// Any link will do: the receiver is always on a private address, and a phone
/// hosting a hotspot reports its path as cellular.
final class NetworkGate: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let lock = NSLock()
    private var hasWifi = false
    private var hasCellular = false

    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let satisfied = path.status == .satisfied
            lock.lock()
            hasWifi = satisfied && path.usesInterfaceType(.wifi)
            hasCellular = satisfied && path.usesInterfaceType(.cellular)
            lock.unlock()
        }
        monitor.start(queue: DispatchQueue(label: "phonexfer.net"))
    }

    deinit { monitor.cancel() }

    func allowed() -> Bool {
        lock.lock()
        let wifi = hasWifi
        let cellular = hasCellular
        lock.unlock()
        return networkAllowed(hasWifi: wifi, hasCellular: cellular)
    }
}
