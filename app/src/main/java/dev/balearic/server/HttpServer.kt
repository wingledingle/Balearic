package dev.balearic.server

import dev.balearic.AuditLog
import dev.balearic.Net
import dev.balearic.Settings
import dev.balearic.Tier
import dev.balearic.shell.Shell
import dev.balearic.tools.Guard
import dev.balearic.tools.Installer
import dev.balearic.tools.ToolError
import dev.balearic.tools.Tools
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveStream
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.util.pipeline.PipelineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object HttpServer {
    private const val MAX_UPLOAD = 1L shl 30 // 1 GB

    @Volatile private var engine: ApplicationEngine? = null
    @Volatile var runningPort: Int = 0
        private set

    val running get() = engine != null

    @Synchronized
    fun start() {
        if (engine != null) return
        val port = Settings.port
        engine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            routing {
                get("/") {
                    call.respondText(JSONObject().put("name", "balearic").put("mcp", "/mcp").put("rest", "/api/tools").toString(), ContentType.Application.Json)
                }
                post("/mcp") {
                    val caller = guard() ?: return@post
                    val resp = Mcp.handle(call.receiveText(), caller)
                    if (resp == null) call.respondText("", status = HttpStatusCode.Accepted)
                    else call.respondText(resp, ContentType.Application.Json)
                }
                delete("/mcp") { call.respondText("stateless server", status = HttpStatusCode.MethodNotAllowed) }
                get("/mcp") { call.respondText("SSE stream not supported; POST JSON-RPC", status = HttpStatusCode.MethodNotAllowed) }
                get("/api/tools") {
                    guard() ?: return@get
                    call.respondText(JSONArray(Tools.enabled().map { it.describe() }).toString(), ContentType.Application.Json)
                }
                post("/api/tools/{name}") {
                    val caller = guard() ?: return@post
                    val body = call.receiveText().ifBlank { "{}" }
                    val r = Tools.call(call.parameters["name"]!!, JSONObject(body), caller)
                    call.respondText(r.toJson().toString(), ContentType.Application.Json,
                        if (r.isError) HttpStatusCode.UnprocessableEntity else HttpStatusCode.OK)
                }
                post("/api/upload") { upload() }
                put("/api/upload") { upload() }
                put("/api/upload/{name}") { upload() }
                get("/api/files") { download() }
                get("/api/audit") {
                    guard() ?: return@get
                    call.respondText(AuditLog.recent(call.request.queryParameters["n"]?.toIntOrNull() ?: 200).joinToString("\n"))
                }
            }
        }.start(wait = false)
        runningPort = port
        AuditLog.add("server started on :$port")
    }

    @Synchronized
    fun stop() {
        engine?.stop(300, 1500)
        engine = null
        runningPort = 0
        AuditLog.add("server stopped")
    }

    /** Network + token check. Returns a caller label, or null after responding with an error. */
    private suspend fun PipelineContext<Unit, ApplicationCall>.guard(minTier: Tier = Tier.OBSERVE): String? {
        val peer = call.request.local.remoteAddress
        if (!Net.isAllowedPeer(peer)) {
            AuditLog.add("REJECTED non-tailscale peer $peer")
            call.respondText("forbidden: only Tailscale peers allowed (toggle in app)", status = HttpStatusCode.Forbidden)
            return null
        }
        val given = call.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
            ?: call.request.queryParameters["token"] ?: ""
        if (!MessageDigest.isEqual(given.toByteArray(), Settings.token.toByteArray())) {
            AuditLog.add("REJECTED bad token from $peer")
            call.respondText("unauthorized", status = HttpStatusCode.Unauthorized)
            return null
        }
        if (Settings.tier.level < minTier.level) {
            call.respondText("forbidden: needs tier $minTier, device is set to ${Settings.tier}", status = HttpStatusCode.Forbidden)
            return null
        }
        return peer
    }

    private suspend fun PipelineContext<Unit, ApplicationCall>.upload() {
        val caller = guard(Tier.INSTALL) ?: return
        val q = call.request.queryParameters
        try { q["dest"]?.let { Guard.checkPath(it) } } catch (e: ToolError) {
            return call.respondText(e.message ?: "forbidden", status = HttpStatusCode.Forbidden)
        }
        val name = (call.parameters["name"] ?: q["name"] ?: "upload-${System.currentTimeMillis()}.apk").replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifEmpty { "upload.bin" }
        val len = call.request.header("Content-Length")?.toLongOrNull()
        if (len != null && len > MAX_UPLOAD) return call.respondText("too large (max ${MAX_UPLOAD shr 20} MB)", status = HttpStatusCode.PayloadTooLarge)
        Installer.pruneUploads()
        val f = File(Installer.uploadsDir(), name)
        val written = withContext(Dispatchers.IO) {
            call.receiveStream().use { i ->
                f.outputStream().use { o ->
                    val buf = ByteArray(256 * 1024); var total = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        total += n
                        if (total > MAX_UPLOAD) break
                        o.write(buf, 0, n)
                    }
                    total
                }
            }
        }
        if (written > MAX_UPLOAD) { f.delete(); return call.respondText("too large", status = HttpStatusCode.PayloadTooLarge) }
        val out = JSONObject().put("path", f.absolutePath).put("bytes", f.length())
        AuditLog.add("UPLOAD $caller $name ${f.length()}B")
        try {
            q["dest"]?.let { dest ->
                val r = Shell.run("cat > ${Shell.q(dest)}", stdin = f)
                out.put("dest", dest).put("copied", r.ok)
            }
            if (q["install"] == "1" || q["install"] == "true") {
                val args = JSONObject().put("path", f.absolutePath).put("launch", q["launch"] == "1" || q["launch"] == "true")
                q["grant"]?.let { args.put("grant", it != "0" && it != "false") }
                val r = Tools.call("install_apk", args, caller)
                out.put("install", r.toJson())
                if (r.isError) return call.respondText(out.toString(), ContentType.Application.Json, HttpStatusCode.UnprocessableEntity)
            }
        } catch (e: Exception) {
            out.put("error", e.message)
            return call.respondText(out.toString(), ContentType.Application.Json, HttpStatusCode.InternalServerError)
        }
        call.respondText(out.toString(), ContentType.Application.Json)
    }

    private suspend fun PipelineContext<Unit, ApplicationCall>.download() {
        guard(Tier.INSTALL) ?: return
        val path = call.request.queryParameters["path"] ?: return call.respondText("path required", status = HttpStatusCode.BadRequest)
        try { Guard.checkPath(path) } catch (e: ToolError) {
            return call.respondText(e.message ?: "forbidden", status = HttpStatusCode.Forbidden)
        }
        val f = File(path)
        call.response.header("Content-Disposition", "attachment; filename=\"${f.name}\"")
        if (f.isFile && f.canRead()) return call.respondFile(f)
        val r = Shell.run("cat ${Shell.q(path)}", mergeStderr = false, maxBytes = 256 shl 20)
        if (!r.ok) return call.respondText("cannot read $path (exit ${r.code})", status = HttpStatusCode.NotFound)
        call.respondBytes(r.bytes, ContentType.Application.OctetStream)
    }
}
