package app.joshlabs.phonexfer.send

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size

object Thumbs {
    private const val EDGE = 256
    private val cache = LruCache<Long, Bitmap>(200)

    fun load(context: Context, mediaId: Long): Bitmap? {
        cache.get(mediaId)?.let { return it }
        val type = MediaItems.mediaType(context, mediaId)
        val bitmap = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.loadThumbnail(
                    MediaItems.uriFor(mediaId, type),
                    Size(EDGE, EDGE),
                    null,
                )
            } else if (MediaItems.isVideo(type)) {
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver,
                    mediaId,
                    MediaStore.Video.Thumbnails.MINI_KIND,
                    null,
                )
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(
                    context.contentResolver,
                    mediaId,
                    MediaStore.Images.Thumbnails.MINI_KIND,
                    null,
                )
            }
        }.getOrNull()
        if (bitmap != null) cache.put(mediaId, bitmap)
        return bitmap
    }
}
