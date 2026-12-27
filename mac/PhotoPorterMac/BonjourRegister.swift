import Foundation

/// Receiver side: announce on the LAN so a paired sender can find us again.
final class BonjourRegister {
    private var service: NetService?

    func start(name: String, port: Int) {
        stop()
        let svc = NetService(
            domain: "",
            type: "_phonexfer._tcp.",
            name: name.isEmpty ? "phonexfer" : name,
            port: Int32(port),
        )
        svc.publish()
        service = svc
    }

    func stop() {
        service?.stop()
        service = nil
    }

    deinit { stop() }
}
