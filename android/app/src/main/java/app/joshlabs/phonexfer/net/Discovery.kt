package app.joshlabs.phonexfer.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

data class Endpoint(val host: String, val port: Int)

/**
 * The paired token is the identity, not the address. Whichever receiver answers
 * with it is the one we bound to, so a new DHCP lease costs nothing.
 */
fun pickEndpoint(candidates: List<Endpoint>, probe: (Endpoint) -> Boolean): Endpoint? =
    candidates.distinct().firstOrNull(probe)

object Discovery {
    const val TYPE = "_phonexfer._tcp."
    private const val FIND_MS = 5000L
    private const val RESOLVE_MS = 3000L

    /** Receiver side: announce on the LAN so a paired sender can find us again. */
    fun register(context: Context, name: String, port: Int): Closeable {
        val nsd = manager(context)
        val info = NsdServiceInfo().apply {
            serviceName = name.ifBlank { "phonexfer" }
            serviceType = TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        return Closeable { runCatching { nsd.unregisterService(listener) } }
    }

    /** Sender side: every receiver visible on this network, addresses resolved. */
    suspend fun find(context: Context): List<Endpoint> {
        val nsd = manager(context)
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { found.close() }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        val infos = mutableListOf<NsdServiceInfo>()
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { return emptyList() }
        withTimeoutOrNull(FIND_MS) {
            for (info in found) infos += info
        }
        runCatching { nsd.stopServiceDiscovery(listener) }
        // Resolve one at a time; concurrent resolves fail on older Android.
        return infos.distinctBy { it.serviceName }.mapNotNull { resolve(nsd, it) }
    }

    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo): Endpoint? =
        withTimeoutOrNull(RESOLVE_MS) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                        if (done.compareAndSet(false, true)) cont.resumeWith(Result.success(null))
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val host = resolved.host?.hostAddress
                        val endpoint = if (host.isNullOrBlank()) null else Endpoint(host, resolved.port)
                        if (done.compareAndSet(false, true)) cont.resumeWith(Result.success(endpoint))
                    }
                }
                runCatching { nsd.resolveService(info, listener) }.onFailure {
                    if (done.compareAndSet(false, true)) cont.resumeWith(Result.success(null))
                }
            }
        }

    private fun manager(context: Context) =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
}
