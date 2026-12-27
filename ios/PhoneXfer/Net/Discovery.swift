import Foundation
import Network

struct Endpoint: Hashable, Sendable {
    let host: String
    let port: Int
}

/// The paired token is the identity, not the address. Whichever receiver answers
/// with it is the one we bound to, so a new DHCP lease costs nothing.
func pickEndpoint(_ candidates: [Endpoint], probe: (Endpoint) async -> Bool) async -> Endpoint? {
    var seen = Set<Endpoint>()
    for candidate in candidates where seen.insert(candidate).inserted {
        if await probe(candidate) { return candidate }
    }
    return nil
}

enum Discovery {
    private static let findSeconds: TimeInterval = 5
    private static let resolveSeconds: TimeInterval = 3

    /// Sender side: every receiver visible on this network, addresses resolved.
    static func find() async -> [Endpoint] {
        var out: [Endpoint] = []
        for service in await browse() {
            if let resolved = await resolve(service), !out.contains(resolved) {
                out.append(resolved)
            }
        }
        return out
    }

    private static func browse() async -> [NWEndpoint] {
        let found = EndpointBox()
        let browser = NWBrowser(
            for: .bonjour(type: Proto.serviceType, domain: nil),
            using: .tcp,
        )
        browser.browseResultsChangedHandler = { results, _ in
            found.add(results.map(\.endpoint))
        }
        browser.start(queue: .global())
        try? await Task.sleep(nanoseconds: UInt64(findSeconds * 1_000_000_000))
        browser.cancel()
        return found.all()
    }

    /// Bonjour gives a service name; the HTTP client needs an address and port.
    private static func resolve(_ service: NWEndpoint) async -> Endpoint? {
        await withCheckedContinuation { continuation in
            let once = OnceResume(continuation)
            let connection = NWConnection(to: service, using: .tcp)
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    let resolved = hostPort(connection.currentPath?.remoteEndpoint)
                    connection.cancel()
                    once.finish(resolved)
                case .failed, .cancelled:
                    once.finish(nil)
                default:
                    break
                }
            }
            connection.start(queue: .global())
            DispatchQueue.global().asyncAfter(deadline: .now() + resolveSeconds) {
                connection.cancel()
                once.finish(nil)
            }
        }
    }

    private static func hostPort(_ endpoint: NWEndpoint?) -> Endpoint? {
        guard case let .hostPort(host, port) = endpoint else { return nil }
        // Link-local addresses carry a `%en0` suffix that a URL cannot use.
        let text = "\(host)".components(separatedBy: "%")[0]
        guard !text.isEmpty else { return nil }
        return Endpoint(host: text, port: Int(port.rawValue))
    }
}

private final class EndpointBox: @unchecked Sendable {
    private let lock = NSLock()
    private var items: [NWEndpoint] = []

    func add(_ endpoints: [NWEndpoint]) {
        lock.lock()
        for endpoint in endpoints where !items.contains(endpoint) {
            items.append(endpoint)
        }
        lock.unlock()
    }

    func all() -> [NWEndpoint] {
        lock.lock()
        let copy = items
        lock.unlock()
        return copy
    }
}

/// Both the state handler and the timeout can fire; a continuation may resume once.
private final class OnceResume: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<Endpoint?, Never>?

    init(_ continuation: CheckedContinuation<Endpoint?, Never>) {
        self.continuation = continuation
    }

    func finish(_ value: Endpoint?) {
        lock.lock()
        let pending = continuation
        continuation = nil
        lock.unlock()
        pending?.resume(returning: value)
    }
}
