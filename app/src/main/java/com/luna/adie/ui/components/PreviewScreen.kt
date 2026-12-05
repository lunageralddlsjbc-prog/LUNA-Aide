package com.luna.adie.ui.components

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.luna.adie.engine.XmlLayoutInflator
import com.luna.adie.model.LogSeverity
import com.luna.adie.model.PreviewResult
import com.luna.adie.model.UiNode
import com.luna.adie.ui.theme.LunaColors

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(
    previewResult: PreviewResult,
    onRunClick: () -> Unit,
    onRuntimeLog: (LogSeverity, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().background(LunaColors.EditorBg).padding(12.dp)) {
        when (previewResult) {
            is PreviewResult.Empty -> {
                Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No Live Preview Yet", color = LunaColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("Press RUN to render your code instantly.", color = LunaColors.TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onRunClick, colors = ButtonDefaults.buttonColors(containerColor = LunaColors.RunGreen)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("RUN NOW", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
            is PreviewResult.HtmlPreview -> {
                AndroidView(
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).border(1.dp, LunaColors.Border, RoundedCornerShape(12.dp)),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                                    val sev = if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) LogSeverity.ERROR else LogSeverity.INFO
                                    onRuntimeLog(sev, "JS: ${msg.message()}")
                                    return true
                                }
                            }
                        }
                    },
                    update = { it.loadDataWithBaseURL("http://127.0.0.1:8080/", previewResult.html, "text/html", "UTF-8", null) }
                )
            }
            is PreviewResult.XmlPreview -> {
                AndroidView(
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color(0xFF141416)).border(1.dp, LunaColors.Border, RoundedCornerShape(12.dp)),
                    factory = { FrameLayout(it) },
                    update = { container ->
                        container.removeAllViews()
                        container.addView(XmlLayoutInflator.inflate(container.context, previewResult.xml) { onRuntimeLog(LogSeverity.INFO, it) })
                    }
                )
            }
            is PreviewResult.NativeUiPreview -> {
                Column(
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Color(0xFF14161A)).border(1.dp, LunaColors.Border, RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                        previewResult.nodes.forEach { RenderUiNode(it, onRuntimeLog) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderUiNode(node: UiNode, onRuntimeLog: (LogSeverity, String) -> Unit) {
    when (node) {
        is UiNode.TopBar -> Row(
            modifier = Modifier.fillMaxWidth().background(LunaColors.PanelBg).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(node.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("LIVE", color = LunaColors.RunGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(LunaColors.RunGreen.copy(alpha = 0.15f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        is UiNode.CameraSkeleton -> {
            var flashOn by remember { mutableStateOf(false) }
            var lensText by remember { mutableStateOf("BACK") }
            var shots by remember { mutableIntStateOf(0) }
            Box(
                modifier = Modifier.fillMaxWidth().height(260.dp).padding(12.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0C1017)).border(1.dp, Color(0xFF2B3442), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = "Camera", tint = LunaColors.SynType, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("${node.title} ($lensText)", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    if (shots > 0) Text("Captured frames: $shots", color = LunaColors.RunGreen, fontSize = 11.sp)
                }
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { flashOn = !flashOn; onRuntimeLog(LogSeverity.INFO, "Camera Flash: ${if (flashOn) "ON" else "OFF"}") }) {
                        Icon(Icons.Rounded.FlashOn, contentDescription = "Flash", tint = if (flashOn) LunaColors.WarningYellow else Color.White)
                    }
                    Surface(onClick = { shots++; onRuntimeLog(LogSeverity.SUCCESS, "Camera Skeleton captured photo #$shots") },
                        shape = CircleShape, color = Color.White, modifier = Modifier.size(48.dp)) {}
                    IconButton(onClick = { lensText = if (lensText == "BACK") "FRONT" else "BACK"; onRuntimeLog(LogSeverity.INFO, "Lens -> $lensText") }) {
                        Icon(Icons.Rounded.Cameraswitch, contentDescription = "Switch", tint = Color.White)
                    }
                }
            }
        }
        is UiNode.TextBlock -> Text(node.text, color = if (node.isHeading) Color.White else LunaColors.TextPrimary,
            fontWeight = if (node.isHeading) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = if (node.isHeading) 16.sp else 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        is UiNode.InputField -> {
            var value by remember { mutableStateOf(node.initialValue) }
            OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(node.hint) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        }
        is UiNode.ToggleSwitch -> {
            var checked by remember { mutableStateOf(node.checked) }
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(node.label, color = Color.White, modifier = Modifier.weight(1f))
                Switch(checked = checked, onCheckedChange = { checked = it; onRuntimeLog(LogSeverity.INFO, "${node.label} -> $it") })
            }
        }
        is UiNode.ActionButton -> Button(
            onClick = { onRuntimeLog(LogSeverity.INFO, "Clicked '${node.label}'") },
            colors = ButtonDefaults.buttonColors(containerColor = if (node.isPrimary) LunaColors.AccentBlue else LunaColors.CardBg),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        ) { Text(node.label, color = Color.White) }
        is UiNode.RowGroup -> Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            node.children.forEach { child ->
                if (child is UiNode.ActionButton) {
                    Button(
                        onClick = { onRuntimeLog(LogSeverity.INFO, "Clicked '${child.label}'") },
                        colors = ButtonDefaults.buttonColors(containerColor = if (child.isPrimary) LunaColors.AccentBlue else LunaColors.CardBg),
                        modifier = Modifier.weight(1f)
                    ) { Text(child.label, color = Color.White, maxLines = 1) }
                }
            }
        }
        is UiNode.CardGroup -> Card(colors = CardDefaults.cardColors(containerColor = LunaColors.CardBg), modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(node.title, color = LunaColors.SynType, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                node.children.forEach { RenderUiNode(it, onRuntimeLog) }
            }
        }
        is UiNode.ListPreview -> Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            node.items.forEach { item ->
                Surface(color = LunaColors.CardBg, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(item, color = LunaColors.TextPrimary, modifier = Modifier.padding(12.dp))
                }
            }
        }
        is UiNode.FabButton -> Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterEnd) {
            FloatingActionButton(onClick = { onRuntimeLog(LogSeverity.INFO, "FAB clicked") }, containerColor = LunaColors.AccentBlue) {
                Text(node.label, color = Color.White, fontSize = 18.sp)
            }
        }
    }
}
