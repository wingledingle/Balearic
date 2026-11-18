package dev.balearic

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every tool call is recorded here (memory ring + file, rotated at 2 MB). */
object AuditLog {
    private val ring = ArrayDeque<String>()
    private lateinit var file: File
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "audit.log")
    }

    @Synchronized
    fun add(line: String) {
        val entry = "${fmt.format(Date())} $line"
        ring.addLast(entry)
        while (ring.size > 500) ring.removeFirst()
        runCatching {
            if (file.length() > 2_000_000) file.renameTo(File(file.parentFile, "audit.log.1"))
            file.appendText(entry + "\n")
        }
    }

    @Synchronized
    fun recent(n: Int = 100): List<String> = ring.toList().takeLast(n)
}
