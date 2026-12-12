package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.di.AppModule

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.soundboxpro.WATCHDOG_CHECK") {
            try {
                AppModule.getOrInit(context)
                val settings = AppModule.settingsRepository?.getLatestSettings()
                if (settings == null || settings.isEnabled || settings.appLockEnabled) {
                    PaymentNotificationListener.rebindIfDisconnected(context)
                    if (!SoundBoxForegroundService.isRunning) {
                        SoundBoxForegroundService.start(context)
                    }
                }
            } catch (e: Throwable) {
                Log.w("WatchdogReceiver", "Watchdog check failed: ${e.message}")
            }
        }
    }
}
