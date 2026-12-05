package dev.balearic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.balearic.AuditLog
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityScreen(padding: PaddingValues) {
    var entries by remember { mutableStateOf(AuditLog.entries().asReversed()) }
    LaunchedEffect(Unit) {
        while (true) { entries = AuditLog.entries().asReversed(); delay(1500) }
    }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val sc = LocalStatusColors.current
    LazyColumn(
        contentPadding = PaddingValues(top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        if (entries.isEmpty()) item {
            EmptyState("No activity yet", "Every action an agent takes on this phone will appear here.")
        }
        items(entries.size) { i ->
            val e = entries[i]
            val (label, color) = when (e.kind) {
                "OK" -> "OK" to sc.ok
                "ERR" -> "Error" to sc.bad
                "DENIED", "REJECTED" -> "Blocked" to sc.warn
                "UPLOAD" -> "Upload" to MaterialTheme.colorScheme.primary
                else -> "Info" to sc.muted
            }
            val body = e.text.removePrefix(e.kind).trim()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 6.dp).size(8.dp).background(color, CircleShape))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
                        Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        body.ifEmpty { e.text }, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(start = 36.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}
