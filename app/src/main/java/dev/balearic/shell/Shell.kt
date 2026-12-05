package dev.balearic.shell

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import dev.balearic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

class ExecResult(val code: Int, val bytes: ByteArray, val truncated: Boolean) {
    val text: String get() = String(bytes, Charsets.UTF_8) + if (truncated) "\n…[output truncated]" else ""
    val ok: Boolean get() = code == 0
    val timedOut: Boolean get() = code == -999
}

class ShellUnavailable(msg: String) : Exception(msg)

/** Client for the privileged shell process started through Shizuku. */
object Shell {
    @Volatile private var svc: IShellService? = null
    @Volatile private var binding = false
    @Volatile private var bindingSince = 0L
    private val main = Handler(Looper.getMainLooper())

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            if (binder != null && binder.pingBinder()) {
                svc = IShellService.Stub.asInterface(binder)
                runCatching { dev.balearic.Settings.shizukuSeen = true }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            svc = null
            binding = false
        }
    }

    fun binderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = binderAlive() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    val available: Boolean get() = svc?.asBinder()?.pingBinder() == true

    fun state(): String = when {
        available -> "ready"
        !binderAlive() -> "Shizuku not running"
        !hasPermission() -> "Shizuku permission not granted"
        else -> "connecting"
    }

    fun requestPermission() {
        if (binderAlive() && !hasPermission()) Shizuku.requestPermission(42)
    }

    fun ensureBound() {
        if (available || !hasPermission()) return
        if (binding && System.currentTimeMillis() - bindingSince < 10_000) return
        binding = true
        bindingSince = System.currentTimeMillis()
        main.post {
            runCatching { Shizuku.bindUserService(args, conn) }.onFailure { binding = false }
        }
    }

    fun onBinderDead() {
        svc = null
        binding = false
    }

    suspend fun awaitReady(timeoutMs: Long = 5000): Boolean {
        ensureBound()
        val end = System.currentTimeMillis() + timeoutMs
        while (!available && System.currentTimeMillis() < end) {
            delay(100)
            ensureBound()
        }
        return available
    }

    /** Runs `sh -c cmd` as the shell user. */
    suspend fun run(
        cmd: String,
        timeoutMs: Long = 30_000,
        stdin: File? = null,
        mergeStderr: Boolean = true,
        maxBytes: Int = 4 shl 20,
    ): ExecResult = withContext(Dispatchers.IO) {
        if (!awaitReady()) throw ShellUnavailable(
            "Privileged shell unavailable (${state()}). Shizuku must be running and Balearic authorized in it."
        )
        val s = svc ?: throw ShellUnavailable("shell disconnected")
        val pipe = ParcelFileDescriptor.createPipe()
        val inPfd = stdin?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val reader = async(Dispatchers.IO) {
            ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).use { readCapped(it, maxBytes) }
        }
        val code = try {
            s.exec(cmd, inPfd, pipe[1], mergeStderr, timeoutMs)
        } catch (e: Exception) {
            svc = null
            pipe[1].close()
            inPfd?.close()
            reader.await()
            throw ShellUnavailable("shell call failed: ${e.message}")
        }
        pipe[1].close()
        inPfd?.close()
        val (bytes, trunc) = reader.await()
        ExecResult(code, bytes, trunc)
    }

    private fun readCapped(input: InputStream, max: Int): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var truncated = false
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            val room = max - out.size()
            if (room > 0) out.write(buf, 0, minOf(n, room))
            if (n > room) truncated = true // keep draining so the writer never blocks
        }
        return out.toByteArray() to truncated
    }

    fun q(s: String): String = shQuote(s)
}

/** Single-quote a string for sh (safe for any content). */
fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

