package app.joshlabs.phonexfer.net

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import app.joshlabs.phonexfer.protocol.FALLBACK_FILE_NAME
import app.joshlabs.phonexfer.protocol.FALLBACK_PHOTO_NAME
import app.joshlabs.phonexfer.protocol.FALLBACK_VIDEO_NAME
import app.joshlabs.phonexfer.protocol.Protocol
import app.joshlabs.phonexfer.protocol.fileMimeFromName
import app.joshlabs.phonexfer.protocol.isVideoName
import app.joshlabs.phonexfer.protocol.mimeFromName
import app.joshlabs.phonexfer.protocol.parseExifDateTaken
import app.joshlabs.phonexfer.protocol.safeAlbumName
import app.joshlabs.phonexfer.protocol.safeDeviceName
import app.joshlabs.phonexfer.protocol.safeFileName
import app.joshlabs.phonexfer.protocol.uniqueName
import app.joshlabs.phonexfer.protocol.videoMimeFromName
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.min

class ReceiveServer(
    private val context: Context,
    private val token: String,
    private val port: Int,
    private val device: String = "",
    private val onReceived: () -> Unit,
) {
    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start() {
        if (running) return
        running = true
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(java.net.InetSocketAddress(port))
        serverSocket = socket
        pool.execute {
            while (running) {
                try {
                    val client = socket.accept()
                    pool.execute { handle(client) }
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    if (!running) break
                }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 120_000
        socket.use { s ->
            val input = s.getInputStream()
            val output = s.getOutputStream()
            try {
                val headers = readHeaders(input) ?: run {
                    writeResponse(output, 400, """{"ok":false}""")
                    return
                }
                val method = headers.method
                val path = headers.path
                val auth = headers["authorization"].orEmpty()
                if (auth != "Bearer $token") {
                    writeResponse(output, 401, """{"ok":false}""")
                    return
                }
                if (headers["expect"].orEmpty().contains("100-continue", true)) {
                    output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
                    output.flush()
                }
                when {
                    method == "GET" && path == Protocol.PING_PATH -> {
                        // The name lets a sender label us without another round trip.
                        writeResponse(output, 200, """{"ok":true,"device":"${safeDeviceName(device)}"}""")
                    }
                    method == "PUT" && path == Protocol.PUT_PATH -> {
                        receive(headers, input, output, photo = true)
                    }
                    method == "PUT" && path == Protocol.PUT_FILE_PATH -> {
                        receive(headers, input, output, photo = false)
                    }
                    else -> writeResponse(output, 404, """{"ok":false}""")
                }
            } catch (e: Exception) {
                runCatching { writeResponse(output, 500, """{"ok":false}""") }
            }
        }
    }

    private fun receive(
        headers: RequestHeaders,
        input: java.io.InputStream,
        output: java.io.OutputStream,
        photo: Boolean,
    ) {
        val device = safeDeviceName(headers[Protocol.HEADER_DEVICE].orEmpty())
        val raw = headers[Protocol.HEADER_FILENAME].orEmpty()
        val fallback = when {
            !photo -> FALLBACK_FILE_NAME
            isVideoName(raw) -> FALLBACK_VIDEO_NAME
            else -> FALLBACK_PHOTO_NAME
        }
        val filename = safeFileName(raw, fallback)
        val album = safeAlbumName(decodeHeader(headers[Protocol.HEADER_ALBUM].orEmpty()))
        val declared = headers[Protocol.HEADER_SHA256].orEmpty().lowercase()
        val length = headers["content-length"]?.toLongOrNull() ?: -1L
        if (!Protocol.SHA256.matches(declared) || length < 1 || length > Protocol.MAX_BYTES) {
            writeResponse(output, 400, """{"ok":false}""")
            return
        }
        // Say so instead of half-writing it: the sender keeps the reason and retries.
        if (!roomFor(length)) {
            writeResponse(output, 400, """{"ok":false,"error":"space"}""")
            return
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val target = targetFor(photo, filename)
        try {
            val hex = if (Build.VERSION.SDK_INT >= 29) {
                writeMediaStore(input, length, digest, device, album, filename, declared, target)
            } else {
                writeLegacyFile(input, length, digest, device, album, filename, declared, target)
            }
            onReceived()
            writeResponse(output, 200, """{"ok":true,"sha256":"$hex"}""")
        } catch (e: HashMismatch) {
            writeResponse(output, 400, """{"ok":false,"error":"hash"}""")
        } catch (_: Exception) {
            writeResponse(output, 500, """{"ok":false}""")
        }
    }

    private fun writeMediaStore(
        input: java.io.InputStream,
        length: Long,
        digest: MessageDigest,
        device: String,
        album: String,
        filename: String,
        declared: String,
        target: Target,
    ): String {
        val resolver = context.contentResolver
        val collection = when {
            !target.gallery -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            target.video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relative = "${target.topDir}/PhoneInbox/$device/$album/"
        val name = uniqueName(existingNames(collection, relative), filename, target.fallback)
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, target.mimeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (target.gallery) put(MediaStore.Images.Media.DATE_TAKEN, now)
            put(MediaStore.MediaColumns.DATE_MODIFIED, now / 1000)
        }
        val uri = resolver.insert(collection, values) ?: error("insert")
        try {
            resolver.openOutputStream(uri)?.use { out -> copyHashed(input, out, length, digest) }
                ?: error("open")
            resolver.openFileDescriptor(uri, "rw")?.use { it.fileDescriptor.sync() }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (hex != declared) {
                resolver.delete(uri, null, null)
                throw HashMismatch()
            }
            resolver.update(
                uri,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                    // Only a photo carries the shot time in its own bytes; a video
                    // keeps the arrival time MediaStore was given at insert.
                    if (target.exifDate) put(MediaStore.Images.Media.DATE_TAKEN, dateTakenMillis(uri))
                    put(MediaStore.MediaColumns.DATE_MODIFIED, System.currentTimeMillis() / 1000)
                },
                null,
                null,
            )
            return hex
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private fun writeLegacyFile(
        input: java.io.InputStream,
        length: Long,
        digest: MessageDigest,
        device: String,
        album: String,
        filename: String,
        declared: String,
        target: Target,
    ): String {
        val dir = java.io.File(
            Environment.getExternalStoragePublicDirectory(target.topDir),
            "PhoneInbox/$device/$album",
        )
        if (!dir.exists() && !dir.mkdirs()) error("mkdir")
        val name = uniqueName(dir.list()?.toSet() ?: emptySet(), filename, target.fallback)
        val dest = java.io.File(dir, name)
        dest.outputStream().use { out ->
            copyHashed(input, out, length, digest)
            out.fd.sync()
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (hex != declared) {
            dest.delete()
            throw HashMismatch()
        }
        val taken = if (target.exifDate) dateTakenMillis(dest) else 0L
        android.media.MediaScannerConnection.scanFile(
            context,
            arrayOf(dest.absolutePath),
            arrayOf(target.mimeOf(name)),
        ) { _, uri ->
            if (uri == null || !target.exifDate) return@scanFile
            runCatching {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply {
                        put(MediaStore.Images.Media.DATE_TAKEN, taken)
                    },
                    null,
                    null,
                )
            }
        }
        return hex
    }

    /**
     * Where the bytes are allowed to land. A video row is rejected under
     * Pictures, so the gallery endpoint splits by extension; anything that is
     * not gallery material stays out of the gallery entirely.
     */
    private data class Target(
        val topDir: String,
        val fallback: String,
        val gallery: Boolean,
        val video: Boolean,
        val exifDate: Boolean,
    ) {
        fun mimeOf(name: String): String = when {
            !gallery -> fileMimeFromName(name)
            video -> videoMimeFromName(name)
            else -> mimeFromName(name)
        }
    }

    private fun targetFor(photo: Boolean, name: String): Target = when {
        !photo -> Target(
            topDir = Environment.DIRECTORY_DOWNLOADS,
            fallback = FALLBACK_FILE_NAME,
            gallery = false,
            video = false,
            exifDate = false,
        )
        isVideoName(name) -> Target(
            topDir = Environment.DIRECTORY_MOVIES,
            fallback = FALLBACK_VIDEO_NAME,
            gallery = true,
            video = true,
            exifDate = false,
        )
        else -> Target(
            topDir = Environment.DIRECTORY_PICTURES,
            fallback = FALLBACK_PHOTO_NAME,
            gallery = true,
            video = false,
            exifDate = true,
        )
    }

    /** The real size limit: what this phone can still hold. */
    private fun roomFor(length: Long): Boolean {
        val stat = runCatching {
            StatFs(Environment.getExternalStorageDirectory().path)
        }.getOrNull() ?: return true
        return stat.availableBytes - Protocol.SPACE_RESERVE_BYTES > length
    }

    private class HashMismatch : Exception()

    private fun dateTakenMillis(uri: Uri): Long = dateTakenMillis {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            ExifInterface(pfd.fileDescriptor)
        } ?: error("exif")
    }

    private fun dateTakenMillis(file: java.io.File): Long =
        dateTakenMillis { ExifInterface(file.absolutePath) }

    private fun dateTakenMillis(open: () -> ExifInterface): Long {
        val raw = runCatching {
            val exif = open()
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        }.getOrNull()
        return parseExifDateTaken(raw)
    }

    private fun decodeHeader(raw: String): String =
        runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

    private fun existingNames(collection: Uri, relative: String): Set<String> {
        val names = mutableSetOf<String>()
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        resolver.query(
            collection,
            projection,
            selection,
            arrayOf(relative),
            null,
        )?.use { cursor ->
            val idx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                names += cursor.getString(idx)
            }
        }
        return names
    }

    private fun copyHashed(
        input: java.io.InputStream,
        output: OutputStream,
        length: Long,
        digest: MessageDigest,
    ) {
        val buf = ByteArray(64 * 1024)
        var remaining = length
        while (remaining > 0) {
            val want = min(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, want)
            if (n <= 0) throw java.io.IOException("eof")
            output.write(buf, 0, n)
            digest.update(buf, 0, n)
            remaining -= n
        }
        output.flush()
    }

    private fun writeResponse(output: java.io.OutputStream, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        val head = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readHeaders(input: java.io.InputStream): RequestHeaders? {
        val raw = readUntilBlankLine(input) ?: return null
        val lines = raw.split("\r\n", "\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val parts = lines[0].split(" ")
        if (parts.size < 2) return null
        val map = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            map[key] = value
        }
        return RequestHeaders(parts[0].uppercase(), parts[1], map)
    }

    private fun readUntilBlankLine(input: java.io.InputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        var last = -1
        while (true) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            if (last == '\r'.code && b == '\n'.code) {
                val bytes = out.toByteArray()
                if (bytes.size >= 4 &&
                    bytes[bytes.size - 4] == '\r'.code.toByte() &&
                    bytes[bytes.size - 3] == '\n'.code.toByte() &&
                    bytes[bytes.size - 2] == '\r'.code.toByte() &&
                    bytes[bytes.size - 1] == '\n'.code.toByte()
                ) {
                    return out.toString(Charset.forName("ISO-8859-1").name())
                }
            }
            last = b
            if (out.size() > 16 * 1024) return null
        }
    }

    private data class RequestHeaders(
        val method: String,
        val path: String,
        private val map: Map<String, String>,
    ) {
        operator fun get(name: String): String? = map[name.lowercase()]
    }
}
