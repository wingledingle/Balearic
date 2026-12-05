package dev.balearic

import dev.balearic.ui.Snippets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnippetsTest {
    private val s = Snippets.all("http://100.1.2.3:8765", "tok123")

    @Test fun everySnippetHasUrlAndToken() {
        for (sn in s) {
            assertTrue(sn.id, sn.code.contains("100.1.2.3"))
            assertTrue(sn.id, sn.code.contains("tok123"))
        }
    }

    @Test fun jsonSnippetsAreValidJson() {
        val oc = JSONObject(s.first { it.id == "opencode" }.code)
        assertEquals("http://100.1.2.3:8765/mcp", oc.getJSONObject("mcp").getJSONObject("balearic").getString("url"))
        val mj = JSONObject(s.first { it.id == "mcp-json" }.code)
        assertEquals("Bearer tok123", mj.getJSONObject("mcpServers").getJSONObject("balearic").getJSONObject("headers").getString("Authorization"))
    }
}
