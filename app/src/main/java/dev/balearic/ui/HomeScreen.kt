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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(
    s: DeviceStatus,
    padding: PaddingValues,
    onStep: (StepId) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
) {
    val sc = LocalStatusColors.current
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            val ready = s.ready
            val agentActive = s.lastAgentCallAt > 0 && System.currentTimeMillis() - s.lastAgentCallAt < 60_000
            Card(
                colors = CardDefaults.cardColors(containerColor = if (ready) sc.okContainer else sc.warnContainer),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (ready) Icons.Filled.CheckCircle else Icons.Filled.Warning, null,
                            tint = if (ready) sc.ok else sc.warn, modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when {
                                !s.serverRunning -> "Server stopped"
                                ready && agentActive -> "Agent connected"
                                ready -> "Ready for agents"
                                else -> "Setup: ${s.doneCount} of ${s.steps.size} done"
                            },
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            !s.serverRunning -> "Agents are cut off. Start the server to let them connect."
                            ready -> "Last agent activity: ${ago(s.lastAgentCallAt)}"
                            else -> "Finish the steps below. Each one takes under a minute."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!ready) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { s.doneCount / s.steps.size.toFloat() },
                            modifier = Modifier.fillMaxWidth(), color = sc.warn,
                        )
                    }
                    if (s.serverRunning) {
                        Spacer(Modifier.height(12.dp))
                        Text(s.mcpUrl, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(16.dp))
                    if (s.serverRunning) {
                        OutlinedButton(
                            onClick = onStopServer,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = sc.bad),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.Lock, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text("Stop server (kill switch)")
                        }
                    } else {
                        Button(onClick = onStartServer, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text("Start server")
                        }
                    }
                }
            }
        }

        item { SectionHeader("Setup") }
        items(s.steps, key = { it.id }) { step -> StepRow(step, onStep) }

        item { SectionHeader("Protection") }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    KeyValue("Agent permissions", s.tier.title)
                    KeyValue("Protect my files", if (s.protectFiles) "On" else "Off")
                    KeyValue("Tailscale only", if (s.tailscaleOnly) "On" else "Off")
                    if (!s.protectFiles || !s.tailscaleOnly) {
                        Spacer(Modifier.height(8.dp))
                        Text("Some protections are off. Change them in Settings.", color = sc.warn, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepRow(step: SetupStep, onStep: (StepId) -> Unit) {
    val sc = LocalStatusColors.current
    Card(shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (step.done) Icons.Filled.CheckCircle else Icons.Filled.Warning, contentDescription = if (step.done) "Done" else "To do",
                tint = if (step.done) sc.ok else sc.warn, modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(step.title, style = MaterialTheme.typography.titleSmall)
                Text(step.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!step.done) {
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { onStep(step.id) }, enabled = step.enabled) { Text(step.actionLabel) }
            }
        }
    }
}
