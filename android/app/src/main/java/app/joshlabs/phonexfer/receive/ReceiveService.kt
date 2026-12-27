package app.joshlabs.phonexfer.receive

import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.joshlabs.phonexfer.BuildConfig
import app.joshlabs.phonexfer.Fgs
import app.joshlabs.phonexfer.Notify
import app.joshlabs.phonexfer.PhoneXferApp
import app.joshlabs.phonexfer.R
import app.joshlabs.phonexfer.net.Discovery
import app.joshlabs.phonexfer.net.NetworkGate
import app.joshlabs.phonexfer.net.ReceiveServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable

class ReceiveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: ReceiveServer? = null
    private var announce: Closeable? = null

    @Volatile
    private var lastPhotoMs = System.currentTimeMillis()

    override fun onCreate() {
        super.onCreate()
        val prefs = (application as PhoneXferApp).prefs
        val ip = NetworkGate.localIpv4() ?: "0.0.0.0"
        if (BuildConfig.FOREGROUND_SERVICE_TYPED) {
            ServiceCompat.startForeground(
                this,
                Notify.RECEIVE_ID,
                Notify.receive(this, getString(R.string.notify_listening, ip, prefs.receivePort)),
                Fgs.TYPE,
            )
        }
        val server = ReceiveServer(
            context = this,
            token = prefs.receiveToken,
            port = prefs.receivePort,
            device = prefs.deviceName,
            onReceived = {
                lastPhotoMs = System.currentTimeMillis()
                prefs.bumpReceived()
                NotificationManagerCompat.from(this).notify(
                    Notify.RECEIVE_ID,
                    Notify.receive(
                        this,
                        getString(R.string.notify_received, prefs.receivedCount, ip, prefs.receivePort),
                    ),
                )
            },
        )
        this.server = server
        server.start()
        // Lets a paired sender find us again after the router hands out a new IP.
        announce = runCatching { Discovery.register(this, prefs.deviceName, prefs.receivePort) }
            .getOrNull()
        scope.launch { windDown() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Opening the app is what asks us to listen, so it also buys more time.
        lastPhotoMs = System.currentTimeMillis()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        announce?.close()
        announce = null
        server?.stop()
        server = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Nothing arriving and nobody watching: stop listening instead of hanging around. */
    private suspend fun windDown() {
        val app = application as PhoneXferApp
        while (scope.isActive) {
            delay(CHECK_MS)
            if (app.onScreen) continue
            if (System.currentTimeMillis() - lastPhotoMs > IDLE_STOP_MS) {
                stopSelf()
                return
            }
        }
    }

    companion object {
        private const val CHECK_MS = 5_000L
        private const val IDLE_STOP_MS = 60_000L

        fun start(context: android.content.Context) {
            val intent = Intent(context, ReceiveService::class.java)
            if (BuildConfig.FOREGROUND_SERVICE_TYPED) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: android.content.Context) {
            context.stopService(Intent(context, ReceiveService::class.java))
        }
    }
}
