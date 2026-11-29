package dev.balearic.tools

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import dev.balearic.App
import dev.balearic.AutoSetup
import dev.balearic.BuildConfig
import dev.balearic.Net
import dev.balearic.Settings
import dev.balearic.Tier
import dev.balearic.a11y.UiTree
import dev.balearic.shell.Shell
import dev.balearic.shell.Shell.q
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File

object ToolDefs {

    private val PKG_RE = Regex("^[A-Za-z0-9_.]+$")
    private fun pkg(a: JSONObject, k: String = "package"): String =
        a.reqStr(k).also { if (!PKG_RE.matches(it)) throw ToolError("invalid package name '$it'") }

    private fun tail(s: String, max: Int) = if (s.length > max) "…[${s.length - max} chars cut]\n" + s.takeLast(max) else s

    /** Resolve a target from element id, text match, or x/y. */
    private fun target(a: JSONObject): Pair<Int, Int> {
        a.optIntOrNull("element")?.let { id ->
            val e = UiTree.element(Device.requireA11y(), id)
                ?: throw ToolError("element $id is not in the latest ui_tree; call ui_tree again")
            return e.cx to e.cy
        }
        a.optString("text").takeIf { it.isNotEmpty() }?.let { t ->
            val hits = UiTree.find(Device.requireA11y(), t)
            val e = hits.firstOrNull { it.node.isClickable } ?: hits.firstOrNull()
                ?: throw ToolError("no element matching '$t'")
            return e.cx to e.cy
        }
        val x = a.optIntOrNull("x"); val y = a.optIntOrNull("y")
        if (x != null && y != null) return x to y
        throw ToolError("provide 'element' (id from ui_tree), 'text', or both 'x' and 'y' (device pixels)")
    }

    private val TARGET = arrayOf(
        int("element", "Element id from the latest ui_tree"),
        str("text", "Alternatively: tap the first element whose text/desc/id contains this"),
        int("x", "Device x pixel (if no element/text)"),
        int("y", "Device y pixel (if no element/text)"),
    )

    private val GLOBAL_KEYS = mapOf(
        "back" to AccessibilityService.GLOBAL_ACTION_BACK,
        "home" to AccessibilityService.GLOBAL_ACTION_HOME,
        "recents" to AccessibilityService.GLOBAL_ACTION_RECENTS,
        "notifications" to AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
        "quick_settings" to AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS,
        "power_dialog" to AccessibilityService.GLOBAL_ACTION_POWER_DIALOG,
        "lock" to AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN,
    )
    private val KEY_ALIASES = mapOf(
        "backspace" to "DEL", "delete" to "FORWARD_DEL", "esc" to "ESCAPE", "return" to "ENTER",
        // shell fallbacks for the global keys when accessibility is off
        "recents" to "APP_SWITCH", "notifications" to "NOTIFICATION", "lock" to "SLEEP", "power_dialog" to "POWER",
    )

