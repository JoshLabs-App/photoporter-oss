package app.joshlabs.phonexfer.net

import app.joshlabs.phonexfer.protocol.Protocol
import app.joshlabs.phonexfer.protocol.deviceFromPing
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class SendClient(
    private val host: String,
    private val port: Int,
    private val token: String,
) {
    /** The receiver's own name on success, empty from receivers that do not send it. */
    fun ping(timeoutMs: Int = PROBE_TIMEOUT_MS): Result<String> = runCatching {
        val conn = open(Protocol.PING_PATH, "GET", timeoutMs)
        try {
            conn.connect()
            if (conn.responseCode != 200) {
                error("ping ${conn.responseCode}")
            }
            deviceFromPing(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }

    fun putPhoto(
        payload: Payload,
        device: String,
        filename: String,
        album: String,
        sha256: String,
        isCancelled: () -> Boolean = { false },
        onConnect: (HttpURLConnection) -> Unit = {},
        onBytes: (Long) -> Unit = {},
    ): Result<String> = put(Protocol.PUT_PATH, payload, device, filename, album, sha256, isCancelled, onConnect, onBytes)

    /** Same envelope as a photo; the receiver keeps it out of the gallery. */
    fun putFile(
        payload: Payload,
        device: String,
        filename: String,
        folder: String,
        sha256: String,
        isCancelled: () -> Boolean = { false },
        onConnect: (HttpURLConnection) -> Unit = {},
        onBytes: (Long) -> Unit = {},
    ): Result<String> =
        put(Protocol.PUT_FILE_PATH, payload, device, filename, folder, sha256, isCancelled, onConnect, onBytes)

    private fun put(
        path: String,
        payload: Payload,
        device: String,
        filename: String,
        album: String,
        sha256: String,
        isCancelled: () -> Boolean,
        onConnect: (HttpURLConnection) -> Unit,
        onBytes: (Long) -> Unit,
    ): Result<String> = runCatching {
        if (isCancelled()) throw CancellationException("cancelled")
        val conn = open(path, "PUT")
        onConnect(conn)
        try {
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(payload.length)
            conn.setRequestProperty(Protocol.HEADER_DEVICE, device)
            conn.setRequestProperty(Protocol.HEADER_FILENAME, filename)
            // Header values are ISO-8859-1 on the wire; album names can be non-ASCII.
            conn.setRequestProperty(Protocol.HEADER_ALBUM, URLEncoder.encode(album, "UTF-8"))
            conn.setRequestProperty(Protocol.HEADER_SHA256, sha256)
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            payload.open().use { input ->
                conn.outputStream.use { output ->
                    pump(input, isCancelled, onBytes) { buf, n -> output.write(buf, 0, n) }
                }
            }
            if (isCancelled()) throw CancellationException("cancelled")
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            if (code != 200 || !body.contains(sha256, ignoreCase = true)) {
                error("ack $code $body")
            }
            sha256
        } finally {
            conn.disconnect()
        }
    }

    fun hash(
        payload: Payload,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        payload.open().use { input ->
            pump(input, isCancelled, onBytes) { buf, n -> digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** One pass over the source, reporting the running total as it goes. */
    private inline fun pump(
        input: InputStream,
        isCancelled: () -> Boolean,
        onBytes: (Long) -> Unit,
        sink: (ByteArray, Int) -> Unit,
    ) {
        val buf = ByteArray(64 * 1024)
        var done = 0L
        while (true) {
            if (isCancelled()) throw CancellationException("cancelled")
            val n = input.read(buf)
            if (n <= 0) break
            if (isCancelled()) throw CancellationException("cancelled")
            sink(buf, n)
            done += n
            onBytes(done)
        }
    }

    private fun open(
        path: String,
        method: String,
        connectTimeoutMs: Int = 10_000,
    ): HttpURLConnection {
        val conn = URL("http://$host:$port$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = if (method == "GET") connectTimeoutMs else 120_000
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.useCaches = false
        return conn
    }

    companion object {
        const val PROBE_TIMEOUT_MS = 4000
    }
}
