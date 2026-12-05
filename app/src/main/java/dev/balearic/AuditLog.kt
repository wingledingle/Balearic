package dev.balearic

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every tool call is recorded here (memory ring + file, rotated at 2 MB). */
object AuditLog {
    class Entry(val time: Long, val text: String) {
        val kind: String get() = text.substringBefore(' ')
    }

    private val ring = ArrayDeque<Entry>()

    /** Time of the last tool call by an agent (0 = never this process). */
    @Volatile var lastAgentCallAt = 0L
    private lateinit var file: File
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "audit.log")
    }

    @Synchronized
    fun add(line: String) {
        val now = System.currentTimeMillis()
        val entry = "${fmt.format(Date(now))} $line"
        ring.addLast(Entry(now, line))
        while (ring.size > 500) ring.removeFirst()
        runCatching {
            if (file.length() > 2_000_000) file.renameTo(File(file.parentFile, "audit.log.1"))
            file.appendText(entry + "\n")
        }
    }

    @Synchronized
    fun recent(n: Int = 100): List<String> = ring.toList().takeLast(n).map { "${fmt.format(Date(it.time))} ${it.text}" }

    @Synchronized
    fun entries(): List<Entry> = ring.toList()
}
