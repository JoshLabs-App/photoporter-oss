import Foundation

struct Pairing: Equatable {
    let token: String
    let host: String
    let port: Int

    static let prefix = "phonexfer/1/"
    private static let hexDigits = Set("0123456789abcdef")
    private static let hostAllowed = Set("0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ._:-")

    func encode() -> String { "\(Pairing.prefix)\(token)/\(host)/\(port)" }

    static func parse(_ raw: String) -> Pairing? {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.hasPrefix(prefix) else { return nil }
        let parts = text.dropFirst(prefix.count).split(separator: "/", omittingEmptySubsequences: false)
        guard parts.count == 3 else { return nil }
        let token = parts[0].lowercased()
        let host = String(parts[1])
        guard let port = Int(parts[2]) else { return nil }
        guard token.count == 16, token.allSatisfy(hexDigits.contains) else { return nil }
        guard (1...64).contains(host.count), host.allSatisfy(hostAllowed.contains) else { return nil }
        guard (1...65535).contains(port) else { return nil }
        return Pairing(token: token, host: host, port: port)
    }

    static func newToken() -> String {
        (0..<8).map { _ in String(format: "%02x", Int.random(in: 0...255)) }.joined()
    }
}
