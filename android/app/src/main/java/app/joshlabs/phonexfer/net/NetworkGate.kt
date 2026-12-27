package app.joshlabs.phonexfer.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.joshlabs.phonexfer.protocol.networkAllowed
import java.net.Inet4Address
import java.net.NetworkInterface

class NetworkGate(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun allowed(): Boolean {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val cell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return networkAllowed(wifi, cell)
    }

    companion object {
        fun localIpv4(): String? {
            val nifs = NetworkInterface.getNetworkInterfaces() ?: return null
            val found = mutableListOf<String>()
            for (nif in nifs) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                            return ip
                        }
                        found += ip
                    }
                }
            }
            return found.firstOrNull()
        }
    }
}
