package com.anandu.bikegauge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Optional auto-start after reboot (off by default, toggle in Settings). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs(context)
        if (prefs.startOnBoot && prefs.autoConnect) {
            GaugeService.start(context)
        }
    }
}
