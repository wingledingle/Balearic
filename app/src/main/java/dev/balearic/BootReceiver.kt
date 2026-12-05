package dev.balearic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.balearic.a11y.AgentAccessibilityService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!Settings.onboarded || !Settings.autostart || !Settings.enabled) return
        if (BalearicService.hasSecureSettings(ctx)) {
            AgentAccessibilityService.enableViaSecureSettings(ctx)
            // Re-enable wireless debugging so Shizuku's "start on boot" can bring the shell back.
            runCatching { android.provider.Settings.Global.putInt(ctx.contentResolver, "adb_wifi_enabled", 1) }
        }
        runCatching { BalearicService.start(ctx) }.onFailure { AuditLog.add("boot start failed: $it") }
    }
}
