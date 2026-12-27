package app.joshlabs.phonexfer.protocol

import java.security.MessageDigest

fun ByteArray.sha256Hex(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(this)
    return digest.joinToString("") { b -> "%02x".format(b) }
}

fun sha256HexOf(digest: MessageDigest): String =
    digest.digest().joinToString("") { b -> "%02x".format(b) }