    suspend fun wakeIfNeeded() {
        val pm = App.ctx.getSystemService(PowerManager::class.java)
        if (!pm.isInteractive && Shell.available) {
            Shell.run("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
            delay(500)
        }
    }

    fun registerAll() = with(Tools) {

        // ================= OBSERVE =================

        tool("device_info", Tier.OBSERVE, "Device model, Android version, screen size, battery, and which Balearic capabilities are available.") {
            val (w, h) = Device.screenSize()
            val bm = App.ctx.getSystemService(BatteryManager::class.java)
            val pm = App.ctx.getSystemService(PowerManager::class.java)
            ToolResult.text(JSONObject()
                .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
                .put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
                .put("screen_px", "${w}x$h").put("density_dpi", Device.metrics().densityDpi)
                .put("battery_pct", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .put("charging", bm.isCharging).put("screen_on", pm.isInteractive)
                .put("accessibility", Device.a11y != null).put("privileged_shell", Shell.state())
                .put("tier", Settings.tier.name).put("protect_files", Settings.protectFiles)
                .put("sandbox_dir", if (Settings.protectFiles) Guard.SANDBOX else "(unrestricted)").put("addresses", Net.addresses().joinToString())
                .put("balearic_version", BuildConfig.VERSION_NAME).toString(2))
        }

        tool("screenshot", Tier.OBSERVE, "Capture the screen as an image. Use ui_tree first when possible (cheaper); screenshots are for visual checks, games, canvases and WebViews.",
            int("max_width", "Downscale to this width (default 720)"),
            int("quality", "JPEG quality 10-100 (default 60)"),
            bool("grid", "Overlay a labelled 100-device-pixel grid to help pick coordinates")) { a ->
            wakeIfNeeded()
            val s = Device.screenshot(a.optInt("max_width", 720), a.optInt("quality", 60), a.optBoolean("grid", false))
            ToolResult.text(s.note).image(s.b64, s.mime)
        }

        tool("ui_tree", Tier.OBSERVE, "Compact accessibility tree of everything on screen: [id] Class \"text\" #view_id @(centerX,centerY) WxH {flags}. Ids are valid until the next ui_tree/action.",
            bool("all", "Include non-interactive layout nodes and the status/navigation bars (default false)")) { a ->
            wakeIfNeeded()
            ToolResult.text(UiTree.snapshot(Device.requireA11y(), a.optBoolean("all", false)))
        }

        tool("find", Tier.OBSERVE, "Find on-screen elements whose text, description, hint or view id contains the query (case-insensitive).",
            str("query", "Text to search for"), required = listOf("query")) { a ->
            val hits = UiTree.find(Device.requireA11y(), a.reqStr("query"))
            ToolResult.text(if (hits.isEmpty()) "no matches" else hits.joinToString("\n") {
                "[${it.id}] ${it.node.className?.toString()?.substringAfterLast('.')} \"${it.node.text ?: it.node.contentDescription ?: ""}\" @(${it.cx},${it.cy})"
            })
        }

        tool("current_app", Tier.OBSERVE, "Foreground package and activity.") {
            val sb = StringBuilder()
            Device.a11y?.rootInActiveWindow?.packageName?.let { sb.append("active window package: $it\n") }
            if (Shell.available) sb.append(Shell.run("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | head -3").text.trim())
            ToolResult.text(sb.toString().ifBlank { "unknown" })
        }

        tool("wait_for", Tier.OBSERVE, "Wait until text appears on screen (or disappears with gone=true). Returns the UI tree when done.",
            str("text", "Text/description/view-id substring"), int("timeout_ms", "Default 10000"), bool("gone", "Wait for it to disappear instead"),
            required = listOf("text")) { a ->
            val s = Device.requireA11y()
            val t = a.reqStr("text"); val gone = a.optBoolean("gone", false)
            val end = System.currentTimeMillis() + a.optInt("timeout_ms", 10_000)
            while (System.currentTimeMillis() < end) {
                if (UiTree.find(s, t).isNotEmpty() != gone) return@tool ToolResult.text("condition met\n" + UiTree.snapshot(s))
                delay(400)
            }
            ToolResult.error("timed out waiting for '$t' to ${if (gone) "disappear" else "appear"}\n" + UiTree.snapshot(s))
        }

        // ================= INTERACT =================

        tool("tap", Tier.INTERACT, "Tap an element (by ui_tree id or text) or device coordinates. Returns the new UI state.", *TARGET, OBSERVE) { a ->
            wakeIfNeeded()
            val (x, y) = target(a); Device.tap(x, y)
            Device.observe(a, ToolResult.text("tapped ($x,$y)"))
        }

        tool("long_press", Tier.INTERACT, "Long-press an element or coordinates.", *TARGET, int("duration_ms", "Default 800"), OBSERVE) { a ->
            val (x, y) = target(a); Device.tap(x, y, a.optLong("duration_ms", 800))
            Device.observe(a, ToolResult.text("long-pressed ($x,$y)"))
        }

        tool("swipe", Tier.INTERACT, "Swipe/drag between two device-pixel points.",
            int("x1", "start x"), int("y1", "start y"), int("x2", "end x"), int("y2", "end y"), int("duration_ms", "Default 300"), OBSERVE,
            required = listOf("x1", "y1", "x2", "y2")) { a ->
            Device.swipe(a.getInt("x1"), a.getInt("y1"), a.getInt("x2"), a.getInt("y2"), a.optLong("duration_ms", 300))
            Device.observe(a, ToolResult.text("swiped"))
        }

        tool("scroll", Tier.INTERACT, "Scroll the screen or a scrollable element. direction = direction the CONTENT moves into view (down = see more below).",
            str("direction", "up/down/left/right", listOf("up", "down", "left", "right")), int("element", "Optional scrollable element id"), OBSERVE,
            required = listOf("direction")) { a ->
            val (w, h) = Device.screenSize()
            val r = a.optIntOrNull("element")?.let { UiTree.element(Device.requireA11y(), it)?.bounds }
                ?: android.graphics.Rect(0, h / 6, w, h * 5 / 6)
            val cx = r.centerX(); val cy = r.centerY(); val dx = r.width() * 3 / 8; val dy = r.height() * 3 / 8
            when (a.reqStr("direction")) {
                "down" -> Device.swipe(cx, cy + dy, cx, cy - dy, 350)
                "up" -> Device.swipe(cx, cy - dy, cx, cy + dy, 350)
                "right" -> Device.swipe(cx + dx, cy, cx - dx, cy, 350)
                "left" -> Device.swipe(cx - dx, cy, cx + dx, cy, 350)
                else -> throw ToolError("direction must be up/down/left/right")
            }
            Device.observe(a, ToolResult.text("scrolled"))
        }

        tool("type_text", Tier.INTERACT, "Type into a text field (element id, else the focused field). Appends unless clear=true.",
            str("text", "Text to type"), int("element", "Target field id from ui_tree (optional)"),
            bool("clear", "Replace existing content (default false)"), bool("submit", "Press Enter/IME action afterwards"), OBSERVE,
            required = listOf("text")) { a ->
            val text = a.optString("text")
            val s = Device.a11y
            var node: AccessibilityNodeInfo? = null
            a.optIntOrNull("element")?.let { id ->
                node = UiTree.element(Device.requireA11y(), id)?.node ?: throw ToolError("element $id not found; call ui_tree")
                node!!.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                if (!node!!.isFocused) { Device.tap(UiTree.last[id]!!.cx, UiTree.last[id]!!.cy); delay(250) }
            }
            if (node == null) node = s?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            var done = false
            node?.let { n ->
                n.refresh()
                val existing = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
                val value = if (a.optBoolean("clear", false)) text else existing + text
                done = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) })
            }
            if (!done) {
                if (!Shell.available) throw ToolError("no editable field focused; tap a field first")
                if (a.optBoolean("clear", false)) Shell.run("input keyevent KEYCODE_MOVE_END; input keyevent \$(for i in \$(seq 1 200); do printf 'KEYCODE_DEL '; done)")
                Shell.run("input text " + q(text.replace(" ", "%s")))
            }
            if (a.optBoolean("submit", false)) {
                val ok = node?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) == true
                if (!ok && Shell.available) Shell.run("input keyevent KEYCODE_ENTER")
            }
            Device.observe(a, ToolResult.text("typed ${text.length} chars" + if (done) "" else " (via shell input)"))
        }

        tool("key", Tier.INTERACT, "Press a key: back, home, recents, notifications, quick_settings, power_dialog, lock, or any Android keycode name (enter, tab, backspace, volume_up, dpad_down, wakeup, media_play_pause, ...).",
            str("key", "Key name"), OBSERVE, required = listOf("key")) { a ->
            val k = a.reqStr("key").lowercase()
            val g = GLOBAL_KEYS[k]
            val s = Device.a11y
            if (g != null && s != null) s.performGlobalAction(g)
            else {
                val code = "KEYCODE_" + (KEY_ALIASES[k] ?: k.uppercase()).removePrefix("KEYCODE_")
                if (!Regex("^KEYCODE_[A-Z0-9_]+$").matches(code)) throw ToolError("bad key '$k'")
                if (!Shell.available) throw ToolError("key '$k' needs Shizuku (only global keys work via accessibility)")
                Shell.run("input keyevent $code")
            }
            Device.observe(a, ToolResult.text("pressed $k"))
        }

        tool("launch_app", Tier.INTERACT, "Launch an app by package (optionally a specific activity). stop_first=true gives a cold start.",
            str("package", "Package name"), str("activity", "Optional activity class, e.g. .MainActivity"),
            bool("stop_first", "Force-stop before launching"), OBSERVE, required = listOf("package")) { a ->
            val p = pkg(a)
            wakeIfNeeded()
            if (Shell.available) {
                if (a.optBoolean("stop_first", false)) Shell.run("am force-stop $p")
                val act = a.optString("activity")
                val r = if (act.isNotEmpty()) Shell.run("am start -W -n " + q("$p/$act"))
                else Shell.run("monkey -p $p -c android.intent.category.LAUNCHER 1")
                if (r.text.contains("No activities found") || r.text.contains("Error")) throw ToolError("launch failed: ${r.text.trim()}")
            } else {
                val i = App.ctx.packageManager.getLaunchIntentForPackage(p) ?: throw ToolError("$p has no launcher activity (or isn't installed)")
                App.ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            delay(600)
            Device.observe(a, ToolResult.text("launched $p"))
        }

        tool("force_stop", Tier.INTERACT, "Force-stop an app.", str("package", "Package name"), required = listOf("package")) { a ->
            val p = pkg(a); Shell.run("am force-stop $p"); ToolResult.text("stopped $p")
        }

        tool("open_url", Tier.INTERACT, "Open a URL or deep link (http(s)://, myapp://...) with the default handler.",
            str("url", "URL or deep link"), str("package", "Optional: force a specific app to handle it"), OBSERVE,
            required = listOf("url")) { a ->
            val url = a.reqStr("url")
            if (Shell.available) {
                val p = a.optString("package").takeIf { it.isNotEmpty() }?.let { " -p " + q(it) } ?: ""
                Shell.run("am start -W -a android.intent.action.VIEW -d ${q(url)}$p")
            } else App.ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(800)
            Device.observe(a, ToolResult.text("opened $url"))
        }

        tool("rotate", Tier.INTERACT, "Set screen orientation.", str("orientation", "portrait, landscape, reverse_portrait, reverse_landscape, auto",
            listOf("portrait", "landscape", "reverse_portrait", "reverse_landscape", "auto")), OBSERVE, required = listOf("orientation")) { a ->
            val cmd = when (a.reqStr("orientation")) {
                "auto" -> "settings put system accelerometer_rotation 1"
                "portrait" -> "settings put system accelerometer_rotation 0; settings put system user_rotation 0"
                "landscape" -> "settings put system accelerometer_rotation 0; settings put system user_rotation 1"
                "reverse_portrait" -> "settings put system accelerometer_rotation 0; settings put system user_rotation 2"
                "reverse_landscape" -> "settings put system accelerometer_rotation 0; settings put system user_rotation 3"
                else -> throw ToolError("bad orientation")
            }
            Shell.run(cmd); delay(700)
            Device.observe(a, ToolResult.text("rotated"))
        }

        tool("list_packages", Tier.INTERACT, "List installed packages (user-installed by default).",
            str("filter", "Substring filter"), bool("include_system", "Include system packages")) { a ->
            val f = a.optString("filter")
            val list = if (Shell.available) {
                Shell.run("pm list packages " + if (a.optBoolean("include_system")) "" else "-3").text.lines()
                    .map { it.removePrefix("package:").trim() }.filter { it.isNotEmpty() }
            } else App.ctx.packageManager.getInstalledApplications(0).map { it.packageName }
            ToolResult.text(list.filter { f.isEmpty() || it.contains(f, true) }.sorted().joinToString("\n").ifEmpty { "(none)" })
        }

        // ================= INSTALL / DEBUG =================

        tool("install_apk", Tier.INSTALL,
            "Install an APK from a URL or an on-device path. To send an APK you built, DON'T base64 it — upload with: curl -H 'Authorization: Bearer <token>' -T app.apk 'http://<phone>:8765/api/upload?install=1&launch=1' (or `balearic install app.apk`).",
            str("url", "http(s) URL to download the APK from"), str("path", "On-device path to an APK"),
            bool("grant", "Grant all runtime permissions (default true)"), bool("launch", "Launch after install")) { a ->
            val f = when {
                a.optString("url").isNotEmpty() -> Installer.download(a.getString("url"))
                a.optString("path").isNotEmpty() -> File(a.getString("path").also { Guard.checkPath(it) }).let { src ->
                    if (src.canRead()) src else {
                        // Not readable by the app (e.g. /data/local/tmp): let the shell install it in place.
                        val flags = "-r -t -d" + if (a.optBoolean("grant", true)) " -g" else ""
                        val r = Shell.run("pm install $flags ${q(src.path)}", timeoutMs = 240_000)
                        return@tool if (r.text.contains("Success")) ToolResult.text("Installed ${src.path}: ${r.text.trim()}")
                        else ToolResult.error("pm install failed (exit ${r.code}): ${r.text.trim()}")
                    }
                }
                else -> throw ToolError("give 'url' or 'path'")
            }
            val msg = Installer.install(f, a.optBoolean("grant", true))
            val res = ToolResult.text(msg)
            if (a.optBoolean("launch")) Installer.packageOf(f)?.let { call("launch_app", JSONObject().put("package", it), "install_apk") }?.let { res.content.put(it.content.get(0)) }
            res
        }

        tool("uninstall", Tier.INSTALL, "Uninstall an app.", str("package", "Package name"), required = listOf("package")) { a ->
            val p = pkg(a); Guard.checkPackage(p)
            ToolResult.text(Shell.run("pm uninstall $p").text.trim())
        }

        tool("clear_data", Tier.INSTALL, "Wipe an app's data (fresh-install state).", str("package", "Package name"), required = listOf("package")) { a ->
            val p = pkg(a); Guard.checkPackage(p)
            ToolResult.text(Shell.run("pm clear $p").text.trim())
        }

        tool("grant_permission", Tier.INSTALL, "Grant or revoke a runtime permission.",
            str("package", "Package"), str("permission", "e.g. android.permission.CAMERA"), bool("revoke", "Revoke instead"),
            required = listOf("package", "permission")) { a ->
            val r = Shell.run("pm ${if (a.optBoolean("revoke")) "revoke" else "grant"} ${pkg(a)} ${q(a.reqStr("permission"))}")
            if (r.ok) ToolResult.text("ok") else ToolResult.error(r.text)
        }

        tool("logcat", Tier.INSTALL, "Read recent logcat. With package, shows only that app's process (falls back to grep if not running). Use clear=true before a test to get a clean slate.",
            str("package", "Filter to this app's process"), int("lines", "Max lines (default 300)"),
            str("level", "Min level V/D/I/W/E/F (default V)", listOf("V", "D", "I", "W", "E", "F")),
            str("grep", "Extended-regex filter (case-insensitive)"), bool("clear", "Clear the log buffer and return")) { a ->
            if (a.optBoolean("clear")) { Shell.run("logcat -c"); return@tool ToolResult.text("log cleared") }
            val n = a.optInt("lines", 300).coerceIn(1, 5000)
            val lvl = a.optString("level", "V").ifEmpty { "V" }.take(1).uppercase()
            if (lvl !in setOf("V", "D", "I", "W", "E", "F")) throw ToolError("level must be one of V D I W E F")
            var cmd = "logcat -d -v threadtime"
            var note = ""
            val p = a.optString("package")
            if (p.isNotEmpty()) {
                if (!PKG_RE.matches(p)) throw ToolError("invalid package")
                val pid = Shell.run("pidof $p").text.trim().split(" ").firstOrNull()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                if (pid != null) cmd += " --pid=$pid" else note = "($p not running; showing lines that mention it)\n"
                cmd += " '*:$lvl'" + if (pid == null) " | grep -F ${q(p)}" else ""
            } else cmd += " '*:$lvl'"
            a.optString("grep").takeIf { it.isNotEmpty() }?.let { cmd += " | grep -i -E ${q(it)}" }
            cmd += " | tail -n $n"
            ToolResult.text(note + Shell.run(cmd, timeoutMs = 20_000).text.ifBlank { "(no matching log lines)" })
        }

        tool("get_crashes", Tier.INSTALL, "Recent Java/native crashes and ANRs with stack traces, optionally for one package.",
            str("package", "Only crashes of this package"), int("max_chars", "Default 12000")) { a ->
            val p = a.optString("package")
            val crash = Shell.run("logcat -d -b crash -v threadtime -t 3000", timeoutMs = 20_000).text
            val blocks = crash.split(Regex("(?=^.*(FATAL EXCEPTION|\\*\\*\\* \\*\\*\\* \\*\\*\\*))", RegexOption.MULTILINE))
                .filter { (it.contains("FATAL EXCEPTION") || it.contains("*** *** ***")) && (p.isEmpty() || it.contains(p)) }
            val anr = Shell.run("logcat -d -b main,system -v threadtime -t 8000 | grep -A 12 'ANR in' | tail -n 80", timeoutMs = 20_000).text
                .let { if (p.isEmpty() || it.contains(p)) it else "" }
            val out = buildString {
                append(if (blocks.isEmpty()) "No crashes in crash buffer${if (p.isNotEmpty()) " for $p" else ""}.\n" else "== CRASHES (${blocks.size}) ==\n" + blocks.takeLast(5).joinToString("\n"))
                if (anr.isNotBlank()) append("\n== ANRs ==\n").append(anr)
            }
            ToolResult.text(tail(out, a.optInt("max_chars", 12_000)))
        }

        tool("perf", Tier.INSTALL, "Memory, frame-rendering (jank) and CPU snapshot for an app.",
            str("package", "Package"), bool("reset_frames", "Reset gfxinfo counters after reading"), required = listOf("package")) { a ->
            val p = pkg(a)
            val r = Shell.run("echo '== meminfo'; dumpsys meminfo $p | head -40; echo '== gfxinfo'; dumpsys gfxinfo $p ${if (a.optBoolean("reset_frames")) "reset" else ""} | head -30; echo '== top'; top -b -n 1 -m 12", timeoutMs = 30_000)
            ToolResult.text(r.text)
        }

        tool("run_instrumentation", Tier.INSTALL, "Run instrumented tests (Espresso/Compose/JUnit) with `am instrument -w`.",
            str("runner", "e.g. com.example.test/androidx.test.runner.AndroidJUnitRunner"),
            str("test_class", "Optional class or class#method"), str("extra_args", "Extra args, e.g. \"-e size small -e debug true\" (each word is quoted)"),
            int("timeout_s", "Default 900"), bool("raw", "Raw -r output"), required = listOf("runner")) { a ->
            val runner = a.reqStr("runner")
            var cmd = "am instrument -w" + if (a.optBoolean("raw")) " -r" else ""
            a.optString("test_class").takeIf { it.isNotEmpty() }?.let { cmd += " -e class ${q(it)}" }
            // Quote each word so this INSTALL-tier tool can't be used to run arbitrary shell.
            a.optString("extra_args").trim().takeIf { it.isNotEmpty() }?.let { cmd += " " + it.split(Regex("\\s+")).joinToString(" ") { w -> q(w) } }
            cmd += " ${q(runner)}"
            val r = Shell.run(cmd, timeoutMs = a.optLong("timeout_s", 900) * 1000)
            val t = tail(r.text, 30_000)
            if (r.timedOut) ToolResult.error("TIMED OUT\n$t")
            else if (t.contains("FAILURES!!!") || t.contains("INSTRUMENTATION_FAILED") || t.contains("Process crashed")) ToolResult.error(t)
            else ToolResult.text(t)
        }

        tool("run_monkey", Tier.INSTALL, "Random-input stress test on one app; reports crashes/ANRs.",
            str("package", "Package"), int("events", "Default 500"), int("seed", "Random seed for reproducibility"),
            int("throttle_ms", "Delay between events (default 50)"), required = listOf("package")) { a ->
            val p = pkg(a); Guard.checkPackage(p)
            val seed = a.optIntOrNull("seed") ?: (1..99999).random()
            val r = Shell.run("monkey -p $p -s $seed --throttle ${a.optInt("throttle_ms", 50)} --pct-syskeys 0 -v ${a.optInt("events", 500)}", timeoutMs = 900_000)
            val crashed = r.text.contains("// CRASH") || r.text.contains("// NOT RESPONDING")
            ToolResult.text("seed=$seed ${if (crashed) "CRASH/ANR DETECTED" else "no crash"}\n" + tail(r.text, 8000)).also { it.isError = crashed }
        }

        tool("animations", Tier.INSTALL, "Disable (recommended for testing) or enable system animations.", bool("enabled", "true to restore animations"),
            required = listOf("enabled")) { a ->
            val v = if (a.optBoolean("enabled")) "1" else "0"
            Shell.run("settings put global window_animation_scale $v; settings put global transition_animation_scale $v; settings put global animator_duration_scale $v")
            ToolResult.text("animations ${if (v == "1") "on" else "off"}")
        }

        tool("read_file", Tier.INSTALL, "Read a text file on the device (e.g. app files under /data/data via run-as, /sdcard). For binaries use GET /api/files?path=.",
            str("path", "Absolute path"), str("run_as", "Read as this debuggable app (for /data/data/<pkg>/...)"), int("max_bytes", "Default 100000"),
            required = listOf("path")) { a ->
            val path = a.reqStr("path"); val max = a.optInt("max_bytes", 100_000)
            Guard.checkPath(path, a.optString("run_as").ifEmpty { null })
            val ra = a.optString("run_as").takeIf { it.isNotEmpty() }?.let { if (!PKG_RE.matches(it)) throw ToolError("bad run_as"); "run-as $it " } ?: ""
            val r = Shell.run("${ra}head -c $max ${q(path)}", maxBytes = max + 1024)
            if (r.ok) ToolResult.text(r.text) else ToolResult.error(r.text)
        }

        // ================= FULL =================

        tool("shell", Tier.FULL, "Run a shell command with adb-shell privileges (am, pm, dumpsys, settings, cmd, input, run-as, ...). Output is stdout+stderr.",
            str("command", "sh -c command line"), int("timeout_s", "Default 60"), required = listOf("command")) { a ->
            Guard.checkShell()
            val r = Shell.run(a.reqStr("command"), timeoutMs = a.optLong("timeout_s", 60) * 1000, maxBytes = 1 shl 20)
            val t = tail(r.text, 60_000) + "\n[exit ${if (r.timedOut) "TIMEOUT" else r.code}]"
            if (r.ok) ToolResult.text(t) else ToolResult.error(t)
        }

        tool("setup", Tier.FULL, "Re-run Balearic's device auto-setup (grants itself permissions, enables its accessibility service, keeps the screen on while charging, battery whitelist).") {
            ToolResult.text(AutoSetup.run())
        }
    }
}
