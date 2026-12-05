package dev.balearic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.balearic.AuditLog
import dev.balearic.BuildConfig
import dev.balearic.Settings
import dev.balearic.Tier

private class Confirm(val title: String, val body: String, val confirm: String, val action: () -> Unit)

@Composable
fun SettingsScreen(s: DeviceStatus, padding: PaddingValues, onChanged: () -> Unit, onOpenUrl: (String) -> Unit) {
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var showLicenses by remember { mutableStateOf(false) }

    fun setTier(t: Tier) { Settings.tier = t; AuditLog.add("tier -> $t"); onChanged() }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        item { SectionHeader("What agents may do") }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Tier.entries.forEachIndexed { i, t ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = s.tier == t, role = Role.RadioButton, onClick = {
                                    if (t == Tier.FULL && s.tier != Tier.FULL) confirm = Confirm(
                                        "Allow full shell access?",
                                        "Agents could run any command with developer privileges. This only takes effect if Protect my files is off.",
                                        "Allow",
                                    ) { setTier(t) } else setTier(t)
                                })
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = s.tier == t, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(t.title, style = MaterialTheme.typography.titleSmall)
                                Text(t.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (i < Tier.entries.size - 1) HorizontalDivider(Modifier.padding(start = 60.dp))
                    }
                }
            }
        }

        item { SectionHeader("Safety") }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column {
                    ToggleRow(
                        "Protect my files",
                        "Agents only use /sdcard/Balearic, can't uninstall or wipe your apps, and get no raw shell. Recommended if this phone has personal data.",
                        s.protectFiles,
                    ) { on ->
                        if (!on) confirm = Confirm(
                            "Turn off file protection?",
                            "Agents will be able to read, change and delete any file in shared storage (photos, downloads, documents) and uninstall any app. Back up first.",
                            "Turn off",
                        ) { Settings.protectFiles = false; AuditLog.add("protect files -> false"); onChanged() }
                        else { Settings.protectFiles = true; AuditLog.add("protect files -> true"); onChanged() }
                    }
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                    ToggleRow(
                        "Tailscale connections only",
                        "Reject anything that doesn't come through your private Tailscale network.",
                        s.tailscaleOnly,
                    ) { on ->
                        if (!on) confirm = Confirm(
                            "Allow connections from your Wi-Fi?",
                            "Any device on the same network that has the token could control this phone, and the token travels unencrypted over Wi-Fi.",
                            "Allow",
                        ) { Settings.tailscaleOnly = false; onChanged() }
                        else { Settings.tailscaleOnly = true; onChanged() }
                    }
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                    ToggleRow("Start on boot", "Bring the server back automatically after a restart, unless you stopped it.", s.autostart) { on ->
                        Settings.autostart = on; onChanged()
                    }
                }
            }
        }

        item { SectionHeader("About") }
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    KeyValue("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    KeyValue("Server port", s.port.toString(), mono = true)
                    KeyValue("License", "Apache-2.0")
                    Row {
                        TextButton(onClick = { onOpenUrl("https://github.com/wingledingle/Balearic") }) { Text("Source code") }
                        TextButton(onClick = { showLicenses = true }) { Text("Open-source licenses") }
                    }
                }
            }
        }
    }

    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(c.title) },
            text = { Text(c.body) },
            confirmButton = { TextButton(onClick = { c.action(); confirm = null }) { Text(c.confirm) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    if (showLicenses) AlertDialog(
        onDismissRequest = { showLicenses = false },
        title = { Text("Open-source licenses") },
        text = {
            Text(
                "Balearic — Apache-2.0\n\nShizuku API — MIT, © RikkaW\nKtor — Apache-2.0, JetBrains\nkotlinx.coroutines — Apache-2.0, JetBrains\n" +
                    "Jetpack Compose & AndroidX — Apache-2.0, Google\nSLF4J — MIT, QOS.ch\n\nRequires (not bundled): Shizuku app — Apache-2.0",
            )
        },
        confirmButton = { TextButton(onClick = { showLicenses = false }) { Text("Close") } },
    )
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
