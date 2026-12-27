package app.joshlabs.phonexfer.net

import android.content.ContentResolver
import android.net.Uri
import java.io.InputStream

/**
 * Bytes on their way out. The length has to be known before the first byte goes
 * on the wire, and the stream is opened twice — once to hash, once to send — so
 * nothing has to be copied anywhere first.
 */
interface Payload {
    val length: Long

    fun open(): InputStream
}

class UriPayload(
    private val resolver: ContentResolver,
    private val uri: Uri,
    override val length: Long,
) : Payload {
    override fun open(): InputStream = resolver.openInputStream(uri) ?: error("open")
}
