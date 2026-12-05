package dev.balearic

import dev.balearic.server.Mcp
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTest {
    private suspend fun call(body: String) = Mcp.handle(body, "test")?.let { JSONObject(it) }

    @Test fun initializeNegotiatesVersion() = runTest {
        val r = call("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")!!
        val res = r.getJSONObject("result")
        assertEquals("2025-06-18", res.getString("protocolVersion"))
        assertEquals("balearic", res.getJSONObject("serverInfo").getString("name"))
        assertTrue(res.getString("instructions").contains("untrusted"))
    }

    @Test fun unknownVersionFallsBack() = runTest {
        val r = call("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"1999-01-01"}}""")!!
        assertEquals("2025-06-18", r.getJSONObject("result").getString("protocolVersion"))
    }

    @Test fun notificationsGetNoBody() = runTest {
        assertNull(Mcp.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", "t"))
    }

    @Test fun pingAndErrors() = runTest {
        assertTrue(call("""{"jsonrpc":"2.0","id":"a","method":"ping"}""")!!.has("result"))
        assertEquals(-32601, call("""{"jsonrpc":"2.0","id":2,"method":"nope"}""")!!.getJSONObject("error").getInt("code"))
        assertEquals(-32700, call("{broken")!!.getJSONObject("error").getInt("code"))
    }

    @Test fun idTypePreserved() = runTest {
        assertEquals("abc", call("""{"jsonrpc":"2.0","id":"abc","method":"ping"}""")!!.getString("id"))
    }
}
