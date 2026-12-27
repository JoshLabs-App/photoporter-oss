package app.joshlabs.phonexfer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.joshlabs.phonexfer.data.PhotoStatus
import app.joshlabs.phonexfer.protocol.Pairing
import app.joshlabs.phonexfer.receive.ReceiveService
import app.joshlabs.phonexfer.send.PhotoDelete
import app.joshlabs.phonexfer.send.Picked
import app.joshlabs.phonexfer.send.PickedItems
import app.joshlabs.phonexfer.send.SendService
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notify.ensureChannel(this)
        setContent {
            val app = application as PhoneXferApp
            val scope = rememberCoroutineScope()
            var role by remember { mutableStateOf(app.prefs.role) }
            var tick by remember { mutableIntStateOf(0) }
            var picking by remember { mutableStateOf(false) }
            var stagingFiles by remember { mutableStateOf(false) }
            var stagingJob by remember { mutableStateOf<Job?>(null) }
            var pendingDeleteIds by remember { mutableStateOf(listOf<Long>()) }
            val refresh = { tick++ }

            // The receiver needs the same read access to list what landed in the inbox.
            val photoPerms = remember { photoPermissions() }

            val sendPerms = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) { granted ->
                if (granted.values.all { it }) {
                    applyRole(Prefs.ROLE_SEND)
                    role = Prefs.ROLE_SEND
                }
            }
            val receivePerms = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                applyRole(Prefs.ROLE_RECEIVE)
                role = Prefs.ROLE_RECEIVE
            }
            val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
                val contents = result.contents ?: return@rememberLauncherForActivityResult
                savePairing(contents)
                refresh()
            }
            val announce: (Picked) -> Unit = { picked ->
                val text = if (picked.skipped > 0) {
                    getString(R.string.picked_added, picked.added) +
                        getString(R.string.picked_skipped, picked.skipped)
                } else {
                    getString(R.string.picked_added, picked.added)
                }
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
            }
            val enqueue: (suspend () -> Picked) -> Unit = { work ->
                scope.launch {
                    val picked = withContext(Dispatchers.IO) { work() }
                    announce(picked)
                    if (picked.added > 0) SendService.start(this@MainActivity)
                    refresh()
                }
            }
            val enqueueFiles: (suspend (() -> Boolean) -> Picked) -> Unit = { work ->
                val gen = app.cancelFilesGen.get()
                stagingFiles = true
                stagingJob = scope.launch {
                    try {
                        val cancelled = { app.cancelFilesGen.get() != gen }
                        val picked = withContext(Dispatchers.IO) { work(cancelled) }
                        if (cancelled()) {
                            withContext(Dispatchers.IO) { app.db.photos().deletePendingFiles() }
                        } else {
                            announce(picked)
                            if (picked.added > 0) SendService.start(this@MainActivity)
                        }
                    } finally {
                        if (app.cancelFilesGen.get() == gen) stagingFiles = false
                        refresh()
                    }
                }
            }
            val pickFiles = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments(),
            ) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                uris.forEach { takeRead(it) }
                enqueueFiles { cancelled ->
                    PickedItems.addFiles(this@MainActivity, app.db.photos(), uris, cancelled)
                }
            }
            val pickFolder = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree(),
            ) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                takeRead(uri)
                enqueueFiles { cancelled ->
                    PickedItems.addTree(this@MainActivity, app.db.photos(), uri, cancelled)
                }
            }
            val delete = rememberLauncherForActivityResult(
                ActivityResultContracts.StartIntentSenderForResult(),
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val ids = pendingDeleteIds
                    scope.launch {
                        ids.forEach { id ->
                            app.db.photos().setStatus(id, PhotoStatus.DELETED, null)
                        }
                    }
                }
                pendingDeleteIds = emptyList()
                refresh()
            }

            LaunchedEffect(role) { syncServices(role) }

            AppRoot(
                role = role,
                tick = tick,
                picking = picking,
                onChooseSend = {
                    if (hasAll(photoPerms)) {
                        applyRole(Prefs.ROLE_SEND)
                        role = Prefs.ROLE_SEND
                    } else {
                        sendPerms.launch(photoPerms)
                    }
                },
                onChooseReceive = {
                    if (hasAll(photoPerms)) {
                        applyRole(Prefs.ROLE_RECEIVE)
                        role = Prefs.ROLE_RECEIVE
                    } else {
                        receivePerms.launch(photoPerms)
                    }
                },
                onScan = {
                    scan.launch(
                        ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setBeepEnabled(false)
                            .setOrientationLocked(true),
                    )
                },
                onPairing = { text ->
                    savePairing(text)
                    refresh()
                },
                onToggleAutoDelete = {
                    app.prefs.autoDelete = !app.prefs.autoDelete
                    refresh()
                },
                onAllFiles = {
                    if (Build.VERSION.SDK_INT >= 30) {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        intent.data = Uri.parse("package:$packageName")
                        startActivity(intent)
                    }
                },
                allFilesGranted = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager(),
                // Android 10 has no write permission left and no all-files access yet,
                // so a silent delete can never succeed there.
                autoDeleteAvailable = BuildConfig.FEATURE_AUTO_DELETE && Build.VERSION.SDK_INT != 29,
                onDeleteSent = { ids ->
                    scope.launch {
                        val dao = app.db.photos()
                        val live = withContext(Dispatchers.IO) {
                            PhotoDelete.existingIds(this@MainActivity, ids)
                        }.toSet()
                        // Gone from the phone already: the ledger just catches up.
                        ids.filterNot { it in live }.forEach { id ->
                            dao.setStatus(id, PhotoStatus.DELETED, null)
                        }
                        val remaining = ids.filter { it in live }
                        val sender = withContext(Dispatchers.IO) {
                            PhotoDelete.createDeleteSender(
                                this@MainActivity,
                                remaining.map { PhotoDelete.uriFor(this@MainActivity, it) },
                            )
                        }
                        if (sender == null) {
                            val removed = withContext(Dispatchers.IO) {
                                remaining.filter {
                                    PhotoDelete.trySilentDelete(
                                        this@MainActivity,
                                        PhotoDelete.uriFor(this@MainActivity, it),
                                    )
                                }
                            }
                            removed.forEach { dao.setStatus(it, PhotoStatus.DELETED, null) }
                        } else {
                            pendingDeleteIds = remaining
                            delete.launch(IntentSenderRequest.Builder(sender).build())
                        }
                        refresh()
                    }
                },
                onSelectPeer = { token ->
                    app.prefs.selectPeer(token)
                    SendService.start(this)
                    refresh()
                },
                onPickSource = { picking = true },
                onPickFiles = { pickFiles.launch(arrayOf("*/*")) },
                onPickFolder = { pickFolder.launch(null) },
                stagingFiles = stagingFiles,
                onCancelFiles = {
                    app.cancelFilesGen.incrementAndGet()
                    stagingJob?.cancel()
                    stagingJob = null
                    stagingFiles = false
                    app.abortActiveFileTransfer?.invoke()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val dao = app.db.photos()
                            val pendingFiles = dao.listPendingFiles()
                            dao.deletePendingFiles()
                            pendingFiles.forEach { releaseRead(Uri.parse(it.uri)) }
                            app.abortActiveFileTransfer?.invoke()
                        }
                        refresh()
                    }
                },
                onSendPhotos = { ids ->
                    picking = false
                    enqueue { PickedItems.addPhotos(this@MainActivity, app.db.photos(), ids) }
                },
                onPickerBack = { picking = false },
                onSourcesSaved = { albums ->
                    if (app.prefs.sourceBucketIds != albums.map { it.first }) {
                        app.prefs.setSources(albums)
                        // The old sources' queue no longer matches what the user chose.
                        scope.launch { app.db.photos().deletePending() }
                    }
                    picking = false
                    refresh()
                },
                onOpenPhoto = ::openPhoto,
                onChangeRole = {
                    SendService.stop(this)
                    ReceiveService.stop(this)
                    app.prefs.role = Prefs.ROLE_UNSET
                    role = Prefs.ROLE_UNSET
                },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as PhoneXferApp
        app.onScreen = true
        syncServices(app.prefs.role)
    }

    override fun onStop() {
        (application as PhoneXferApp).onScreen = false
        super.onStop()
    }

    /**
     * The send service opens picked documents after the picker is gone, so the
     * read grant has to outlive it. It is handed back once the bytes are across.
     */
    private fun takeRead(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun releaseRead(uri: Uri) {
        runCatching {
            contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun applyRole(role: String) {
        val prefs = (application as PhoneXferApp).prefs
        prefs.role = role
        if (role == Prefs.ROLE_SEND) prefs.ensureWatchSince()
        syncServices(role)
    }

    private fun savePairing(text: String) {
        val pairing = Pairing.parse(text) ?: return
        val prefs = (application as PhoneXferApp).prefs
        // The name arrives with the first ping; the token is enough to remember it.
        prefs.rememberPeer(pairing.token, "", pairing.host, pairing.port)
        prefs.destHost = pairing.host
        prefs.destPort = pairing.port
        prefs.destToken = pairing.token
    }

    private fun syncServices(role: String) {
        when (role) {
            Prefs.ROLE_SEND -> {
                ReceiveService.stop(this)
                SendService.start(this)
            }
            Prefs.ROLE_RECEIVE -> {
                SendService.stop(this)
                ReceiveService.start(this)
            }
            else -> {
                SendService.stop(this)
                ReceiveService.stop(this)
            }
        }
    }

    private fun openPhoto(mediaId: Long) {
        val uri = PhotoDelete.uriFor(this, mediaId)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri) ?: "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.open_photo_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun photoPermissions(): Array<String> {
        return buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
                add(Manifest.permission.READ_MEDIA_VIDEO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.toTypedArray()
    }

    private fun hasAll(perms: Array<String>): Boolean {
        return perms.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}
