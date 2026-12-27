package app.joshlabs.phonexfer.send

import android.app.Service
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.joshlabs.phonexfer.BuildConfig
import app.joshlabs.phonexfer.Fgs
import app.joshlabs.phonexfer.Notify
import app.joshlabs.phonexfer.PhoneXferApp
import app.joshlabs.phonexfer.Prefs
import app.joshlabs.phonexfer.Transfer
import app.joshlabs.phonexfer.data.ItemKind
import app.joshlabs.phonexfer.data.PhotoStatus
import app.joshlabs.phonexfer.net.Discovery
import app.joshlabs.phonexfer.net.NetworkGate
import app.joshlabs.phonexfer.net.SendClient
import app.joshlabs.phonexfer.net.UriPayload
import app.joshlabs.phonexfer.net.pickEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.util.concurrent.CancellationException

class SendService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var scan: MediaStoreScan
    private lateinit var gate: NetworkGate
    private var loopJob: Job? = null
    private var lastRebindMs = 0L
    private var lastPublishMs = 0L
    @Volatile
    private var lastProgressMs = System.currentTimeMillis()
    @Volatile
    private var activeFileConn: HttpURLConnection? = null

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scope.launch {
                val prefs = app().prefs
                scan.scanNew(prefs.watchSinceSec, prefs.sourceBucketIds)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.FOREGROUND_SERVICE_TYPED) {
            ServiceCompat.startForeground(
                this,
                Notify.SEND_ID,
                Notify.send(this, getString(app.joshlabs.phonexfer.R.string.notify_waiting)),
                Fgs.TYPE,
            )
        }
        scan = MediaStoreScan(this, app().db.photos())
        gate = NetworkGate(this)
        // Two collections, one gallery: a new clip has to wake the loop like a photo.
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            observer,
        )
        contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            true,
            observer,
        )
        app().abortActiveFileTransfer = {
            runCatching { activeFileConn?.disconnect() }
        }
        loopJob = scope.launch { loop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Opening the app is what asks for a transfer, so it also buys more time.
        lastProgressMs = System.currentTimeMillis()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        app().abortActiveFileTransfer = null
        runCatching { activeFileConn?.disconnect() }
        activeFileConn = null
        contentResolver.unregisterContentObserver(observer)
        loopJob?.cancel()
        scope.cancel()
        app().transfer.value = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun loop() {
        val dao = app().db.photos()
        val prefs = app().prefs
        prefs.ensureWatchSince()
        scan.scanNew(prefs.watchSinceSec, prefs.sourceBucketIds)
        var nextProbeMs = 0L
        while (scope.isActive) {
            if (doneForNow()) {
                stopSelf()
                return
            }
            if (!prefs.destReady) {
                notifyText(getString(app.joshlabs.phonexfer.R.string.notify_need_pair))
                delay(2000)
                continue
            }
            if (!gate.allowed()) {
                notifyText(getString(app.joshlabs.phonexfer.R.string.notify_need_net))
                delay(2000)
                continue
            }
            // The saved address goes stale on a new lease, and one mDNS round can
            // be lost, so keep checking instead of giving up after the first try.
            if (System.currentTimeMillis() >= nextProbeMs) {
                if (!reachable(prefs)) rebind(prefs)
                nextProbeMs = System.currentTimeMillis() + PROBE_GAP_MS
            }
            scan.scanNew(prefs.watchSinceSec, prefs.sourceBucketIds)
            val next = dao.nextPending()
            if (next == null) {
                val n = dao.count(PhotoStatus.PENDING)
                notifyText(getString(app.joshlabs.phonexfer.R.string.notify_idle, n))
                delay(1500)
                continue
            }
            notifyText(getString(app.joshlabs.phonexfer.R.string.notify_sending, next.displayName))
            val fileGen = app().cancelFilesGen.get()
            try {
                if (sendOne(prefs, next.mediaId, fileGen)) {
                    lastProgressMs = System.currentTimeMillis()
                }
            } catch (e: CancellationException) {
                if (!scope.isActive) throw e
            } catch (e: Exception) {
                if (next.kind == ItemKind.FILE && app().cancelFilesGen.get() != fileGen) {
                    continue
                }
                dao.setStatus(next.mediaId, PhotoStatus.PENDING, e.message?.take(200))
                if (!reachable(prefs)) rebind(prefs)
                delay(3000)
            }
        }
    }

    /** Nothing moved for a while and nobody is watching: let the notification go. */
    private fun doneForNow(): Boolean {
        if (app().onScreen) return false
        return System.currentTimeMillis() - lastProgressMs > IDLE_STOP_MS
    }

    private fun reachable(prefs: Prefs): Boolean {
        val name = SendClient(prefs.destHost, prefs.destPort, prefs.destToken)
            .ping()
            .getOrElse { return false }
        prefs.rememberPeer(prefs.destToken, name, prefs.destHost, prefs.destPort)
        return true
    }

    /** Same token, new address: the receiver moved, the pairing did not. */
    private suspend fun rebind(prefs: Prefs): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastRebindMs < REBIND_GAP_MS) return false
        lastRebindMs = now
        notifyText(getString(app.joshlabs.phonexfer.R.string.notify_finding))
        val hit = pickEndpoint(Discovery.find(this)) { endpoint ->
            SendClient(endpoint.host, endpoint.port, prefs.destToken).ping().isSuccess
        } ?: return false
        prefs.destHost = hit.host
        prefs.destPort = hit.port
        reachable(prefs)
        return true
    }

    private suspend fun sendOne(prefs: Prefs, id: Long, fileGen: Long): Boolean {
        val dao = app().db.photos()
        val row = dao.get(id) ?: return false
        val uri = Uri.parse(row.uri)
        val isPhoto = row.kind == ItemKind.PHOTO
        val isCancelled = { !isPhoto && app().cancelFilesGen.get() != fileGen }
        if (isCancelled()) return false
        // A camera write can still be in flight; a picked document is already whole.
        if (isPhoto && !stable(uri, row.size)) {
            delay(2000)
            return false
        }
        val length = lengthOf(uri, row.size)
        // No readable bytes behind the row. A picked document can be moved away or
        // its grant revoked, and then the one shot can never happen: it leaves the
        // queue instead of stalling everything behind it. A photo is worth a retry.
        if (length <= 0L) {
            if (isPhoto) error("size")
            dao.delete(id)
            return false
        }
        val payload = UriPayload(contentResolver, uri, length)
        val client = SendClient(prefs.destHost, prefs.destPort, prefs.destToken)
        val sha = try {
            val name = row.displayName
            publish(name, 0L, length, hashing = true)
            val hashed = client.hash(payload, isCancelled) { done -> publish(name, done, length, true) }
            publish(name, 0L, length, hashing = false)
            if (isPhoto) {
                client.putPhoto(payload, prefs.deviceName, name, albumOf(uri), hashed) { done ->
                    publish(name, done, length, false)
                }.getOrThrow()
            } else {
                client.putFile(
                    payload,
                    prefs.deviceName,
                    name,
                    row.album,
                    hashed,
                    isCancelled = isCancelled,
                    onConnect = { conn ->
                        activeFileConn = conn
                        if (isCancelled()) runCatching { conn.disconnect() }
                    },
                ) { done ->
                    publish(name, done, length, false)
                }.getOrThrow()
            }
            hashed
        } finally {
            activeFileConn = null
            app().transfer.value = null
        }
        dao.setStatus(id, PhotoStatus.SENT, null, sha)
        // Auto-delete is a promise about camera originals, not about picked files.
        if (isPhoto && BuildConfig.FEATURE_AUTO_DELETE && prefs.autoDelete && PhotoDelete.trySilentDelete(this, uri)) {
            dao.setStatus(id, PhotoStatus.DELETED, null, sha)
        }
        if (!isPhoto) releaseRead(uri)
        return true
    }

    /**
     * Content-Length has to be declared before the body goes out, and knowing it
     * is what lets us read straight from the source instead of staging a copy.
     * The descriptor is the authority; the queued size is the fallback for the
     * providers that do not answer.
     */
    private fun lengthOf(uri: Uri, recorded: Long): Long {
        val probed = runCatching {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        return when {
            probed > 0L -> probed
            recorded > 0L -> recorded
            else -> 0L
        }
    }

    /**
     * A one-shot pick holds a persisted read grant so this service can still open
     * it after the picker closed. Once the bytes are across it is dead weight, and
     * the system caps how many grants an app may hold. Folder grants live on the
     * tree URI, so releasing a child of one is a no-op.
     */
    private fun releaseRead(uri: Uri) {
        runCatching {
            contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    /** The receiver mirrors this folder name, so the inbox matches the source phone. */
    private fun albumOf(uri: Uri): String {
        val projection = arrayOf(MediaItems.BUCKET_NAME)
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0).orEmpty()
                if (name.isNotBlank()) return name
            }
        }
        return ""
    }

    private fun stable(uri: Uri, expected: Long): Boolean {
        val projection = arrayOf(
            MediaItems.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return false
            val size = cursor.getLong(0)
            val modified = cursor.getLong(1)
            val nowSec = System.currentTimeMillis() / 1000L
            if (size <= 0L) return false
            if (nowSec - modified < 2) return false
            return size == expected || expected <= 0L
        }
        return false
    }

    /**
     * A 64 KB chunk goes by faster than a frame draws, so the screen only hears
     * about a few of them a second. The first and last of a pass always go out:
     * they are what move the bar to empty and to full.
     */
    private fun publish(name: String, done: Long, total: Long, hashing: Boolean) {
        val now = System.currentTimeMillis()
        if (done in 1 until total && now - lastPublishMs < PROGRESS_GAP_MS) return
        lastPublishMs = now
        app().transfer.value = Transfer(name, done, total, hashing)
    }

    private fun notifyText(text: String) {
        NotificationManagerCompat.from(this).notify(Notify.SEND_ID, Notify.send(this, text))
    }

    private fun app() = application as PhoneXferApp

    companion object {
        private const val REBIND_GAP_MS = 15_000L
        private const val PROBE_GAP_MS = 30_000L
        private const val IDLE_STOP_MS = 60_000L
        private const val PROGRESS_GAP_MS = 200L

        fun start(context: android.content.Context) {
            val intent = Intent(context, SendService::class.java)
            if (BuildConfig.FOREGROUND_SERVICE_TYPED) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: android.content.Context) {
            context.stopService(Intent(context, SendService::class.java))
        }
    }
}
