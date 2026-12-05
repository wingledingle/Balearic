package dev.balearic.tools

import dev.balearic.AuditLog
import dev.balearic.Settings
import dev.balearic.Tier
import dev.balearic.shell.ShellUnavailable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class ToolResult {
    val content = JSONArray()
    var isError = false

    fun text(s: String) = apply { content.put(JSONObject().put("type", "text").put("text", s)) }
    fun image(b64: String, mime: String = "image/jpeg") =
        apply { content.put(JSONObject().put("type", "image").put("data", b64).put("mimeType", mime)) }

    fun toJson(): JSONObject = JSONObject().put("content", content).put("isError", isError)

    companion object {
        fun text(s: String) = ToolResult().text(s)
        fun error(s: String) = ToolResult().text(s).also { it.isError = true }
    }
}

class ToolError(msg: String) : Exception(msg)

class Prop(val name: String, val type: String, val desc: String, val enum: List<String>? = null, val items: String? = null)

fun str(n: String, d: String, enum: List<String>? = null) = Prop(n, "string", d, enum)
fun int(n: String, d: String) = Prop(n, "integer", d)
fun num(n: String, d: String) = Prop(n, "number", d)
fun bool(n: String, d: String) = Prop(n, "boolean", d)

class Tool(
    val name: String,
    val tier: Tier,
    val description: String,
    val props: List<Prop>,
    val required: List<String>,
    val handler: suspend (JSONObject) -> ToolResult,
) {
    fun schema(): JSONObject {
        val p = JSONObject()
        for (x in props) {
            val o = JSONObject().put("type", x.type).put("description", x.desc)
            x.enum?.let { o.put("enum", JSONArray(it)) }
            p.put(x.name, o)
        }
        return JSONObject().put("type", "object").put("properties", p).put("required", JSONArray(required))
    }

    fun describe(): JSONObject =
        JSONObject().put("name", name).put("description", description).put("inputSchema", schema())
}

fun JSONObject.reqStr(k: String): String =
    optString(k, "").ifEmpty { throw ToolError("missing required argument '$k'") }

fun JSONObject.optIntOrNull(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null

object Tools {
    private val all = LinkedHashMap<String, Tool>()

    /** Screen-changing tools run one at a time so two agents can't interleave taps. */
    private val screenLock = Mutex()

    fun register(t: Tool) { all[t.name] = t }

    fun tool(
        name: String, tier: Tier, description: String,
        vararg props: Prop, required: List<String> = emptyList(),
        handler: suspend (JSONObject) -> ToolResult,
    ) = register(Tool(name, tier, description, props.toList(), required, handler))

    init { ToolDefs.registerAll() }

    fun enabled(): List<Tool> = all.values.filter {
        it.tier.level <= Settings.tier.level && !(it.name == "shell" && Settings.protectFiles)
    }

    suspend fun call(name: String, args: JSONObject, caller: String): ToolResult {
        val t = all[name] ?: return ToolResult.error("unknown tool '$name'")
        if (t.tier.level > Settings.tier.level) {
            AuditLog.add("DENIED $caller $name (tier ${t.tier} > ${Settings.tier})")
            return ToolResult.error("tool '$name' needs tier ${t.tier}; device is set to ${Settings.tier}. Ask the human to raise it in the Balearic app.")
        }
        val started = System.currentTimeMillis()
        AuditLog.lastAgentCallAt = started
        val r = try {
            if (t.tier == Tier.INTERACT) {
                withTimeoutOrNull(60_000) { screenLock.withLock { t.handler(args) } }
                    ?: ToolResult.error("the screen is busy with another agent's action; retry in a moment")
            } else t.handler(args)
        } catch (e: ToolError) {
            ToolResult.error(e.message ?: "error")
        } catch (e: ShellUnavailable) {
            ToolResult.error(e.message ?: "shell unavailable")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult.error("${e.javaClass.simpleName}: ${e.message}")
        }
        val argStr = args.toString().let { if (it.length > 200) it.take(200) + "…" else it }
        AuditLog.add("${if (r.isError) "ERR" else "OK "} $caller $name $argStr ${System.currentTimeMillis() - started}ms")
        return r
    }
}
