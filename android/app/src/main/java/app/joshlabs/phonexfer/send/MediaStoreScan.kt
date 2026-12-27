package app.joshlabs.phonexfer.send

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import app.joshlabs.phonexfer.data.PhotoDao
import app.joshlabs.phonexfer.data.PhotoRecord
import app.joshlabs.phonexfer.data.PhotoStatus

fun bucketSelection(column: String, bucketIds: List<Long>): Pair<String, Array<String>>? {
    if (bucketIds.isEmpty()) return null
    val placeholders = bucketIds.joinToString(",") { "?" }
    return "$column IN ($placeholders)" to bucketIds.map { it.toString() }.toTypedArray()
}

class MediaStoreScan(
    private val context: Context,
    private val dao: PhotoDao,
) {
    suspend fun scanNew(watchSinceSec: Long, sourceBucketIds: List<Long> = emptyList()) {
        val resolver = context.contentResolver
        val projection = mutableListOf(
            MediaItems.ID,
            MediaItems.NAME,
            MediaItems.SIZE,
            MediaItems.DATE_ADDED,
            MediaItems.DATE_TAKEN,
            MediaItems.MEDIA_TYPE,
        )
        if (Build.VERSION.SDK_INT >= 29) {
            projection += MediaStore.MediaColumns.RELATIVE_PATH
            projection += MediaStore.MediaColumns.IS_PENDING
        } else {
            projection += MediaItems.DATA
        }
        // Chosen albums mean everything in them, old items included; with none
        // chosen, only what was added after the send role was turned on.
        val bucketFilter = bucketSelection(MediaItems.BUCKET_ID, sourceBucketIds)
        val scope = bucketFilter?.first ?: "${MediaItems.DATE_ADDED} >= ?"
        val selection = "${MediaItems.MEDIA_FILTER} AND ($scope)"
        val args = bucketFilter?.second ?: arrayOf(watchSinceSec.toString())
        val known = dao.allIds().toHashSet()
        resolver.query(
            MediaItems.COLLECTION,
            projection.toTypedArray(),
            selection,
            args,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaItems.ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaItems.NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaItems.SIZE)
            val addedIdx = cursor.getColumnIndexOrThrow(MediaItems.DATE_ADDED)
            val takenIdx = cursor.getColumnIndex(MediaItems.DATE_TAKEN)
            val typeIdx = cursor.getColumnIndexOrThrow(MediaItems.MEDIA_TYPE)
            val pathIdx = if (Build.VERSION.SDK_INT >= 29) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else {
                cursor.getColumnIndex(MediaItems.DATA)
            }
            val pendingIdx = if (Build.VERSION.SDK_INT >= 29) {
                cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
            } else {
                -1
            }
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (id in known) continue
                if (pendingIdx >= 0 && cursor.getInt(pendingIdx) == 1) continue
                val path = if (pathIdx >= 0) cursor.getString(pathIdx).orEmpty() else ""
                if (path.contains("PhoneInbox")) continue
                val size = cursor.getLong(sizeIdx)
                if (size <= 0L) continue
                val added = cursor.getLong(addedIdx)
                val taken = if (takenIdx >= 0) cursor.getLong(takenIdx) else 0L
                val uri = MediaItems.uriFor(id, cursor.getInt(typeIdx))
                dao.insertIgnore(
                    PhotoRecord(
                        mediaId = id,
                        uri = uri.toString(),
                        displayName = cursor.getString(nameIdx) ?: "photo.jpg",
                        size = size,
                        dateTaken = if (taken > 0L) taken else added * 1000L,
                        dateAdded = added,
                        sha256 = null,
                        status = PhotoStatus.PENDING,
                        lastError = null,
                    ),
                )
            }
        }
    }
}
