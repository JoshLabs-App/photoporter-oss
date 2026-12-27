package app.joshlabs.phonexfer.protocol

const val FALLBACK_PHOTO_NAME = "photo.jpg"
const val FALLBACK_VIDEO_NAME = "video.mp4"
const val FALLBACK_FILE_NAME = "file.bin"
const val OCTET_STREAM = "application/octet-stream"

fun uniqueName(existing: Set<String>, name: String, fallback: String = FALLBACK_PHOTO_NAME): String {
    val safe = safeFileName(name, fallback)
    if (safe !in existing) return safe
    val dot = safe.lastIndexOf('.')
    val base = if (dot > 0) safe.substring(0, dot) else safe
    val ext = if (dot > 0) safe.substring(dot) else ""
    var i = 2
    while ("$base-$i$ext" in existing) i++
    return "$base-$i$ext"
}

fun safeFileName(name: String, fallback: String = FALLBACK_PHOTO_NAME): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
    val cleaned = base.replace(Regex("[^A-Za-z0-9._\\-()+ ]"), "_")
    val out = cleaned.ifBlank { fallback }
    return out.take(120)
}

fun safeAlbumName(name: String): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\')
    val cleaned = base.replace(Regex("[\\p{Cntrl}/\\\\:*?\"<>|]"), "_").trim(' ', '.')
    return cleaned.take(60).ifBlank { "album" }
}

fun safeDeviceName(name: String): String {
    val cleaned = name.trim().replace(Regex("[^A-Za-z0-9._\\-]"), "_")
    return cleaned.take(40).ifBlank { "phone" }
}

fun mimeFromName(name: String): String {
    val lower = name.lowercase()
    return when {
        lower.endsWith(".png") -> "image/png"
        lower.endsWith(".webp") -> "image/webp"
        lower.endsWith(".heic") -> "image/heic"
        lower.endsWith(".heif") -> "image/heif"
        lower.endsWith(".gif") -> "image/gif"
        else -> "image/jpeg"
    }
}

private val VIDEO_MIMES = mapOf(
    "mp4" to "video/mp4",
    "m4v" to "video/mp4",
    "mov" to "video/quicktime",
    "3gp" to "video/3gpp",
    "3gpp" to "video/3gpp",
    "mkv" to "video/x-matroska",
    "webm" to "video/webm",
    "avi" to "video/x-msvideo",
)

/**
 * The gallery endpoint carries photos and videos alike, so the receiver reads the
 * extension to know which MediaStore collection the bytes belong in.
 */
fun isVideoName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in VIDEO_MIMES

fun videoMimeFromName(name: String): String =
    VIDEO_MIMES[name.substringAfterLast('.', "").lowercase()] ?: "video/mp4"

// Enough for MediaStore to index the common picks; anything else stays opaque
// bytes, which still open by extension.
private val FILE_MIMES = mapOf(
    "jpg" to "image/jpeg",
    "jpeg" to "image/jpeg",
    "png" to "image/png",
    "webp" to "image/webp",
    "heic" to "image/heic",
    "heif" to "image/heif",
    "gif" to "image/gif",
    "mp3" to "audio/mpeg",
    "m4a" to "audio/mp4",
    "wav" to "audio/wav",
    "pdf" to "application/pdf",
    "zip" to "application/zip",
    "txt" to "text/plain",
    "csv" to "text/csv",
)

fun fileMimeFromName(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return FILE_MIMES[ext] ?: VIDEO_MIMES[ext] ?: OCTET_STREAM
}
