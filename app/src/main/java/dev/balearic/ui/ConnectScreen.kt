package dev.balearic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
fun ConnectScreen(
    s: DeviceStatus,
    padding: PaddingValues,
    onCopy: (label: String, text: String, sensitive: Boolean) -> Unit,
    onShare: (String) -> Unit,
    onRegenerate: () -> Unit,
) {
    val sc = LocalStatusColors.current
    var showToken by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!s.serverRunning || s.tailscaleIp == null) item {
            Card(colors = CardDefaults.cardColors(containerColor = sc.warnContainer), shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = sc.warn)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (!s.serverRunning) "The server is stopped, so these won't connect until you start it."
                        else "Tailscale isn't connected. The addresses below use your Wi-Fi IP, which only works on the same network.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        item { SectionHeader("This phone") }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("MCP address", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(s.mcpUrl, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                    Row { TextButton(onClick = { onCopy("Address", s.mcpUrl, false) }) { Text("Copy address") } }
                    Spacer(Modifier.height(6.dp))
                    Text("Access token", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (showToken) s.token else "•".repeat(16) + s.token.takeLast(4),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Hide" else "Show") }
                        TextButton(onClick = { onCopy("Token", s.token, true) }) { Text("Copy token") }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = onRegenerate) { Icon(Icons.Filled.Refresh, contentDescription = "Generate a new token") }
                    }
                }
            }
        }

        item { SectionHeader("Connect an agent") }
        items(Snippets.all(s.baseUrl, s.token), key = { it.id }) { sn ->
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(sn.title, style = MaterialTheme.typography.titleMedium)
                    Text(sn.where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    CodeBlock(sn.code)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { onCopy(sn.title, sn.code, true) }) { Text("Copy") }
                        TextButton(onClick = { onShare(sn.code) }) {
                            Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Share")
                        }
                    }
                }
            }
        }
        item {
            Text(
                "Snippets include your token. Share them only with your own devices.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }
}
