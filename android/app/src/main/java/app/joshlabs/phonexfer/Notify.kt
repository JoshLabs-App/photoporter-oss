package app.joshlabs.phonexfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

object Notify {
    const val CHANNEL = "xfer"
    const val SEND_ID = 21
    const val RECEIVE_ID = 22

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.notify_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        nm.createNotificationChannel(channel)
    }

    fun send(context: Context, text: String): Notification {
        ensureChannel(context)
        return base(context, context.getString(R.string.notify_send_title), text)
    }

    fun receive(context: Context, text: String): Notification {
        ensureChannel(context)
        return base(context, context.getString(R.string.notify_receive_title), text)
    }

    private fun base(context: Context, title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
