package app.joshlabs.phonexfer.receive

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.joshlabs.phonexfer.send.MediaItems

data class InboxFolder(val label: String, val count: Int)

data class Inbox(val folders: List<InboxFolder>, val recent: List<Long>)

/** `Pictures/PhoneInbox/SM-S918W/AdobeLightroom/` becomes `SM-S918W/AdobeLightroom`. */
fun inboxFolderLabel(raw: String, hasFileName: Boolean): String {
    val after = raw.substringAfter("PhoneInbox/", "")
    if (after.isBlank()) return ""
    val trimmed = after.trim('/')
    return if (hasFileName) trimmed.substringBeforeLast('/', "") else trimmed
}

object InboxQuery {
    fun read(context: Context, recentLimit: Int): Inbox {
        val legacy = Build.VERSION.SDK_INT < 29
        val pathColumn = if (legacy) {
            MediaItems.DATA
        } else {
            MediaStore.MediaColumns.RELATIVE_PATH
        }
        val projection = arrayOf(MediaItems.ID, pathColumn, MediaItems.MEDIA_TYPE)
        // Videos are refused under Pictures, so the inbox spans two top folders
        // and puts them back together under the one source label.
        val prefixes = listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES).map {
            if (legacy) "%/$it/PhoneInbox/%" else "$it/PhoneInbox/%"
        }
        val counts = LinkedHashMap<String, Int>()
        val recent = ArrayList<Long>()
        context.contentResolver.query(
            MediaItems.COLLECTION,
            projection,
            "${MediaItems.MEDIA_FILTER} AND " +
                prefixes.joinToString(" OR ", prefix = "(", postfix = ")") { "$pathColumn LIKE ?" },
            prefixes.toTypedArray(),
            "${MediaItems.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaItems.ID)
            val pathIdx = cursor.getColumnIndexOrThrow(pathColumn)
            val typeIdx = cursor.getColumnIndexOrThrow(MediaItems.MEDIA_TYPE)
            while (cursor.moveToNext()) {
                val label = inboxFolderLabel(cursor.getString(pathIdx).orEmpty(), legacy)
                if (label.isBlank()) continue
                counts[label] = (counts[label] ?: 0) + 1
                if (recent.size < recentLimit) {
                    val id = cursor.getLong(idIdx)
                    MediaItems.note(id, cursor.getInt(typeIdx))
                    recent += id
                }
            }
        }
        return Inbox(
            folders = counts.map { InboxFolder(it.key, it.value) },
            recent = recent,
        )
    }
}
