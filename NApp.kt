package com.nbot.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log

class NApp : Application() {
    companion object {
        lateinit var instance: NApp
        const val CH = "nbot"
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH, "N Bot", NotificationManager.IMPORTANCE_LOW)
            )
        } catch (_: Throwable) {}
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                getSharedPreferences("nbot", MODE_PRIVATE).edit()
                    .putString("crash", Log.getStackTraceString(e)).commit()
            } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }
}
