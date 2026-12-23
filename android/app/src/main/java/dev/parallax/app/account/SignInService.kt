// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

/** Keeps the localhost callback listener alive while the user approves in their browser. */
class SignInService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "ChatGPT sign-in", NotificationManager.IMPORTANCE_LOW))
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Connect Parallax to ChatGPT")
            .setContentText("Finish in your browser, then return to Parallax.")
            .setOngoing(true)
            .apply { if (launch != null) setContentIntent(PendingIntent.getActivity(this@SignInService, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notification)
        ready.complete(Unit)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ready.complete(Unit)
        return START_NOT_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        private const val CHANNEL = "chatgpt-sign-in"
        private const val ID = 4001
        private var ready = CompletableDeferred<Unit>()
        suspend fun start(context: Context) {
            ready = CompletableDeferred()
            context.startForegroundService(Intent(context, SignInService::class.java))
            withTimeout(5000) { ready.await() }
        }
        fun stop(context: Context) {
            val service = Intent(context, SignInService::class.java)
            context.stopService(service)
        }
    }
}
