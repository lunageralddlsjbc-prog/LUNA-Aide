package com.luna.adie.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.adie.model.ConsoleEntry
import com.luna.adie.model.LogSeverity
import com.luna.adie.ui.theme.LunaColors

@Composable
fun ConsoleScreen(
    entries: List<ConsoleEntry>,
    onClear: () -> Unit,
    onJumpToLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().background(LunaColors.EditorBg)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(LunaColors.PanelBg).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Console Output (${entries.size})",
                color = LunaColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClear) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear", tint = LunaColors.TextMuted)
            }
        }
        if (entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No logs or errors yet.", color = LunaColors.GutterText, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(entries, key = { it.id }) { entry ->
                    val color = when (entry.severity) {
                        LogSeverity.ERROR -> LunaColors.ErrorRed
                        LogSeverity.WARNING -> LunaColors.WarningYellow
                        LogSeverity.SUCCESS -> LunaColors.RunGreen
                        LogSeverity.INFO -> LunaColors.TextPrimary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LunaColors.CardBg)
                            .clickable(enabled = entry.line != null) { entry.line?.let(onJumpToLine) }
                            .padding(10.dp)
                    ) {
                        Text("[${entry.timestamp}]", color = LunaColors.GutterText, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (entry.line != null) "L${entry.line}: ${entry.message}" else entry.message,
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}
