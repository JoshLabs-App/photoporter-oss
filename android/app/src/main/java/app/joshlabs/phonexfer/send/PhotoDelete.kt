package app.joshlabs.phonexfer.send

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

object PhotoDelete {
    fun trySilentDelete(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * MediaStore rejects the whole batch if one id is already gone, so ask which
     * items are still there. Whatever is missing was deleted outside the app.
     */
    fun existingIds(context: Context, ids: List<Long>): List<Long> {
        val filter = bucketSelection(MediaItems.ID, ids) ?: return emptyList()
        val found = HashSet<Long>()
        context.contentResolver.query(
            MediaItems.COLLECTION,
            arrayOf(MediaItems.ID),
            "${MediaItems.MEDIA_FILTER} AND ${filter.first}",
            filter.second,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) found += cursor.getLong(0)
        }
        return ids.filter { it in found }
    }

    /** Null when the system cannot be asked; the caller then deletes what it may. */
    fun createDeleteSender(context: Context, uris: List<Uri>): IntentSender? {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        }.getOrNull()
    }

    /** A video id under the images collection points at nothing, so ask the table. */
    fun uriFor(context: Context, id: Long): Uri = MediaItems.uriFor(context, id)
}
