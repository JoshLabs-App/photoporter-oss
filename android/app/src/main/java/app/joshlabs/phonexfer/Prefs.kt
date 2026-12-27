package app.joshlabs.phonexfer

import android.content.Context
import android.os.Build
import app.joshlabs.phonexfer.protocol.Protocol
import app.joshlabs.phonexfer.protocol.safeDeviceName
import java.security.SecureRandom

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("phonexfer", Context.MODE_PRIVATE)

    var role: String
        get() = sp.getString(ROLE, ROLE_UNSET) ?: ROLE_UNSET
        set(value) { sp.edit().putString(ROLE, value).apply() }

    var autoDelete: Boolean
        get() = sp.getBoolean(AUTO_DELETE, false)
        set(value) { sp.edit().putBoolean(AUTO_DELETE, value).apply() }

    var destHost: String
        get() = sp.getString(DEST_HOST, "") ?: ""
        set(value) { sp.edit().putString(DEST_HOST, value).apply() }

    var destPort: Int
        get() = sp.getInt(DEST_PORT, Protocol.PORT)
        set(value) { sp.edit().putInt(DEST_PORT, value).apply() }

    var destToken: String
        get() = sp.getString(DEST_TOKEN, "") ?: ""
        set(value) { sp.edit().putString(DEST_TOKEN, value).apply() }

    /** Every receiver paired so far, newest first. The active one is dest*. */
    val peers: List<Peer>
        get() {
            val raw = sp.getString(PEERS, "") ?: ""
            val list = decodePeers(raw)
            val encoded = encodePeers(list)
            if (encoded != raw) {
                sp.edit().putString(PEERS, encoded).apply()
            }
            reconcileDest(list)
            return list
        }

    val destName: String
        get() = peers.firstOrNull { it.token == destToken }?.name.orEmpty()

    /** Remembers where a receiver is now, and its name once we learn it. */
    fun rememberPeer(token: String, name: String, host: String, port: Int) {
        if (token.isBlank()) return
        val updated = upsertPeer(peers, Peer(token = token, name = name, host = host, port = port))
        sp.edit().putString(PEERS, encodePeers(updated)).apply()
        // Scanning / pinging selects this receiver; keep dest* aligned with the row.
        sp.edit()
            .putString(DEST_TOKEN, token)
            .putString(DEST_HOST, host)
            .putInt(DEST_PORT, port)
            .apply()
    }

    /** Switch which remembered phone gets the photos from now on. */
    fun selectPeer(token: String) {
        val peer = peers.firstOrNull { it.token == token } ?: return
        sp.edit()
            .putString(DEST_TOKEN, peer.token)
            .putString(DEST_HOST, peer.host)
            .putInt(DEST_PORT, peer.port)
            .apply()
    }

    /** If a rescan collapsed the active row away, point dest* at the survivor. */
    private fun reconcileDest(list: List<Peer>) {
        if (list.any { it.token == destToken }) return
        val replacement = list.firstOrNull { it.host == destHost && it.port == destPort }
            ?: list.firstOrNull()
            ?: return
        sp.edit()
            .putString(DEST_TOKEN, replacement.token)
            .putString(DEST_HOST, replacement.host)
            .putInt(DEST_PORT, replacement.port)
            .apply()
    }

    var receivePort: Int
        get() = sp.getInt(RX_PORT, Protocol.PORT)
        set(value) { sp.edit().putInt(RX_PORT, value).apply() }

    var receivedCount: Int
        get() = sp.getInt(RX_COUNT, 0)
        set(value) { sp.edit().putInt(RX_COUNT, value).apply() }

    var watchSinceSec: Long
        get() = sp.getLong(WATCH_SINCE, 0L)
        set(value) { sp.edit().putLong(WATCH_SINCE, value).apply() }

    val sourceBucketIds: List<Long>
        get() {
            val raw = sp.getString(SRC_BUCKETS, null)
                ?: return legacyBucket()?.let { listOf(it) } ?: emptyList()
            return decodeIds(raw)
        }

    val sourceBucketNames: List<String>
        get() {
            val raw = sp.getString(SRC_BUCKET_NAMES, null)
                ?: return legacyBucketName()?.let { listOf(it) } ?: emptyList()
            return if (raw.isEmpty()) emptyList() else raw.split(NAME_SEP)
        }

    private fun legacyBucket(): Long? = sp.getLong(SRC_BUCKET, NO_BUCKET).takeIf { it != NO_BUCKET }

    private fun legacyBucketName(): String? =
        sp.getString(SRC_BUCKET_NAME, "")?.takeIf { it.isNotBlank() }

    val receiveToken: String
        get() {
            val existing = sp.getString(RX_TOKEN, "") ?: ""
            if (existing.isNotEmpty()) return existing
            val token = newToken()
            sp.edit().putString(RX_TOKEN, token).apply()
            return token
        }

    var deviceName: String
        get() {
            val stored = sp.getString(DEVICE, "") ?: ""
            if (stored.isNotEmpty()) return stored
            val name = safeDeviceName(Build.MODEL)
            sp.edit().putString(DEVICE, name).apply()
            return name
        }
        set(value) { sp.edit().putString(DEVICE, safeDeviceName(value)).apply() }

    val destReady: Boolean
        get() = destHost.isNotBlank() && destToken.isNotBlank() && destPort in 1..65535

    fun ensureWatchSince() {
        if (watchSinceSec <= 0L) {
            watchSinceSec = System.currentTimeMillis() / 1000L
        }
    }

    fun bumpReceived() {
        receivedCount = receivedCount + 1
    }

    fun setSources(albums: List<Pair<Long, String>>) {
        sp.edit()
            .putString(SRC_BUCKETS, albums.joinToString(",") { it.first.toString() })
            .putString(SRC_BUCKET_NAMES, albums.joinToString(NAME_SEP) { it.second })
            .remove(SRC_BUCKET)
            .remove(SRC_BUCKET_NAME)
            .apply()
    }

    companion object {
        const val ROLE_UNSET = "unset"
        const val ROLE_SEND = "send"
        const val ROLE_RECEIVE = "receive"
        const val NO_BUCKET = 0L
        private const val ROLE = "role"
        private const val AUTO_DELETE = "auto_delete"
        private const val DEST_HOST = "dest_host"
        private const val DEST_PORT = "dest_port"
        private const val DEST_TOKEN = "dest_token"
        private const val PEERS = "peers"
        private const val RX_PORT = "rx_port"
        private const val RX_TOKEN = "rx_token"
        private const val RX_COUNT = "rx_count"
        private const val WATCH_SINCE = "watch_since"
        private const val DEVICE = "device"
        private const val SRC_BUCKET = "src_bucket"
        private const val SRC_BUCKET_NAME = "src_bucket_name"
        private const val SRC_BUCKETS = "src_buckets"
        private const val SRC_BUCKET_NAMES = "src_bucket_names"

        // Album names can hold commas, never newlines.
        private const val NAME_SEP = "\n"

        fun decodeIds(raw: String): List<Long> =
            raw.split(",").mapNotNull { it.trim().toLongOrNull() }

        fun newToken(): String {
            val bytes = ByteArray(8)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
