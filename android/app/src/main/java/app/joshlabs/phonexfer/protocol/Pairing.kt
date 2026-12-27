package app.joshlabs.phonexfer.protocol

data class Pairing(
    val token: String,
    val host: String,
    val port: Int,
) {
    fun encode(): String = "$PREFIX$token$SEP$host$SEP$port"

    companion object {
        const val PREFIX = "phonexfer/1/"
        private const val SEP = "/"
        private val TOKEN = Regex("^[a-f0-9]{16}$")
        private val HOST = Regex("^[0-9A-Za-z._:-]{1,64}$")

        fun parse(raw: String): Pairing? {
            val text = raw.trim()
            if (!text.startsWith(PREFIX)) return null
            val rest = text.removePrefix(PREFIX)
            val parts = rest.split(SEP)
            if (parts.size != 3) return null
            val token = parts[0].lowercase()
            val host = parts[1]
            val port = parts[2].toIntOrNull() ?: return null
            if (!TOKEN.matches(token)) return null
            if (!HOST.matches(host)) return null
            if (port !in 1..65535) return null
            return Pairing(token = token, host = host, port = port)
        }
    }
}
