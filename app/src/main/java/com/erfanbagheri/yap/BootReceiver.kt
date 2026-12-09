package com.erfanbagheri.yap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the socket foreground service after reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        if ((context.applicationContext as YapApp).container.prefs.token != null) {
            SyncService.start(context)
        }
    }
}
