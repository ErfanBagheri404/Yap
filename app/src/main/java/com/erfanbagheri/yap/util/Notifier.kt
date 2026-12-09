package com.erfanbagheri.yap.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.erfanbagheri.yap.MainActivity
import com.erfanbagheri.yap.R

class Notifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        val channels = context.getSystemService(NotificationManager::class.java)
        channels.createNotificationChannel(
            NotificationChannel(CH_MESSAGES, context.getString(R.string.notif_channel_messages), NotificationManager.IMPORTANCE_HIGH)
        )
        channels.createNotificationChannel(
            NotificationChannel(CH_SYNC, context.getString(R.string.notif_channel_sync), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun canNotify() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun message(chatId: String, title: String, text: String, ts: Long) {
        if (!canNotify()) return
        val n = NotificationCompat.Builder(context, CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(ts)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(openChat(chatId))
            .build()
        runCatching { manager.notify(chatId.hashCode(), n) }
    }

    fun clear(chatId: String) = manager.cancel(chatId.hashCode())

    fun sync(): Notification = NotificationCompat.Builder(context, CH_SYNC)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(context.getString(R.string.notif_sync_text))
        .setOngoing(true)
        .setSilent(true)
        .setShowWhen(false)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setContentIntent(openChat(null))
        .build()

    private fun openChat(chatId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (chatId != null) intent.putExtra(EXTRA_CHAT, chatId)
        return PendingIntent.getActivity(
            context,
            chatId?.hashCode() ?: 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val EXTRA_CHAT = "chatId"
        private const val CH_MESSAGES = "messages"
        private const val CH_SYNC = "sync"
    }
}
