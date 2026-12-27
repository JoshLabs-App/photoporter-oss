package app.joshlabs.phonexfer.send

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.util.concurrent.ConcurrentHashMap

/**
 * Photos and videos are one gallery to the user but two collections to
 * MediaStore. They share a single table underneath, so everything that has to
 * see both queries the files collection and keeps the type per row.
 */
object MediaItems {
    val COLLECTION: Uri = MediaStore.Files.getContentUri("external")

    // The classic column names, which the shared table answers to on every API
    // level this app supports.
    const val ID = MediaStore.MediaColumns._ID
    const val NAME = MediaStore.MediaColumns.DISPLAY_NAME
    const val SIZE = MediaStore.MediaColumns.SIZE
    const val DATE_ADDED = MediaStore.MediaColumns.DATE_ADDED
    const val DATA = MediaStore.MediaColumns.DATA
    const val DATE_TAKEN = MediaStore.Images.Media.DATE_TAKEN
    const val BUCKET_ID = MediaStore.Images.Media.BUCKET_ID
    const val BUCKET_NAME = MediaStore.Images.Media.BUCKET_DISPLAY_NAME
    const val MEDIA_TYPE = MediaStore.Files.FileColumns.MEDIA_TYPE

    private const val IMAGE = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    private const val VIDEO = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO

    /** Images and videos only: no audio, no documents that happen to sit nearby. */
    val MEDIA_FILTER = "$MEDIA_TYPE IN ($IMAGE, $VIDEO)"

    fun isVideo(mediaType: Int): Boolean = mediaType == VIDEO

    fun uriFor(id: Long, mediaType: Int): Uri = ContentUris.withAppendedId(
        if (isVideo(mediaType)) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        },
        id,
    )

    /** An id never changes type, and thumbnails ask once per tile. */
    private val types = ConcurrentHashMap<Long, Int>()

    /** A listing already read the type, so the tiles need not ask again. */
    fun note(id: Long, mediaType: Int) {
        types[id] = mediaType
    }

    fun mediaType(context: Context, id: Long): Int {
        types[id]?.let { return it }
        val found = context.contentResolver.query(
            ContentUris.withAppendedId(COLLECTION, id),
            arrayOf(MEDIA_TYPE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else null
        } ?: IMAGE
        types[id] = found
        return found
    }

    fun uriFor(context: Context, id: Long): Uri = uriFor(id, mediaType(context, id))
}
