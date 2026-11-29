package dev.balearic

import dev.balearic.a11y.AgentAccessibilityService
import dev.balearic.shell.Shell

/** One-shot device configuration through the privileged shell. Idempotent. */
object AutoSetup {
    suspend fun run(): String {
        if (!Shell.awaitReady(5000)) return "Shizuku not ready (${Shell.state()}). Start Shizuku and authorize Balearic first."
        val pkg = App.ctx.packageName
        val a11y = AgentAccessibilityService.component(App.ctx).flattenToString()
        val steps = listOf(
            "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
            "pm grant $pkg android.permission.POST_NOTIFICATIONS",
            "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow",
            "appops set $pkg REQUEST_INSTALL_PACKAGES allow",
            "appops set $pkg RUN_ANY_IN_BACKGROUND allow",
            "dumpsys deviceidle whitelist +$pkg",
            "settings put global stay_on_while_plugged_in 7",
            "mkdir -p /sdcard/Balearic",
            "settings put system screen_off_timeout 1800000",
            // Enable our accessibility service without touching others already enabled.
            "cur=\$(settings get secure enabled_accessibility_services); case \"\$cur\" in *$a11y*) ;; null|'') settings put secure enabled_accessibility_services $a11y ;; *) settings put secure enabled_accessibility_services \"\$cur:$a11y\" ;; esac; settings put secure accessibility_enabled 1",
        )
        val sb = StringBuilder()
        for (cmd in steps) {
            val r = runCatching { Shell.run(cmd, timeoutMs = 15_000) }
            val status = r.fold({ if (it.ok) "ok" else "exit ${it.code}: ${it.text.trim().take(120)}" }, { "failed: ${it.message}" })
            sb.append(if (status == "ok") "✓ " else "✗ ").append(cmd.take(70)).append(if (status == "ok") "" else " → $status").append('\n')
        }
        sb.append("\nIf the device has a PIN/pattern, remove it (Settings > Security) so agents can work while you're away.")
        AuditLog.add("auto-setup run")
        return sb.toString()
    }
}
