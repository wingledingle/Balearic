package dev.balearic.tools

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import dev.balearic.App
import dev.balearic.AuditLog
import dev.balearic.shell.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Installer {
    fun uploadsDir(): File = File(App.ctx.cacheDir, "uploads").apply { mkdirs() }

    /** Keep the cache from filling the phone: drop uploads older than 1h, keep the newest 3. */
    fun pruneUploads() {
        val files = uploadsDir().listFiles()?.sortedByDescending { it.lastModified() } ?: return
        val cutoff = System.currentTimeMillis() - 3_600_000
        files.drop(3).forEach { it.delete() }
        files.take(3).filter { it.lastModified() < cutoff }.forEach { it.delete() }
    }

    fun packageOf(apk: File): String? =
        App.ctx.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName

    suspend fun download(url: String): File = withContext(Dispatchers.IO) {
        pruneUploads()
        val f = File(uploadsDir(), "dl-${System.currentTimeMillis()}.apk")
        var u = URL(url)
        repeat(6) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 60_000
            }
            when (c.responseCode) {
                in 300..399 -> { u = URL(u, c.getHeaderField("Location")); c.disconnect() }
                in 200..299 -> { c.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } }; return@withContext f }
                else -> throw ToolError("download failed: HTTP ${c.responseCode}")
            }
        }
        throw ToolError("too many redirects")
    }

    /** Installs silently through the privileged shell, else falls back to the system installer dialog. */
    suspend fun install(apk: File, grant: Boolean = true): String {
        if (Shell.awaitReady(2000)) {
            val flags = "-r -t -d" + if (grant) " -g" else ""
            val r = Shell.run("pm install $flags -S ${apk.length()}", stdin = apk, timeoutMs = 240_000)
            if (!r.text.contains("Success")) throw ToolError("pm install failed (exit ${r.code}): ${r.text.trim()}")
            packageOf(apk)?.let { dev.balearic.Settings.addAgentPackage(it) }
            return "Installed ${packageOf(apk) ?: apk.name}: ${r.text.trim()}"
        }
        return sessionInstall(apk)
    }

    private suspend fun sessionInstall(apk: File): String = withContext(Dispatchers.IO) {
        val ctx = App.ctx
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            throw ToolError("Shizuku unavailable and Balearic is not allowed to install apps. Opened the 'Install unknown apps' screen: toggle it on (ui_tree + tap) and retry.")
        }
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val intent = Intent(ctx, InstallResultReceiver::class.java)
            val p = PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(p.intentSender)
        }
        "Shizuku unavailable, so the system install dialog was opened. Call ui_tree and tap 'Install' (or 'Update'), then verify with list_packages."
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
            }
            else -> AuditLog.add("install session status=$status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
