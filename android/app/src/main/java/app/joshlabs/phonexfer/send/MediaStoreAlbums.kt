package app.joshlabs.phonexfer.send

import android.content.Context
import android.os.Build
import android.provider.MediaStore

data class Album(
    val id: Long,
    val name: String,
    val count: Int,
    val coverId: Long,
)

data class AlbumEntry(
    val bucketId: Long,
    val bucketName: String,
    val mediaId: Long,
)

/** Entries must arrive newest first; the first one seen becomes the album cover. */
fun groupAlbums(entries: List<AlbumEntry>): List<Album> {
    val covers = LinkedHashMap<Long, AlbumEntry>()
    val counts = HashMap<Long, Int>()
    for (entry in entries) {
        if (entry.bucketId == 0L) continue
        covers.getOrPut(entry.bucketId) { entry }
        counts[entry.bucketId] = (counts[entry.bucketId] ?: 0) + 1
    }
    return covers.values.map { entry ->
        Album(
            id = entry.bucketId,
            name = entry.bucketName,
            count = counts[entry.bucketId] ?: 0,
            coverId = entry.mediaId,
        )
    }
}

object MediaStoreAlbums {
    fun albums(context: Context): List<Album> = groupAlbums(readEntries(context, null))

    fun photoIds(context: Context, bucketId: Long, limit: Int): List<Long> =
        readEntries(context, bucketId).take(limit).map { it.mediaId }

    private fun readEntries(context: Context, bucketId: Long?): List<AlbumEntry> {
        val pathColumn = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.MediaColumns.RELATIVE_PATH
        } else {
            MediaItems.DATA
        }
        val projection = arrayOf(
            MediaItems.ID,
            MediaItems.BUCKET_ID,
            MediaItems.BUCKET_NAME,
            MediaItems.MEDIA_TYPE,
            pathColumn,
        )
        val selection = bucketId?.let { "${MediaItems.MEDIA_FILTER} AND ${MediaItems.BUCKET_ID} = ?" }
            ?: MediaItems.MEDIA_FILTER
        val args = bucketId?.let { arrayOf(it.toString()) }
        val order = "${MediaItems.DATE_ADDED} DESC"
        val out = ArrayList<AlbumEntry>()
        context.contentResolver.query(
            MediaItems.COLLECTION,
            projection,
            selection,
            args,
            order,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaItems.ID)
            val bucketIdx = cursor.getColumnIndexOrThrow(MediaItems.BUCKET_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaItems.BUCKET_NAME)
            val typeIdx = cursor.getColumnIndexOrThrow(MediaItems.MEDIA_TYPE)
            val pathIdx = cursor.getColumnIndex(pathColumn)
            while (cursor.moveToNext()) {
                val path = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""
                if (path.contains("PhoneInbox")) continue
                val bucket = cursor.getLong(bucketIdx)
                val name = cursor.getString(nameIdx).orEmpty()
                val id = cursor.getLong(idIdx)
                MediaItems.note(id, cursor.getInt(typeIdx))
                out += AlbumEntry(
                    bucketId = bucket,
                    bucketName = name.ifBlank { bucket.toString() },
                    mediaId = id,
                )
            }
        }
        return out
    }
}
