package dev.balearic.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.balearic.AuditLog
import dev.balearic.AutoSetup
import dev.balearic.BalearicService
import dev.balearic.Settings
import dev.balearic.shell.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Respect the kill switch: only auto-start if the human didn't stop it.
        if (Settings.onboarded && Settings.autostart && Settings.enabled && !BalearicService.running) startServer()
        setContent { BalearicTheme { Root() } }
    }

    private fun startServer() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        BalearicService.start(this)
    }

    private fun openApp(pkg: String, fallbackUrl: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        runCatching { startActivity(i ?: Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))) }
    }

    private fun openUrl(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    private fun copy(label: String, text: String, sensitive: Boolean) {
        val clip = ClipData.newPlainText(label, text)
        if (sensitive && Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

    private fun share(text: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share config"))

    private enum class Tab(val label: String, val icon: ImageVector) {
        HOME("Status", Icons.Filled.Home), CONNECT("Connect", Icons.Filled.Share),
        ACTIVITY("Activity", Icons.AutoMirrored.Filled.List), SETTINGS("Settings", Icons.Filled.Settings),
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Root() {
        var onboarded by rememberSaveable { mutableStateOf(Settings.onboarded) }
        if (!onboarded) {
            OnboardingScreen {
                Settings.onboarded = true
                AuditLog.add("onboarding accepted")
                onboarded = true
                startServer()
            }
            return
        }

        var refresh by remember { mutableIntStateOf(0) }
        var status by remember { mutableStateOf(DeviceStatus.read()) }
        LaunchedEffect(refresh) {
            while (true) {
                status = withContext(Dispatchers.Default) { DeviceStatus.read() }
                delay(1500)
            }
        }
        val bump: () -> Unit = { refresh++ }

        var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var setupReport by remember { mutableStateOf<String?>(null) }
        var setupRunning by remember { mutableStateOf(false) }
        var confirmRegen by remember { mutableStateOf(false) }

        fun toast(msg: String) { scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }

        fun runAutoSetup() {
            setupRunning = true; setupReport = ""
            scope.launch {
                setupReport = withContext(Dispatchers.Default) { AutoSetup.run() }
                setupRunning = false; bump()
            }
        }

        val onStep: (StepId) -> Unit = { id ->
            when (id) {
                StepId.SERVER -> { startServer(); bump() }
                StepId.TAILSCALE -> openApp("com.tailscale.ipn", "https://play.google.com/store/apps/details?id=com.tailscale.ipn")
                StepId.SHIZUKU -> openApp("moe.shizuku.privileged.api", "https://shizuku.rikka.app/download/")
                StepId.AUTHORIZE -> if (Shell.hasPermission()) toast("Already authorized") else Shell.requestPermission()
                StepId.A11Y -> if (Shell.hasPermission()) runAutoSetup()
                else runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (tab == Tab.HOME) "Balearic" else tab.label) },
                    actions = {
                        val sc = LocalStatusColors.current
                        when {
                            !status.serverRunning -> Pill("Stopped", sc.bad, sc.bad.copy(alpha = 0.12f))
                            status.ready -> Pill("Online", sc.ok, sc.okContainer)
                            else -> Pill("Setup", sc.warn, sc.warnContainer)
                        }
                        Spacer(Modifier.width(12.dp))
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, null) }, label = { Text(t.label) })
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            when (tab) {
                Tab.HOME -> HomeScreen(
                    status, padding, onStep,
                    onStartServer = { startServer(); bump() },
                    onStopServer = { BalearicService.stop(this@MainActivity); toast("Server stopped. Agents are cut off until you start it."); bump() },
                )
                Tab.CONNECT -> ConnectScreen(
                    status, padding,
                    onCopy = { label, text, sensitive -> copy(label, text, sensitive); toast("$label copied") },
                    onShare = { share(it) },
                    onRegenerate = { confirmRegen = true },
                )
                Tab.ACTIVITY -> ActivityScreen(padding)
                Tab.SETTINGS -> SettingsScreen(status, padding, onChanged = bump, onOpenUrl = { openUrl(it) })
            }
        }

        if (confirmRegen) AlertDialog(
            onDismissRequest = { confirmRegen = false },
            title = { Text("Generate a new token?") },
            text = { Text("Every connected agent loses access until you give it the new token.") },
            confirmButton = {
                TextButton(onClick = { Settings.regenerateToken(); AuditLog.add("token regenerated"); confirmRegen = false; bump(); toast("New token generated") }) { Text("Generate") }
            },
            dismissButton = { TextButton(onClick = { confirmRegen = false }) { Text("Cancel") } },
        )

        setupReport?.let { report ->
            AlertDialog(
                onDismissRequest = { if (!setupRunning) setupReport = null },
                title = { Text(if (setupRunning) "Setting up…" else "Auto-setup finished") },
                text = {
                    if (setupRunning) LinearProgressIndicator()
                    else Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(report, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                },
                confirmButton = { if (!setupRunning) TextButton(onClick = { setupReport = null }) { Text("Done") } },
            )
        }
    }
}
