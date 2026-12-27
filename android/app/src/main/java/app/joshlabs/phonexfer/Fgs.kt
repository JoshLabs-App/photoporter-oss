package app.joshlabs.phonexfer

import android.content.pm.ServiceInfo
import android.os.Build

/**
 * A copier the user switched on runs until they switch it off. Android 15 caps
 * `dataSync` at 6 hours a day and bans it at boot, so declare what this is
 * instead where the platform knows the type.
 */
object Fgs {
    val TYPE: Int
        get() = when {
            !BuildConfig.FOREGROUND_SERVICE_TYPED -> 0
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
}
