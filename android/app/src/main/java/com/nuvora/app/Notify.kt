package com.nuvora.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** Alerts while NUVORA is still running in the background. Message text is never shown. */
object Notify {
    var foreground = false

    fun newMessages(context: Context, count: Int) {
        if (count > 0) show(context, if (count == 1) "New message" else "$count new messages")
    }

    fun show(context: Context, text: String) {
        if (foreground) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("messages", "Messages", NotificationManager.IMPORTANCE_HIGH))
            android.app.Notification.Builder(context, "messages")
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context).setDefaults(android.app.Notification.DEFAULT_ALL)
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            manager.notify(1, builder.setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle("NUVORA")
                .setContentText(text)
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }
}
