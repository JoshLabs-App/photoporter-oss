package app.joshlabs.phonexfer.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class SendClientTest {
    @Test
    fun pingOk() {
        oneShotServer { input, output ->
            input.read(ByteArray(2048))
            writeJson(output, """{"ok":true}""")
        }.usePort { port ->
            assertTrue(SendClient("127.0.0.1", port, TOKEN).ping().isSuccess)
        }
    }

    /** Stands in for a photo or a document: bytes with a length, opened on demand. */
    private class Bytes(private val data: ByteArray) : Payload {
        override val length: Long get() = data.size.toLong()

        override fun open() = data.inputStream()
    }

    @Test
    fun putAcksMatchingHash() {
        val payload = Bytes(byteArrayOf(1, 2, 3, 4, 5))
        run {
            val declared = java.util.concurrent.atomic.AtomicReference("")
            val album = java.util.concurrent.atomic.AtomicReference("")
            oneShotServer { input, output ->
                val head = readHeaders(input)
                val length = Regex("Content-Length: (\\d+)", RegexOption.IGNORE_CASE)
                    .find(head)?.groupValues?.get(1)?.toInt() ?: 0
                val body = ByteArray(length)
                var off = 0
                while (off < length) {
                    val n = input.read(body, off, length - off)
                    if (n <= 0) break
                    off += n
                }
                declared.set(
                    Regex("X-Sha256: ([a-fA-F0-9]+)", RegexOption.IGNORE_CASE)
                        .find(head)?.groupValues?.get(1)?.lowercase().orEmpty(),
                )
                album.set(
                    Regex("X-Album: (\\S+)", RegexOption.IGNORE_CASE)
                        .find(head)?.groupValues?.get(1).orEmpty(),
                )
                writeJson(output, """{"ok":true,"sha256":"${declared.get()}"}""")
            }.usePort { port ->
                val client = SendClient("127.0.0.1", port, TOKEN)
                // The bar leans on these totals, so both passes have to land on full.
                val hashed = java.util.concurrent.atomic.AtomicLong(0)
                val sent = java.util.concurrent.atomic.AtomicLong(0)
                val sha = client.hash(payload) { hashed.set(it) }
                val result = client.putPhoto(payload, "Pixel", "a.jpg", "相册 A", sha) {
                    sent.set(it)
                }
                assertTrue(result.isSuccess)
                assertEquals(payload.length, hashed.get())
                assertEquals(payload.length, sent.get())
                assertEquals(sha, result.getOrThrow())
                assertEquals(sha, declared.get())
                assertEquals("相册 A", java.net.URLDecoder.decode(album.get(), "UTF-8"))
            }
        }
    }

    @Test
    fun hashStopsWhenCancelled() {
        val payload = Bytes(ByteArray(256 * 1024))
        val cancelled = AtomicBoolean(false)
        val client = SendClient("127.0.0.1", 1, TOKEN)
        var threw = false
        try {
            client.hash(payload, isCancelled = { cancelled.get() }) {
                cancelled.set(true)
            }
        } catch (_: CancellationException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun putStopsWhenCancelled() {
        val payload = Bytes(ByteArray(256 * 1024))
        val cancelled = AtomicBoolean(false)
        oneShotServer { input, _ ->
            // Drain slowly until the client drops the connection.
            runCatching { input.read(ByteArray(1024)) }
        }.usePort { port ->
            val client = SendClient("127.0.0.1", port, TOKEN)
            val result = client.putFile(
                payload,
                "Pixel",
                "big.bin",
                "Folder",
                "0".repeat(64),
                isCancelled = { cancelled.get() },
                onBytes = { cancelled.set(true) },
            )
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is CancellationException)
        }
    }

    private fun oneShotServer(
        handle: (java.io.InputStream, java.io.OutputStream) -> Unit,
    ): ServerSocket {
        val server = ServerSocket(0)
        thread {
            try {
                server.accept().use { socket ->
                    handle(socket.getInputStream(), socket.getOutputStream())
                }
            } finally {
                runCatching { server.close() }
            }
        }
        return server
    }

    private fun ServerSocket.usePort(block: (Int) -> Unit) {
        val port = localPort
        try {
            block(port)
        } finally {
            runCatching { close() }
        }
    }

    private fun readHeaders(input: java.io.InputStream): String {
        val raw = java.io.ByteArrayOutputStream()
        var last = -1
        while (true) {
            val b = input.read()
            if (b < 0) break
            raw.write(b)
            if (last == '\r'.code && b == '\n'.code) {
                val bytes = raw.toByteArray()
                if (bytes.size >= 4 &&
                    bytes[bytes.size - 4] == '\r'.code.toByte() &&
                    bytes[bytes.size - 3] == '\n'.code.toByte() &&
                    bytes[bytes.size - 2] == '\r'.code.toByte() &&
                    bytes[bytes.size - 1] == '\n'.code.toByte()
                ) {
                    return raw.toString("ISO-8859-1")
                }
            }
            last = b
        }
        return raw.toString("ISO-8859-1")
    }

    private fun writeJson(output: java.io.OutputStream, body: String) {
        val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n"
        output.write(head.toByteArray())
        output.write(body.toByteArray())
        output.flush()
    }

    companion object {
        private const val TOKEN = "aaaaaaaaaaaaaaaa"
    }
}
