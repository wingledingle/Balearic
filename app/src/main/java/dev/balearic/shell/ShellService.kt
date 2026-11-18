package dev.balearic.shell

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Started by Shizuku in a separate process running as the `shell` user (same
 * privileges as `adb shell`). Never touch app state from here.
 */
class ShellService() : IShellService.Stub() {

    constructor(@Suppress("UNUSED_PARAMETER") context: Context) : this()

    override fun destroy() {
        exitProcess(0)
    }

    override fun exec(
        cmd: String,
        stdin: ParcelFileDescriptor?,
        output: ParcelFileDescriptor,
        mergeStderr: Boolean,
        timeoutMs: Long,
    ): Int {
        val os = ParcelFileDescriptor.AutoCloseOutputStream(output)
        val proc = try {
            ProcessBuilder("sh", "-c", cmd).redirectErrorStream(mergeStderr).start()
        } catch (e: Exception) {
            runCatching { os.write("spawn failed: $e\n".toByteArray()); os.close() }
            return -1
        }
        thread(isDaemon = true) {
            try {
                if (stdin != null) {
                    ParcelFileDescriptor.AutoCloseInputStream(stdin).use { i ->
                        proc.outputStream.use { o -> i.copyTo(o) }
                    }
                } else proc.outputStream.close()
            } catch (_: Exception) {
            }
        }
        if (!mergeStderr) thread(isDaemon = true) {
            runCatching { proc.errorStream.use { it.copyTo(NullOut) } }
        }
        val pump = thread(isDaemon = true) {
            try {
                proc.inputStream.use { it.copyTo(os) }
            } catch (_: Exception) {
            } finally {
                runCatching { os.close() }
            }
        }
        val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            pump.join(2000)
            runCatching { os.close() }
            return -999
        }
        pump.join(10_000)
        return proc.exitValue()
    }

    private object NullOut : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }
}
