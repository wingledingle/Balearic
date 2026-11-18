package dev.balearic.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import dev.balearic.App
import dev.balearic.a11y.AgentAccessibilityService
import dev.balearic.a11y.UiTree
import dev.balearic.shell.Shell
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Low-level device access with accessibility-first, shell-fallback strategy. */
object Device {
    val a11y: AgentAccessibilityService? get() = AgentAccessibilityService.instance

    fun requireA11y(): AgentAccessibilityService = a11y ?: throw ToolError(
        "Balearic accessibility service is off. Enable it in Settings > Accessibility (or run the 'setup' tool)."
    )

    fun screenSize(): Pair<Int, Int> {
        val wm = App.ctx.getSystemService(WindowManager::class.java)
        val b = wm.maximumWindowMetrics.bounds
        return b.width() to b.height()
    }

    // ---------- input ----------

    suspend fun tap(x: Int, y: Int, durationMs: Long = 60) {
        val s = a11y
        if (s != null) {
            if (s.gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, durationMs)) return
        }
        if (Shell.available) {
            if (durationMs > 300) Shell.run("input swipe $x $y $x $y $durationMs") else Shell.run("input tap $x $y")
            return
        }
        throw ToolError("no input method: enable the accessibility service or Shizuku")
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 300) {
        val s = a11y
        if (s != null) {
            val p = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
            if (s.gesture(p, durationMs)) return
        }
        if (Shell.available) { Shell.run("input swipe $x1 $y1 $x2 $y2 $durationMs"); return }
        throw ToolError("no input method: enable the accessibility service or Shizuku")
    }

    /** Wait until the UI stops emitting accessibility events (or maxMs). */
    suspend fun waitIdle(quietMs: Long = 400, maxMs: Long = 3000) {
        delay(120)
        val end = SystemClock.uptimeMillis() + maxMs
        while (SystemClock.uptimeMillis() < end) {
            if (SystemClock.uptimeMillis() - AgentAccessibilityService.lastEventAt >= quietMs) return
            delay(80)
        }
    }

    // ---------- screen ----------

    suspend fun captureBitmap(): Bitmap? {
        a11y?.let { s ->
            repeat(3) {
                s.screenshot()?.let { return it }
                delay(350) // takeScreenshot is rate limited (~3/s)
            }
        }
        if (Shell.available) {
            val r = Shell.run("screencap -p", mergeStderr = false, maxBytes = 48 shl 20)
            if (r.ok && r.bytes.isNotEmpty()) BitmapFactory.decodeByteArray(r.bytes, 0, r.bytes.size)?.let { return it }
        }
        return null
    }

    class Shot(val b64: String, val mime: String, val note: String, val jpeg: ByteArray)

    suspend fun screenshot(maxWidth: Int = 720, quality: Int = 60, grid: Boolean = false, png: Boolean = false): Shot {
        val src = captureBitmap() ?: throw ToolError(
            "screenshot failed (secure/DRM window, or neither accessibility nor Shizuku available)"
        )
        val scale = if (src.width > maxWidth) maxWidth.toFloat() / src.width else 1f
        var bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        if (grid) bmp = drawGrid(bmp, scale)
        val out = ByteArrayOutputStream()
        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), out)
        val bytes = out.toByteArray()
        val note = "screenshot ${bmp.width}x${bmp.height} of device ${src.width}x${src.height}" +
            (if (scale < 1f) " (scale %.3f; multiply image coords by %.3f to get device coords)".format(scale, 1 / scale) else "") +
            ". tap/swipe take DEVICE pixels."
        return Shot(Base64.encodeToString(bytes, Base64.NO_WRAP), if (png) "image/png" else "image/jpeg", note, bytes)
    }

    private fun drawGrid(src: Bitmap, scale: Float): Bitmap {
        val b = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(b)
        val line = Paint().apply { color = Color.argb(110, 255, 0, 80); strokeWidth = 1f }
        val text = Paint().apply { color = Color.WHITE; textSize = 16f; isAntiAlias = true; setShadowLayer(2f, 0f, 0f, Color.BLACK) }
        val step = 100 // device px
        var d = step
        while (d * scale < b.width) { val x = d * scale; c.drawLine(x, 0f, x, b.height.toFloat(), line); c.drawText("$d", x + 2, 16f, text); d += step }
        d = step
        while (d * scale < b.height) { val y = d * scale; c.drawLine(0f, y, b.width.toFloat(), y, line); c.drawText("$d", 2f, y - 2, text); d += step }
        return b
    }

    // ---------- observation helper used by every action tool ----------

    suspend fun observe(args: JSONObject, r: ToolResult): ToolResult {
        val mode = args.optString("observe", "tree")
        if (mode == "none") return r
        waitIdle()
        if (mode == "tree" || mode == "both") {
            val s = a11y
            r.text(if (s != null) UiTree.snapshot(s) else "(accessibility off: no UI tree)")
        }
        if (mode == "screenshot" || mode == "both") {
            val shot = screenshot()
            r.text(shot.note).image(shot.b64, shot.mime)
        }
        return r
    }

    fun metrics(): DisplayMetrics = App.ctx.resources.displayMetrics
}

val OBSERVE = str("observe", "What to return after the action: tree (default), screenshot, both, none", listOf("tree", "screenshot", "both", "none"))
