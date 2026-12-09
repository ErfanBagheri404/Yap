package com.erfanbagheri.yap

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat

/**
 * Keeps the chat websocket alive while the app is backgrounded so incoming
 * messages still produce notifications.
 *
 * ponytail: no FCM, no boot receiver, no battery-optimization prompt. OEM
 * killers (MIUI) may still stop this; add FCM when delivery must be reliable.
 */
class SyncService : Service() {
    private val container get() = (application as YapApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, container.notifier.sync())
        container.repo.start()
        return START_STICKY
    }

    companion object {
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, SyncService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SyncService::class.java))
        }
    }
}
