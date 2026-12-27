package com.onesplit.app.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.onesplit.app.R
import com.onesplit.app.app
import com.onesplit.app.ui.MainActivity

object Notifications {
    const val REMINDERS = "reminders"
    const val RECURRING = "recurring"

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(REMINDERS, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(RECURRING, context.getString(R.string.recurring), NotificationManager.IMPORTANCE_LOW),
            )
        )
    }

    fun askPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 33 && !allowed(activity)) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    private fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun show(context: Context, channel: String, id: Int, title: String, text: String, groupId: Long?, share: Intent? = null) {
        if (!allowed(context)) return
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (groupId != null) open.putExtra(MainActivity.EXTRA_GROUP, groupId).putExtra(MainActivity.EXTRA_BALANCES, channel == REMINDERS)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        // With the app lock on, amounts stay off the lock screen as well.
        val locked = context.app.prefs.lock
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(if (locked) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, id, open, flags))
        if (share != null) {
            notification.addAction(0, context.getString(R.string.send_message), PendingIntent.getActivity(context, id + 1_000_000, Intent.createChooser(share, null), flags))
        }
        NotificationManagerCompat.from(context).notify(channel, id, notification.build())
    }
}
