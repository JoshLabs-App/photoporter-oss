import Foundation

/// A receiver we have paired with. The token is the identity; the rest can change.
struct Peer: Equatable, Identifiable, Sendable {
    let token: String
    let name: String
    let host: String
    let port: Int

    var id: String { token }
}

private let peerSep = "\n"
private let fieldSep = ","
private let maxPeers = 8

func encodePeers(_ peers: [Peer]) -> String {
    peers.map { peer in
        // An unknown name stays unknown; the UI then shows the address instead.
        let name = peer.name.isEmpty ? "" : safeDeviceName(peer.name)
        return [peer.token, name, peer.host, String(peer.port)].joined(separator: fieldSep)
    }.joined(separator: peerSep)
}

func decodePeers(_ raw: String) -> [Peer] {
    let parsed = raw.components(separatedBy: peerSep).compactMap { line -> Peer? in
        let parts = line.components(separatedBy: fieldSep)
        guard parts.count == 4, !parts[0].isEmpty, let port = Int(parts[3]) else { return nil }
        return Peer(token: parts[0], name: parts[1], host: parts[2], port: port)
    }
    // Collapse ghosts from rescans (new token, same Mac/phone).
    return compactPeers(parsed)
}

/// Newest first. Oldest first into upsert so the latest entry wins.
func compactPeers(_ peers: [Peer]) -> [Peer] {
    peers.reversed().reduce(into: [Peer]()) { acc, peer in
        acc = upsertPeer(acc, peer)
    }
}

/// Newest first, one entry per receiver. Same token, same host:port, or same
/// learned name all mean the same phone/Mac — rescanning must not stack clones.
func upsertPeer(_ peers: [Peer], _ peer: Peer) -> [Peer] {
    let name: String = {
        if !peer.name.isEmpty { return peer.name }
        if let known = peers.first(where: { $0.token == peer.token })?.name, !known.isEmpty {
            return known
        }
        if let known = peers.first(where: { $0.host == peer.host && $0.port == peer.port })?.name,
           !known.isEmpty {
            return known
        }
        return ""
    }()
    let merged = Peer(token: peer.token, name: name, host: peer.host, port: peer.port)
    let kept = peers.filter { existing in
        if existing.token == merged.token { return false }
        if existing.host == merged.host && existing.port == merged.port { return false }
        if !merged.name.isEmpty && existing.name.caseInsensitiveCompare(merged.name) == .orderedSame {
            return false
        }
        return true
    }
    return Array(([merged] + kept).prefix(maxPeers))
}
