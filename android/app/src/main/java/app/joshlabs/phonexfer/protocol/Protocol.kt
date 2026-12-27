package app.joshlabs.phonexfer.protocol

object Protocol {
    const val PORT = 17412
    const val PUT_PATH = "/v1/photo"

    /** Same headers as a photo; the payload lands outside the picture folders. */
    const val PUT_FILE_PATH = "/v1/file"
    const val PING_PATH = "/v1/ping"
    const val HEADER_DEVICE = "X-Device"
    const val HEADER_FILENAME = "X-Filename"
    const val HEADER_ALBUM = "X-Album"
    const val HEADER_SHA256 = "X-Sha256"
    /**
     * Not a product limit, just a guard against a header claiming something
     * absurd. What really decides is free space on the receiving phone, which
     * the receiver checks per request.
     */
    const val MAX_BYTES = 64L * 1024L * 1024L * 1024L

    /** Never fill the inbox phone to the last byte. */
    const val SPACE_RESERVE_BYTES = 256L * 1024L * 1024L
    val SHA256 = Regex("^[a-fA-F0-9]{64}$")
}

private val PING_DEVICE = Regex("\"device\"\\s*:\\s*\"([^\"]*)\"")

/** Receivers older than this field just answer {"ok":true}; then we have no name. */
fun deviceFromPing(body: String): String {
    val raw = PING_DEVICE.find(body)?.groupValues?.get(1).orEmpty()
    return if (raw.isBlank()) "" else safeDeviceName(raw)
}
