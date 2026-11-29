package dev.balearic

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.balearic.a11y.AgentAccessibilityService
import dev.balearic.server.HttpServer
import dev.balearic.shell.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Plain-View setup screen: status, one-tap setup, connection snippets, kill switch. */
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var log: TextView
    private lateinit var report: TextView
    private lateinit var next: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { onClick() } }.also { col.addView(it) }
        fun header(t: String) = TextView(this).apply { text = t; textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, pad, 0, pad / 3) }.also { col.addView(it) }

        TextView(this).apply { text = "Balearic"; textSize = 26f; setTypeface(null, Typeface.BOLD) }.also { col.addView(it) }
        TextView(this).apply { text = "Lets AI agents (Claude, GPT, any MCP client) drive this phone. Use a dedicated device." }.also { col.addView(it) }

        status = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 13f; setPadding(0, pad, 0, 0) }
        col.addView(status)
        next = TextView(this).apply { textSize = 15f; setTypeface(null, Typeface.BOLD); setPadding(0, pad / 2, 0, 0) }
        col.addView(next)

        header("Setup")
        button("1. Start server") { if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1); BalearicService.start(this); refreshSoon() }
        button("2. Authorize in Shizuku") {
            if (!Shell.binderAlive()) {
                toast("Shizuku isn't running. Open Shizuku and start it via Wireless debugging.")
                packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { startActivity(it) }
                    ?: startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            } else if (Shell.hasPermission()) toast("Already authorized") else Shell.requestPermission()
        }
        button("3. Auto-setup (needs Shizuku)") {
            scope.launch {
                report.text = "Running…"
                report.text = withContext(Dispatchers.Default) { AutoSetup.run() }
                refreshSoon()
            }
        }
        report = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 11f }
        col.addView(report)
        button("Manual: open Accessibility settings") { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("Manual: ignore battery optimization") {
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName))
                startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            else toast("Already exempt")
        }

        header("Connect an agent")
        button("Copy Claude Code command") { copy(claudeCmd()) }
        button("Copy MCP JSON config") { copy(mcpJson()) }
        button("Copy env vars for balearic CLI") { copy("export BALEARIC_URL=${baseUrl()}\nexport BALEARIC_TOKEN=${Settings.token}") }
        button("Copy token") { copy(Settings.token) }

        header("Permissions for agents")
        val group = RadioGroup(this)
        Tier.entries.forEach { t ->
            group.addView(RadioButton(this).apply { id = View.generateViewId(); text = t.label; tag = t; isChecked = Settings.tier == t })
        }
        group.setOnCheckedChangeListener { g, id -> Settings.tier = g.findViewById<View>(id).tag as Tier; AuditLog.add("tier -> ${Settings.tier}"); refreshSoon() }
        col.addView(group)
        col.addView(CheckBox(this).apply {
            text = "Only accept Tailscale connections (recommended)"; isChecked = Settings.tailscaleOnly
            setOnCheckedChangeListener { _, c -> Settings.tailscaleOnly = c }
        })
        col.addView(CheckBox(this).apply {
            text = "Protect my files (agents only use /sdcard/Balearic; can't uninstall or wipe your apps; no raw shell)"
            isChecked = Settings.protectFiles
            setOnCheckedChangeListener { _, c -> Settings.protectFiles = c; AuditLog.add("protect files -> $c") }
        })
        col.addView(CheckBox(this).apply {
            text = "Start automatically on boot"; isChecked = Settings.autostart
            setOnCheckedChangeListener { _, c -> Settings.autostart = c }
        })
        button("Regenerate token (disconnects agents)") { Settings.regenerateToken(); refreshSoon(); toast("New token generated") }
        button("STOP server (kill switch)") { BalearicService.stop(this); toast("Stopped. Agents are cut off until you tap Start."); refreshSoon() }

        header("Recent agent activity")
        log = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 11f }
        col.addView(log)

        setContentView(ScrollView(this).apply { addView(col) })
        // Respect the kill switch: only auto-start if the human didn't stop it.
        if (Settings.autostart && Settings.enabled && !BalearicService.running) BalearicService.start(this)
    }

    private fun baseUrl() = "http://${Net.tailscaleIp() ?: Net.addresses().firstOrNull()?.substringBefore(' ') ?: "PHONE_IP"}:${Settings.port}"
    private fun claudeCmd() = "claude mcp add --transport http balearic ${baseUrl()}/mcp --header \"Authorization: Bearer ${Settings.token}\""
    private fun mcpJson() = """{
  "mcpServers": {
    "balearic": {
      "type": "http",
      "url": "${baseUrl()}/mcp",
      "headers": { "Authorization": "Bearer ${Settings.token}" }
    }
  }
}"""

    private fun copy(s: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("balearic", s))
        toast("Copied")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 2000) }
    }

    private fun refreshSoon() = ui.postDelayed({ refresh() }, 600)

    private fun refresh() {
        Shell.ensureBound()
        val ok = "✓"; val no = "✗"
        val a11y = AgentAccessibilityService.instance != null
        val sh = Shell.state()
        val ts = Net.tailscaleIp()
        status.text = buildString {
            append("${if (HttpServer.running) ok else no} Server   ${if (HttpServer.running) "listening on :${HttpServer.runningPort}" else "stopped"}\n")
            append("${if (ts != null) ok else no} Tailscale ${ts ?: "not connected — open Tailscale app"}\n")
            append("${if (a11y) ok else no} Accessibility ${if (a11y) "on" else "off — run Auto-setup or enable manually"}\n")
            append("${if (sh == "ready") ok else no} Shizuku  $sh\n")
            append("  Tier     ${Settings.tier.name}${if (Settings.protectFiles) " · files protected" else " · FILES UNPROTECTED"}\n")
            append("  URL      ${baseUrl()}/mcp\n")
            append("  Token    ${Settings.token.take(6)}…  (copy below)\n")
        }
        next.text = when {
            !HttpServer.running -> "Next: tap “Start server”."
            ts == null -> "Next: open the Tailscale app and connect."
            sh == "Shizuku not running" -> "Next: start Shizuku (Wireless debugging), then come back."
            sh == "Shizuku permission not granted" -> "Next: tap “Authorize in Shizuku”."
            !a11y -> "Next: tap “Auto-setup”."
            else -> "Ready. Copy a connect snippet below into your agent."
        }
        log.text = AuditLog.recent(25).reversed().joinToString("\n").ifEmpty { "(no agent activity yet)" }
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); super.onPause() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
