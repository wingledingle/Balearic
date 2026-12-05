package dev.balearic.tools

import android.content.pm.ApplicationInfo
import dev.balearic.App
import dev.balearic.Settings
import java.io.File

/**
 * "Protect my files": keeps agents away from the owner's personal data.
 * - File access only inside /sdcard/Balearic, /data/local/tmp, Balearic's own cache,
 *   or a debuggable app's private dir via run-as.
 * - Destructive app actions (uninstall, clear data, monkey) only on apps an agent
 *   installed or debug builds.
 * - The raw shell tool is disabled (a shell can't be safely sandboxed).
 * UI-level access (opening the Gallery and tapping Delete) can't be blocked this way.
 */
object Guard {
    const val SANDBOX = "/sdcard/Balearic"

    private fun roots() = listOf(
        "$SANDBOX/", "/storage/emulated/0/Balearic/", "/data/local/tmp/",
        Installer.uploadsDir().absolutePath + "/",
    )

    /** Pure check, unit-tested. */
    fun isPathAllowed(path: String, runAs: String?, roots: List<String>): Boolean {
        if (!path.startsWith("/") || path.split('/').any { it == ".." }) return false
        val p = File(path).normalize().path
        if (runAs != null && (p.startsWith("/data/data/$runAs/") || p.startsWith("/data/user/0/$runAs/"))) return true
        return roots.any { p.startsWith(it) || "$p/" == it }
    }

    fun checkPath(path: String, runAs: String? = null) {
        if (!Settings.protectFiles) return
        val p = File(path).normalize().path
        if (!isPathAllowed(path, runAs, roots())) throw ToolError(
            "Protect my files is on: agents may only use files under $SANDBOX, /data/local/tmp, " +
                "or a debug app's own data (read_file with run_as). '$p' is outside that. " +
                "If you truly need it, ask the human to turn protection off in the Balearic app."
        )
    }

    fun checkPackage(pkg: String) {
        if (!Settings.protectFiles || pkg in Settings.agentPackages) return
        val ai = runCatching { App.ctx.packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return
        if (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) return
        throw ToolError(
            "Protect my files is on: $pkg is not a debug build and wasn't installed by an agent, " +
                "so uninstall / clear_data / run_monkey are blocked for it (it may be one of the owner's apps)."
        )
    }

    fun checkShell() {
        if (Settings.protectFiles) throw ToolError(
            "The raw shell is disabled while Protect my files is on. Use the specific tools (logcat, install_apk, perf, ...) instead."
        )
    }
}
