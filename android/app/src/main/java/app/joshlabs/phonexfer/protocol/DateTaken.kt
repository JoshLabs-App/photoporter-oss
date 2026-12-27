package app.joshlabs.phonexfer.protocol

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val EXIF_DATE = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

/** MediaStore DATE_TAKEN is millis. Empty or unreadable EXIF falls back to now. */
fun parseExifDateTaken(raw: String?, nowMillis: Long = System.currentTimeMillis()): Long {
    val text = raw?.trim().orEmpty()
    if (text.length < 19) return nowMillis
    val parsed = runCatching {
        LocalDateTime.parse(text.substring(0, 19), EXIF_DATE)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }.getOrNull()
    return if (parsed != null && parsed > 0L) parsed else nowMillis
}
