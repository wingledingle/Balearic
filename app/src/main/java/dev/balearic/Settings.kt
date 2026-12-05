package dev.balearic

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

/** Permission tiers: each tool declares the minimum tier it needs. */
enum class Tier(val level: Int, val title: String, val description: String) {
    OBSERVE(1, "Observe", "See the screen and read the UI. Can't touch anything."),
    INTERACT(2, "Interact", "Also tap, type, scroll and open apps."),
    INSTALL(3, "Install & debug", "Also install apps, read logs and crashes, run tests."),
    FULL(4, "Full", "Also run any shell command. Off while Protect my files is on.");
}

object Settings {
    private lateinit var p: SharedPreferences

    fun init(ctx: Context) {
        p = ctx.getSharedPreferences("balearic", Context.MODE_PRIVATE)
        if (p.getString("token", null).isNullOrEmpty()) regenerateToken()
    }

    var port: Int
        get() = p.getInt("port", 8765)
        set(v) = p.edit().putInt("port", v).apply()

    val token: String get() = p.getString("token", "")!!

    fun regenerateToken(): String {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val t = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString("token", t).apply()
        return t
    }

    var tier: Tier
        get() = Tier.entries.firstOrNull { it.name == p.getString("tier", null) } ?: Tier.FULL
        set(v) = p.edit().putString("tier", v.name).apply()

    /** Only accept connections from Tailscale (100.64.0.0/10, fd7a:115c:a1e0::/48) and localhost. */
    var tailscaleOnly: Boolean
        get() = p.getBoolean("tailscale_only", true)
        set(v) = p.edit().putBoolean("tailscale_only", v).apply()

    /** False after the kill switch; nothing restarts the server until the human taps Start. */
    var enabled: Boolean
        get() = p.getBoolean("enabled", true)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    /** Sandbox file access and protect the owner's apps (see tools/Guard.kt). On by default. */
    var protectFiles: Boolean
        get() = p.getBoolean("protect_files", true)
        set(v) = p.edit().putBoolean("protect_files", v).apply()

    /** Packages an agent installed through Balearic: safe to uninstall/clear. */
    val agentPackages: Set<String> get() = p.getStringSet("agent_packages", emptySet())!!

    fun addAgentPackage(pkg: String) {
        p.edit().putStringSet("agent_packages", agentPackages + pkg).apply()
    }

    /** First-run warning accepted. */
    var onboarded: Boolean
        get() = p.getBoolean("onboarded", false)
        set(v) = p.edit().putBoolean("onboarded", v).apply()

    /** Shizuku has worked on this phone before (so re-enabling wireless debugging at boot is wanted). */
    var shizukuSeen: Boolean
        get() = p.getBoolean("shizuku_seen", false)
        set(v) = p.edit().putBoolean("shizuku_seen", v).apply()

    var autostart: Boolean
        get() = p.getBoolean("autostart", true)
        set(v) = p.edit().putBoolean("autostart", v).apply()
}
