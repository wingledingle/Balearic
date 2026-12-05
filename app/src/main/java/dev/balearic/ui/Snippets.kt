package dev.balearic.ui

/** Ready-to-paste connection configs for each supported agent. Pure, unit-tested. */
data class Snippet(val id: String, val title: String, val where: String, val code: String)

object Snippets {
    fun all(baseUrl: String, token: String): List<Snippet> {
        val mcp = "$baseUrl/mcp"
        return listOf(
            Snippet(
                "claude-code", "Claude Code", "Run in a terminal on a computer that's on your tailnet",
                "claude mcp add --transport http balearic $mcp --header \"Authorization: Bearer $token\"",
            ),
            Snippet(
                "codex", "Codex CLI", "Add to ~/.codex/config.toml, then set the env var",
                "[mcp_servers.balearic]\nurl = \"$mcp\"\nbearer_token_env_var = \"BALEARIC_TOKEN\"\n\n# shell:\nexport BALEARIC_TOKEN=$token",
            ),
            Snippet(
                "opencode", "OpenCode", "Add to opencode.json (project) or ~/.config/opencode/opencode.json",
                """{
  "${'$'}schema": "https://opencode.ai/config.json",
  "mcp": {
    "balearic": {
      "type": "remote",
      "url": "$mcp",
      "headers": { "Authorization": "Bearer $token" },
      "enabled": true
    }
  }
}""",
            ),
            Snippet(
                "mcp-json", "Claude Desktop, Cursor, other MCP clients", "Add to the client's MCP servers config",
                """{
  "mcpServers": {
    "balearic": {
      "type": "http",
      "url": "$mcp",
      "headers": { "Authorization": "Bearer $token" }
    }
  }
}""",
            ),
            Snippet(
                "cli", "Cloud sessions & the balearic CLI", "Environment for tools/balearic.py (run tools/cloud-tailscale.sh first in the cloud)",
                "export BALEARIC_URL=$baseUrl\nexport BALEARIC_TOKEN=$token",
            ),
            Snippet(
                "curl", "Quick test with curl", "Should print the phone's details",
                "curl -H \"Authorization: Bearer $token\" -d '{}' $baseUrl/api/tools/device_info",
            ),
        )
    }
}
