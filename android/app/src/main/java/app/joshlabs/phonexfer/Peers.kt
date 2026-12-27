package app.joshlabs.phonexfer

import app.joshlabs.phonexfer.protocol.safeDeviceName

/** A receiver we have paired with. The token is the identity; the rest can change. */
data class Peer(
    val token: String,
    val name: String,
    val host: String,
    val port: Int,
)

private const val PEER_SEP = "\n"
private const val FIELD_SEP = ","

fun encodePeers(peers: List<Peer>): String =
    peers.joinToString(PEER_SEP) {
        // An unknown name stays unknown; the UI then shows the address instead.
        val name = if (it.name.isBlank()) "" else safeDeviceName(it.name)
        listOf(it.token, name, it.host, it.port.toString()).joinToString(FIELD_SEP)
    }

fun decodePeers(raw: String): List<Peer> {
    val parsed = raw.split(PEER_SEP).mapNotNull { line ->
        val parts = line.split(FIELD_SEP)
        if (parts.size != 4) return@mapNotNull null
        val port = parts[3].toIntOrNull() ?: return@mapNotNull null
        if (parts[0].isBlank()) return@mapNotNull null
        Peer(token = parts[0], name = parts[1], host = parts[2], port = port)
    }
    // Collapse ghosts from rescans (new token, same Mac/phone).
    return compactPeers(parsed)
}

/** Newest first. Oldest first into upsert so the latest entry wins. */
fun compactPeers(peers: List<Peer>): List<Peer> =
    peers.asReversed().fold(emptyList()) { acc, peer -> upsertPeer(acc, peer) }

/**
 * Newest first, one entry per receiver. Same token, same host:port, or same
 * learned name all mean the same phone/Mac — rescanning must not stack clones.
 */
fun upsertPeer(peers: List<Peer>, peer: Peer): List<Peer> {
    val name = peer.name.ifBlank {
        peers.firstOrNull { it.token == peer.token }?.name
            ?: peers.firstOrNull { it.host == peer.host && it.port == peer.port }?.name
            ?: ""
    }
    val merged = peer.copy(name = name)
    val kept = peers.filterNot { existing ->
        existing.token == merged.token ||
            (existing.host == merged.host && existing.port == merged.port) ||
            (merged.name.isNotBlank() && existing.name.equals(merged.name, ignoreCase = true))
    }
    return (listOf(merged) + kept).take(MAX_PEERS)
}

private const val MAX_PEERS = 8
