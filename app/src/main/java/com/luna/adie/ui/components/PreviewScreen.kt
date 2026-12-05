package com.luna.adie.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.speech.RecognizerIntent
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.luna.adie.engine.LunaDeviceHelper
import com.luna.adie.engine.XmlLayoutInflator
import com.luna.adie.model.LogSeverity
import com.luna.adie.model.PreviewResult
import com.luna.adie.model.UiNode
import com.luna.adie.ui.theme.LunaColors
import org.json.JSONObject
import java.util.Locale

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(
    previewResult: PreviewResult,
    onRunClick: () -> Unit,
    onRuntimeLog: (LogSeverity, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastCapturedPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var pendingNotification by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }

    fun evalJs(js: String) {
        webViewRef?.post { webViewRef?.evaluateJavascript(js, null) }
    }

    val webCamPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            if (granted) req.grant(req.resources) else req.deny()
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            lastCapturedPhoto = bmp
            val url = LunaDeviceHelper.bitmapToDataUrl(bmp)
            onRuntimeLog(LogSeverity.SUCCESS, "Camera captured real photo (${bmp.width}x${bmp.height})")
            evalJs("window.onCameraPhoto && window.onCameraPhoto(${JSONObject.quote(url)})")
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePhotoLauncher.launch(null)
        else onRuntimeLog(LogSeverity.WARNING, "Camera permission denied")
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotEmpty()) {
                onRuntimeLog(LogSeverity.INFO, "Mic recognized: $spoken")
                evalJs("window.onVoiceResult && window.onVoiceResult(${JSONObject.quote(spoken)})")
            }
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingNotification
        pendingNotification = null
        if (granted && pending != null) {
            LunaDeviceHelper.sendNotification(context, pending.first, pending.second)
            onRuntimeLog(LogSeverity.SUCCESS, "Notification sent: ${pending.first}")
        }
    }

    fun launchCameraCapture() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) takePhotoLauncher.launch(null)
        else cameraPermLauncher.launch(Manifest.permission.CAMERA)
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Luna...")
        }
        runCatching { voiceLauncher.launch(intent) }.onFailure {
            onRuntimeLog(LogSeverity.ERROR, "Voice recognizer unavailable: ${it.message}")
        }
    }

    fun fireNotification(title: String, msg: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotification = title to msg
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            LunaDeviceHelper.sendNotification(context, title, msg)
            onRuntimeLog(LogSeverity.SUCCESS, "Notification sent: $title")
        }
    }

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
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            addJavascriptInterface(object {
                                @JavascriptInterface fun takePhoto() { post { launchCameraCapture() } }
                                @JavascriptInterface fun savePhoto(dataUrl: String): String = LunaDeviceHelper.savePhotoToGallery(ctx, dataUrl)
                                @JavascriptInterface fun setFlash(on: Boolean): Boolean = LunaDeviceHelper.setFlashlight(ctx, on)
                                @JavascriptInterface fun startVoice() { post { launchVoiceInput() } }
                                @JavascriptInterface fun vibrate(ms: Long) { LunaDeviceHelper.vibrate(ctx, ms) }
                                @JavascriptInterface fun notify(title: String, msg: String) { post { fireNotification(title, msg) } }
                                @JavascriptInterface fun saveFile(name: String, body: String): String = LunaDeviceHelper.saveStorageFile(ctx, name, body)
                                @JavascriptInterface fun readFile(name: String): String = LunaDeviceHelper.readStorageFile(ctx, name)
                                @JavascriptInterface fun listFiles(): String = LunaDeviceHelper.listStorageFiles(ctx)
                                @JavascriptInterface fun deviceInfo(): String = LunaDeviceHelper.getDeviceInfoJson(ctx)
                            }, "LunaDevice")
                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest) {
                                    post {
                                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) {
                                            val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                            if (ok) {
                                                request.grant(request.resources)
                                            } else {
                                                pendingWebPermission = request
                                                webCamPermLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        } else {
                                            request.grant(request.resources)
                                        }
                                    }
                                }
                                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                                    val sev = if (msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) LogSeverity.ERROR else LogSeverity.INFO
                                    onRuntimeLog(sev, "JS: ${msg.message()}")
                                    return true
                                }
                            }
                            webViewRef = this
                        }
                    },
                    update = {
                        webViewRef = it
                        it.loadDataWithBaseURL("http://127.0.0.1:8080/", previewResult.html, "text/html", "UTF-8", null)
                    }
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
                        previewResult.nodes.forEach {
                            RenderUiNode(
                                node = it,
                                lastPhoto = lastCapturedPhoto,
                                onToggleFlash = { on -> LunaDeviceHelper.setFlashlight(context, on) },
                                onTakePhoto = { launchCameraCapture() },
                                onRuntimeLog = onRuntimeLog
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderUiNode(
    node: UiNode,
    lastPhoto: Bitmap?,
    onToggleFlash: (Boolean) -> Boolean,
    onTakePhoto: () -> Unit,
    onRuntimeLog: (LogSeverity, String) -> Unit
) {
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
            Box(
                modifier = Modifier.fillMaxWidth().height(260.dp).padding(12.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0C1017)).border(1.dp, Color(0xFF2B3442), RoundedCornerShape(14.dp))
            ) {
                if (lastPhoto != null) {
                    Image(bitmap = lastPhoto.asImageBitmap(), contentDescription = "Captured Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = "Camera", tint = LunaColors.SynType, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Tap Shutter to take real photo ($lensText)", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        val next = !flashOn
                        if (onToggleFlash(next)) flashOn = next
                        onRuntimeLog(LogSeverity.INFO, "Hardware Torch: ${if (flashOn) "ON" else "OFF"}")
                    }) { Icon(Icons.Rounded.FlashOn, contentDescription = "Flash", tint = if (flashOn) LunaColors.WarningYellow else Color.White) }
                    Surface(onClick = onTakePhoto, shape = CircleShape, color = Color.White, modifier = Modifier.size(48.dp)) {}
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
                node.children.forEach { RenderUiNode(it, lastPhoto, onToggleFlash, onTakePhoto, onRuntimeLog) }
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
