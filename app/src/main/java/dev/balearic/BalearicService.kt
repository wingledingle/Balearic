package dev.balearic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import dev.balearic.a11y.AgentAccessibilityService
import dev.balearic.server.HttpServer
import dev.balearic.shell.Shell
import dev.balearic.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the server alive, holds wake/wifi locks, and runs a self-healing watchdog. */
class BalearicService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AuditLog.add("kill switch: stopped from notification")
            Settings.enabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notification())
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "balearic:server").apply { acquire() }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "balearic:wifi").apply { acquire() }
        }
        // Off the main thread: binding sockets there can trip StrictMode's network check.
        scope.launch(Dispatchers.IO) { runCatching { HttpServer.start() }.onFailure { AuditLog.add("server start failed: $it") } }
        if (scope.coroutineContext[kotlinx.coroutines.Job]?.children?.none() != false) scope.launch { watchdog() }
        running = true
        return START_STICKY
    }

    private suspend fun watchdog() {
        while (scope.isActive) {
            Shell.ensureBound()
            // Self-heal: Android may disable the a11y service after crashes/updates.
            if (AgentAccessibilityService.instance == null && hasSecureSettings(this)) {
                AgentAccessibilityService.enableViaSecureSettings(this)
            }
            // Shizuku died (reboot / Wi-Fi change): turn wireless debugging back on so it can restart.
            if (!Shell.binderAlive() && hasSecureSettings(this)) {
                runCatching { android.provider.Settings.Global.putInt(contentResolver, "adb_wifi_enabled", 1) }
            }
            if (!HttpServer.running) runCatching { HttpServer.start() }
            // Keep the notification's address/tier current.
            runCatching { getSystemService(android.app.NotificationManager::class.java).notify(1, notification()) }
            delay(30_000)
        }
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Balearic server", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, BalearicService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val addr = Net.tailscaleIp() ?: Net.addresses().firstOrNull()?.substringBefore(' ') ?: "?"
        return Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat_balearic)
            .setContentTitle(
                if (System.currentTimeMillis() - AuditLog.lastAgentCallAt < 60_000) "An agent is using this phone"
                else "Balearic is ready for agents"
            )
            .setContentText("$addr:${Settings.port} · ${Settings.tier.title}${if (Settings.protectFiles) " · files protected" else ""}")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "STOP (kill switch)", stop).build())
            .build()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        Thread { HttpServer.stop() }.start()
        runCatching { wake?.release() }
        runCatching { wifi?.release() }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "dev.balearic.STOP"
        private const val CH = "server"
        @Volatile var running = false

        fun start(ctx: Context) {
            Settings.enabled = true
            ctx.startForegroundService(Intent(ctx, BalearicService::class.java))
        }

        fun stop(ctx: Context) {
            Settings.enabled = false
            ctx.stopService(Intent(ctx, BalearicService::class.java))
        }

        fun hasSecureSettings(ctx: Context) =
            ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    }
}
