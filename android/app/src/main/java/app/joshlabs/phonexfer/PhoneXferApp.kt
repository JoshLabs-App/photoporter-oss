package app.joshlabs.phonexfer

import android.app.Application
import androidx.room.Room
import app.joshlabs.phonexfer.data.AppDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * The one item on the wire right now. Every item is read twice, once to hash and
 * once to send, so the phase says which pass the bytes belong to.
 */
data class Transfer(
    val name: String,
    val done: Long,
    val total: Long,
    val hashing: Boolean,
) {
    val fraction: Float
        get() = if (total <= 0L) 0f else (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

class PhoneXferApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var db: AppDatabase
        private set

    /** Services keep working while a screen is up, and wind down once it is gone. */
    @Volatile
    var onScreen: Boolean = false

    /** Null between items: the send screen falls back to the queue count. */
    val transfer = MutableStateFlow<Transfer?>(null)

    /** Bumped whenever the user cancels queued one-shot files; aborts in-flight hash/upload. */
    val cancelFilesGen = AtomicLong(0L)

    /** Hook registered by SendService to disconnect an active one-shot file HTTP upload. */
    @Volatile
    var abortActiveFileTransfer: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        db = Room.databaseBuilder(this, AppDatabase::class.java, "phonexfer.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
    }

    companion object {
        lateinit var instance: PhoneXferApp
            private set
    }
}
