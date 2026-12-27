package app.joshlabs.phonexfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update for the sideload build: deploy_android.py publishes version.json
 * next to the APK, the app compares versionCode against its own, downloads the
 * APK into its cache and hands it to the system installer. The Play build never
 * runs any of this; Play delivers its own updates and forbids installing APKs.
 */
object Updater {
    private const val VERSION_URL = "https://photoporter-media.joshlabs.app/version.json"

    data class Release(val versionName: String, val versionCode: Int, val apkUrl: String, val notes: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        data class Ready(val release: Release, val apk: File) : State
        data class Failed(val release: Release?) : State
    }

    val enabled: Boolean get() = BuildConfig.FEATURE_SELF_UPDATE

    var state by mutableStateOf<State>(State.Idle)
        private set

    /**
     * "Later" quiets the launch check for this version for a few days, so a phone
     * that cannot install (blocked or stuck in the installer) is not nagged on
     * every start. The About row still checks on demand.
     */
    private const val SNOOZE_MS = 3L * 24 * 60 * 60 * 1000
    private var dismissed = false
    private var job: Job? = null

    /** [manual] comes from the About row: it reports "up to date" and failures too. */
    fun check(context: Context, scope: CoroutineScope, manual: Boolean) {
        if (!enabled || job?.isActive == true) return
        if (!manual && dismissed) return
        val app = context.applicationContext
        job = scope.launch {
            state = State.Checking
            val release = runCatching { withContext(Dispatchers.IO) { fetch() } }.getOrNull()
            withContext(Dispatchers.IO) { clearStale(app) }
            state = when {
                release == null -> if (manual) State.Failed(null) else State.Idle
                release.versionCode > BuildConfig.VERSION_CODE -> {
                    if (!manual && snoozed(app, release)) return@launch run { state = State.Idle }
                    val cached = apkFile(app, release)
                    if (cached.exists()) State.Ready(release, cached) else State.Available(release)
                }
                else -> if (manual) State.UpToDate else State.Idle
            }
        }
    }

    fun download(context: Context, scope: CoroutineScope, release: Release) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            state = State.Downloading(release, 0f)
            val apk = runCatching {
                withContext(Dispatchers.IO) {
                    fetchApk(app, release) { state = State.Downloading(release, it) }
                }
            }.getOrNull()
            state = if (apk != null) State.Ready(release, apk) else State.Failed(release)
        }
    }

    /**
     * Opens the system installer. The first time, Android wants the user to allow
     * this app to install apps; that sends them to Settings and they tap Install again.
     */
    fun install(context: Context, apk: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun dismiss(context: Context) {
        val release = when (val s = state) {
            is State.Available -> s.release
            is State.Downloading -> s.release
            is State.Ready -> s.release
            is State.Failed -> s.release
            else -> null
        }
        if (release != null) {
            prefs(context).edit()
                .putInt(KEY_SNOOZED_CODE, release.versionCode)
                .putLong(KEY_SNOOZED_AT, System.currentTimeMillis())
                .apply()
        }
        dismissed = true
        job?.cancel()
        state = State.Idle
    }

    private fun snoozed(context: Context, release: Release): Boolean {
        val p = prefs(context)
        return p.getInt(KEY_SNOOZED_CODE, 0) == release.versionCode &&
            System.currentTimeMillis() - p.getLong(KEY_SNOOZED_AT, 0) < SNOOZE_MS
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("updater", Context.MODE_PRIVATE)

    private const val KEY_SNOOZED_CODE = "snoozed_code"
    private const val KEY_SNOOZED_AT = "snoozed_at"

    private fun fetch(): Release {
        val conn = open(VERSION_URL)
        try {
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            return Release(
                versionName = json.optString("version"),
                versionCode = json.getInt("versionCode"),
                apkUrl = json.getString("apkUrl"),
                notes = json.optString("notes"),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchApk(context: Context, release: Release, onProgress: (Float) -> Unit): File {
        val target = apkFile(context, release)
        val part = File(target.path + ".part")
        val conn = open(release.apkUrl)
        try {
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastStep = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val step = (done * 100 / total).toInt()
                            if (step != lastStep) {
                                lastStep = step
                                onProgress(step / 100f)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        // A truncated or wrong file would only fail later inside the installer
        // with a vague "problem parsing the package"; catch it here instead.
        val info = context.packageManager.getPackageArchiveInfo(part.path, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info?.longVersionCode?.toInt() else info?.versionCode
        if (info?.packageName != context.packageName || code != release.versionCode) {
            part.delete()
            error("downloaded APK does not match version.json")
        }
        part.renameTo(target)
        return target
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-cache")
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            error("HTTP ${conn.responseCode} for $url")
        }
        return conn
    }

    private fun dir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    private fun apkFile(context: Context, release: Release) =
        File(dir(context), "photoporter-${release.versionCode}.apk")

    /** Once the new version is running, the APK that installed it is dead weight. */
    private fun clearStale(context: Context) {
        dir(context).listFiles()?.forEach { f ->
            val code = f.name.removePrefix("photoporter-").substringBefore('.').toIntOrNull()
            if (code == null || code <= BuildConfig.VERSION_CODE || f.name.endsWith(".part")) f.delete()
        }
    }
}
