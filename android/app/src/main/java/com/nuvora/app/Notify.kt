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

    /** A call alert with the phone's ringtone that opens the app when tapped. */
    fun ring(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val sound = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("calls", "Calls", NotificationManager.IMPORTANCE_HIGH)
            channel.setSound(sound, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            channel.enableVibration(true)
            manager.createNotificationChannel(channel)
            android.app.Notification.Builder(context, "calls")
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context).setSound(sound)
        }
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val call = builder.setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("Incoming NUVORA call")
            .setContentText("Tap to answer").setCategory(android.app.Notification.CATEGORY_CALL)
            .setContentIntent(open).setFullScreenIntent(
                PendingIntent.getActivity(
                    context, 2, Intent(context, IncomingCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
                true,
            ).setAutoCancel(true).build()
        call.flags = call.flags or android.app.Notification.FLAG_INSISTENT
        if (Build.VERSION.SDK_INT >= 26) call.extras.putBoolean("nuvora.call", true)
        runCatching { manager.notify(2, call) }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ manager.cancel(2) }, 45000)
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
