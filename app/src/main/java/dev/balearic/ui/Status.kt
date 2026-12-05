package dev.balearic.ui

import dev.balearic.AuditLog
import dev.balearic.Net
import dev.balearic.Settings
import dev.balearic.Tier
import dev.balearic.a11y.AgentAccessibilityService
import dev.balearic.server.HttpServer
import dev.balearic.shell.Shell

/** Snapshot of everything the UI shows; polled every ~1.5 s. */
data class DeviceStatus(
    val serverRunning: Boolean,
    val port: Int,
    val tailscaleIp: String?,
    val lanIp: String?,
    val a11y: Boolean,
    val shizukuRunning: Boolean,
    val shizukuAuthorized: Boolean,
    val shellReady: Boolean,
    val tier: Tier,
    val protectFiles: Boolean,
    val tailscaleOnly: Boolean,
    val autostart: Boolean,
    val lastAgentCallAt: Long,
    val token: String,
) {
    val host: String get() = tailscaleIp ?: lanIp ?: "PHONE_IP"
    val baseUrl: String get() = "http://$host:$port"
    val mcpUrl: String get() = "$baseUrl/mcp"

    val steps: List<SetupStep>
        get() = listOf(
            SetupStep(StepId.SERVER, "Server running", if (serverRunning) "Listening on port $port" else "Agents can't connect until it's on", serverRunning, "Start"),
            SetupStep(StepId.TAILSCALE, "Tailscale connected", tailscaleIp ?: "Open Tailscale and sign in", tailscaleIp != null, "Open"),
            SetupStep(StepId.SHIZUKU, "Shizuku running", if (shizukuRunning) "Developer-level access available" else "Start it via Wireless debugging", shizukuRunning, "Open"),
            SetupStep(StepId.AUTHORIZE, "Balearic authorized in Shizuku", if (shizukuAuthorized) "Installs, logs and tests enabled" else "Needed for installs, logs and tests", shizukuAuthorized, "Authorize", enabled = shizukuRunning),
            SetupStep(StepId.A11Y, "Screen control enabled", if (a11y) "Accessibility service connected" else "Lets agents read the screen and tap", a11y, if (shizukuAuthorized) "Auto-setup" else "Settings"),
        )

    val doneCount: Int get() = steps.count { it.done }
    val ready: Boolean get() = steps.all { it.done }

    companion object {
        fun read(): DeviceStatus {
            Shell.ensureBound()
            val addrs = Net.addresses()
            return DeviceStatus(
                serverRunning = HttpServer.running,
                port = Settings.port,
                tailscaleIp = Net.tailscaleIp(),
                lanIp = addrs.firstOrNull { !it.endsWith("(tailscale)") }?.substringBefore(' '),
                a11y = AgentAccessibilityService.instance != null,
                shizukuRunning = Shell.binderAlive(),
                shizukuAuthorized = Shell.hasPermission(),
                shellReady = Shell.available,
                tier = Settings.tier,
                protectFiles = Settings.protectFiles,
                tailscaleOnly = Settings.tailscaleOnly,
                autostart = Settings.autostart,
                lastAgentCallAt = AuditLog.lastAgentCallAt,
                token = Settings.token,
            )
        }
    }
}

enum class StepId { SERVER, TAILSCALE, SHIZUKU, AUTHORIZE, A11Y }

data class SetupStep(
    val id: StepId,
    val title: String,
    val detail: String,
    val done: Boolean,
    val actionLabel: String,
    val enabled: Boolean = true,
)

fun ago(t: Long): String {
    if (t == 0L) return "never"
    val s = (System.currentTimeMillis() - t) / 1000
    return when {
        s < 10 -> "just now"
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> "${s / 86_400} d ago"
    }
}
