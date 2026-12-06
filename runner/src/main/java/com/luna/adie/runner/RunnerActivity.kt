package com.luna.adie.runner

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.Locale
import java.util.Properties
import kotlin.math.max

private interface GgufSession {
    suspend fun complete(prompt: String, systemPrompt: String, maxTokens: Int): Pair<String, Float>
    suspend fun close()
}

class RunnerActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeSession: GgufSession? = null
    private var webViewRef: WebView? = null
    private var isModelReady = false
    private var loadedModelName = ""
    private var pendingNotif: Pair<String, String>? = null
    private var pendingWebPerm: PermissionRequest? = null
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    companion object {
        private const val REQ_PICK_GGUF = 9001
        private const val REQ_TAKE_PHOTO = 9002
        private const val REQ_VOICE = 9003
        private const val REQ_CAM_PERM = 9004
        private const val REQ_NOTIF_PERM = 9005
        private const val REQ_WEB_CAM_PERM = 9006
        private const val REQ_PICK_AI_PHOTO = 9007
        private const val REQ_PICK_CHAR_PNG = 9008
        private const val REQ_FILE_CHOOSER = 9009
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val meta = Properties().apply {
            runCatching { assets.open("luna_meta.properties").use { load(it) } }
        }
        val language = meta.getProperty("language", "KOTLIN")
        val fileName = meta.getProperty("fileName", "Luna App")
        val code = runCatching {
            assets.open("luna_code.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("")

        when (language) {
            "HTML" -> {
                val webView = WebView(this).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    addJavascriptInterface(GgufJsBridge(), "LunaGGUF")
                    addJavascriptInterface(DeviceJsBridge(), "LunaDevice")
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) {
                            runOnUiThread {
                                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) {
                                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                        request.grant(request.resources)
                                    } else {
                                        pendingWebPerm = request
                                        requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_WEB_CAM_PERM)
                                    }
                                } else request.grant(request.resources)
                            }
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            fileChooserCallback?.onReceiveValue(null)
                            fileChooserCallback = filePathCallback
                            val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                            }
                            return try {
                                startActivityForResult(intent, REQ_FILE_CHOOSER)
                                true
                            } catch (_: Exception) {
                                fileChooserCallback = null
                                false
                            }
                        }
                    }
                    loadDataWithBaseURL("http://127.0.0.1:8080/", code, "text/html", "UTF-8", null)
                }
                webViewRef = webView
                setContentView(webView)
                autoLoadSavedModel()
            }
            "XML" -> {
                val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#1E1E1E")) }
                scroll.addView(inflateXml(code))
                setContentView(scroll)
            }
            else -> setContentView(buildNativeCodeUi(fileName, code))
        }
    }

    private fun ensureTts(onReady: (() -> Unit)? = null) {
        if (tts != null && ttsReady) {
            onReady?.invoke()
            return
        }
        if (tts == null) {
            tts = TextToSpeech(this) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.language = Locale.US
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null && utteranceId.startsWith("wav:")) {
                                val outName = utteranceId.removePrefix("wav:")
                                val outFile = File(File(filesDir, "luna_storage"), outName)
                                val b64 = if (outFile.exists()) Base64.encodeToString(outFile.readBytes(), Base64.NO_WRAP) else ""
                                notifyJs("window.onTtsWavReady && window.onTtsWavReady(${JSONObject.quote(outName)}, ${JSONObject.quote("data:audio/wav;base64,$b64")})")
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            notifyJs("window.onTtsError && window.onTtsError('TTS synthesis failed')")
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            notifyJs("window.onTtsError && window.onTtsError('TTS error code: $errorCode')")
                        }
                    })
                    onReady?.invoke()
                } else {
                    notifyJs("window.onTtsError && window.onTtsError('TextToSpeech engine unavailable')")
                }
            }
        }
    }

    private fun autoLoadSavedModel() {
        val saved = File(filesDir, "models/active_model.gguf")
        val nameFile = File(filesDir, "models/model_name.txt")
        if (saved.exists() && saved.length() > 10_000_000L) {
            loadedModelName = if (nameFile.exists()) nameFile.readText().trim() else "Offline GGUF"
            loadModelFile(saved, loadedModelName)
        }
    }

    private fun getFileName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx != -1 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return "image.png"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE_CHOOSER) {
            val results = if (resultCode == RESULT_OK) {
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            } else null
            fileChooserCallback?.onReceiveValue(results)
            fileChooserCallback = null
            return
        }
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_PICK_GGUF -> data?.data?.let { importModelFromUri(it) }
            REQ_PICK_AI_PHOTO -> data?.data?.let { uri ->
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.onSuccess { bmp ->
                        if (bmp != null) processBitmapForAi(bmp)
                    }
                }
            }
            REQ_PICK_CHAR_PNG -> data?.data?.let { uri ->
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        if (bmp != null) processPngCharacter(bmp, getFileName(uri))
                        else notifyJs("window.onCharacterPngError && window.onCharacterPngError('Could not decode image')")
                    }.onFailure {
                        notifyJs("window.onCharacterPngError && window.onCharacterPngError(${JSONObject.quote(it.message ?: "Import failed")})")
                    }
                }
            }
            REQ_TAKE_PHOTO -> {
                @Suppress("DEPRECATION")
                val bmp = data?.extras?.get("data") as? Bitmap ?: return
                processBitmapForAi(bmp)
            }
            REQ_VOICE -> {
                val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
                if (spoken.isNotEmpty()) notifyJs("window.onVoiceResult && window.onVoiceResult(${JSONObject.quote(spoken)})")
            }
        }
    }

    private fun processPngCharacter(bmp: Bitmap, originalName: String) {
        val maxSide = max(bmp.width, bmp.height)
        val scaled = if (maxSide > 768) {
            val ratio = 768f / maxSide
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bmp

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val dataUrl = "data:image/png;base64,$b64"
        notifyJs("window.onCharacterPngPicked && window.onCharacterPngPicked(${JSONObject.quote(originalName)}, ${JSONObject.quote(dataUrl)})")
    }

    private fun processBitmapForAi(bmp: Bitmap) {
        val maxSide = max(bmp.width, bmp.height)
        val scaled = if (maxSide > 1024) {
            val ratio = 1024f / maxSide
            Bitmap.createScaledBitmap(bmp, (bmp.width * ratio).toInt().coerceAtLeast(1), (bmp.height * ratio).toInt().coerceAtLeast(1), true)
        } else bmp

        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        val dataUrl = "data:image/jpeg;base64,$b64"

        notifyJs("window.onCameraPhoto && window.onCameraPhoto(${JSONObject.quote(dataUrl)})")

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = InputImage.fromBitmap(scaled, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val ocr = visionText.text.trim()
                notifyJs("window.onAiPhotoPicked && window.onAiPhotoPicked(${JSONObject.quote(dataUrl)}, ${JSONObject.quote(b64)}, ${JSONObject.quote(ocr)})")
            }
            .addOnFailureListener {
                notifyJs("window.onAiPhotoPicked && window.onAiPhotoPicked(${JSONObject.quote(dataUrl)}, ${JSONObject.quote(b64)}, '')")
            }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_CAM_PERM -> if (granted) startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_TAKE_PHOTO)
            REQ_NOTIF_PERM -> if (granted) {
                pendingNotif?.let { showRealNotification(it.first, it.second) }
                pendingNotif = null
            }
            REQ_WEB_CAM_PERM -> {
                val req = pendingWebPerm; pendingWebPerm = null
                if (req != null) { if (granted) req.grant(req.resources) else req.deny() }
            }
        }
    }

    private fun showRealNotification(title: String, msg: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("luna_alerts", "Luna Alerts", NotificationManager.IMPORTANCE_HIGH))
        val n = Notification.Builder(this, "luna_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(msg).setAutoCancel(true).build()
        nm.notify(System.currentTimeMillis().toInt(), n)
    }

    private fun importModelFromUri(uri: Uri) {
        val pickedName = getFileName(uri)
        notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Importing $pickedName...")}, false)")
        scope.launch(Dispatchers.IO) {
            try {
                val modelsDir = File(filesDir, "models").apply { mkdirs() }
                val dest = File(modelsDir, "active_model.gguf")
                File(modelsDir, "model_name.txt").writeText(pickedName)
                val totalSize = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                var copied = 0L; var lastPct = -1
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val r = input.read(buf); if (r <= 0) break
                            output.write(buf, 0, r); copied += r
                            if (totalSize > 0) {
                                val pct = ((copied * 100) / totalSize).toInt().coerceIn(0, 100)
                                if (pct != lastPct && pct % 5 == 0) {
                                    lastPct = pct
                                    notifyJs("window.onModelStatus && window.onModelStatus('Importing $pickedName: $pct%', false)")
                                }
                            }
                        }
                    }
                } ?: throw IllegalStateException("Cannot open file")
                loadModelFile(dest, pickedName)
            } catch (e: Exception) {
                notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Import failed: ${e.message}")}, false)")
            }
        }
    }

    private fun loadModelFile(file: File, displayName: String) {
        notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Loading $displayName...")}, false)")
        scope.launch(Dispatchers.IO) {
            try {
                activeSession?.close(); isModelReady = false
                val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val model = Llama.loadModel(
                    modelPath = file.absolutePath,
                    config = LlamaConfig(contextSize = 2048, threads = cpuThreads)
                )
                activeSession = object : GgufSession {
                    override suspend fun complete(prompt: String, systemPrompt: String, maxTokens: Int): Pair<String, Float> {
                        val res = Llama.complete(model, prompt = prompt, systemPrompt = systemPrompt, maxTokens = maxTokens)
                        return res.text to res.tokensPerSecond
                    }
                    override suspend fun close() { Llama.releaseModel(model) }
                }
                loadedModelName = displayName
                isModelReady = true
                notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Ready • $displayName")}, true)")
            } catch (e: Exception) {
                isModelReady = false
                notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Load error: ${e.message}")}, false)")
            }
        }
    }

    private fun notifyJs(js: String) { webViewRef?.post { webViewRef?.evaluateJavascript(js, null) } }

    inner class GgufJsBridge {
        @JavascriptInterface fun isAvailable(): Boolean = true
        @JavascriptInterface fun isModelLoaded(): Boolean = isModelReady
        @JavascriptInterface fun getModelName(): String = loadedModelName

        @JavascriptInterface fun pickModel() {
            runOnUiThread {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                }, REQ_PICK_GGUF)
            }
        }

        @JavascriptInterface fun ask(prompt: String, systemPrompt: String) = askWithLimit(prompt, systemPrompt, 256)

        @JavascriptInterface fun askWithLimit(prompt: String, systemPrompt: String, maxTokens: Int) {
            val session = activeSession ?: return notifyJs("window.onNativeAiError && window.onNativeAiError('Tap Import .gguf Model first.')")
            if (!isModelReady) return notifyJs("window.onNativeAiError && window.onNativeAiError('Model is still loading...')")
            scope.launch(Dispatchers.IO) {
                try {
                    val startMs = System.currentTimeMillis()
                    val (reply, tps) = session.complete(prompt, systemPrompt, maxTokens.coerceIn(16, 1024))
                    val sec = (System.currentTimeMillis() - startMs) / 1000.0
                    notifyJs("window.onNativeAiReply && window.onNativeAiReply(${JSONObject.quote(reply)}, $tps, $sec)")
                } catch (e: Exception) {
                    notifyJs("window.onNativeAiError && window.onNativeAiError(${JSONObject.quote(e.message ?: "Inference error")})")
                }
            }
        }
    }

    inner class DeviceJsBridge {
        @JavascriptInterface fun pickCharacterPng() {
            runOnUiThread {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                }, REQ_PICK_CHAR_PNG)
            }
        }
        @JavascriptInterface fun pickPhotoForAi() {
            runOnUiThread {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                }, REQ_PICK_AI_PHOTO)
            }
        }
        @JavascriptInterface fun takePhoto() {
            runOnUiThread {
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_TAKE_PHOTO)
                } else requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM_PERM)
            }
        }
        @JavascriptInterface fun speakText(text: String, pitch: Float, rate: Float) {
            runOnUiThread {
                ensureTts {
                    tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
                    tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "speak_${System.currentTimeMillis()}")
                }
            }
        }
        @JavascriptInterface fun stopSpeaking() {
            runOnUiThread { tts?.stop() }
        }
        @JavascriptInterface fun ttsToWav(text: String, outName: String, pitch: Float, rate: Float) {
            runOnUiThread {
                val safeName = File(outName).name.ifEmpty { "voice_${System.currentTimeMillis()}.wav" }
                    .let { if (it.endsWith(".wav", ignoreCase = true)) it else "$it.wav" }
                val dir = File(filesDir, "luna_storage").apply { mkdirs() }
                val outFile = File(dir, safeName)
                ensureTts {
                    tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
                    tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
                    tts?.synthesizeToFile(text, null, outFile, "wav:$safeName")
                }
            }
        }
        @JavascriptInterface fun saveMediaToDownloads(base64OrDataUrl: String, fileName: String, mimeType: String): String {
            return try {
                val b64 = if (base64OrDataUrl.contains("base64,")) base64OrDataUrl.substringAfter("base64,") else base64OrDataUrl
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                if (bytes.isEmpty()) return "Save error: Video data was empty (0 bytes)"
                val safeName = File(fileName).name.ifEmpty { "anime_${System.currentTimeMillis()}.webm" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val isMp4 = mimeType.contains("mp4", ignoreCase = true) || safeName.endsWith(".mp4", ignoreCase = true)
                    val collection = if (isMp4) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    val relPath = if (isMp4) "Movies/AnimeforgeAI" else "Download/AnimeforgeAI"
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(collection, values)
                    if (uri != null) {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        contentResolver.update(uri, values, null, null)
                        return "Saved to $relPath/$safeName (${bytes.size / 1024} KB)"
                    }
                }
                val dir = File(filesDir, "luna_storage").apply { mkdirs() }
                File(dir, safeName).writeBytes(bytes)
                "Saved internally: $safeName (${bytes.size / 1024} KB)"
            } catch (e: Exception) { "Save error: ${e.message}" }
        }
        @JavascriptInterface fun savePhoto(dataUrl: String): String {
            return try {
                val b64 = dataUrl.substringAfter("base64,", "")
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val name = "LunaCam_${System.currentTimeMillis()}.jpg"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LunaCam")
                    }
                    val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        return "Saved to Gallery: Pictures/LunaCam/$name"
                    }
                }
                val dir = File(filesDir, "luna_storage").apply { mkdirs() }
                File(dir, name).writeBytes(bytes); "Saved: $name"
            } catch (e: Exception) { "Save error: ${e.message}" }
        }
        @JavascriptInterface fun setFlash(on: Boolean): Boolean = try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id != null) { cm.setTorchMode(id, on); true } else false
        } catch (_: Exception) { false }
        @JavascriptInterface fun startVoice() {
            runOnUiThread {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                }
                runCatching { startActivityForResult(intent, REQ_VOICE) }
            }
        }
        @JavascriptInterface fun vibrate(ms: Long) {
            val dur = ms.coerceIn(20L, 1000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    .vibrate(VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
                    .vibrate(VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        @JavascriptInterface fun notify(title: String, msg: String) {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    pendingNotif = title to msg
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF_PERM)
                } else showRealNotification(title, msg)
            }
        }
        @JavascriptInterface fun saveFile(name: String, body: String): String {
            val dir = File(filesDir, "luna_storage").apply { mkdirs() }
            val safe = File(name).name.ifEmpty { "note.txt" }
            File(dir, safe).writeText(body); return safe
        }
        @JavascriptInterface fun readFile(name: String): String {
            val f = File(File(filesDir, "luna_storage"), File(name).name)
            return if (f.exists()) f.readText() else ""
        }
        @JavascriptInterface fun listFiles(): String {
            val dir = File(filesDir, "luna_storage").apply { mkdirs() }
            return JSONArray().apply { dir.listFiles()?.forEach { put(it.name) } }.toString()
        }
        @JavascriptInterface fun deviceInfo(): String {
            val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            return JSONObject().apply {
                put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("android", Build.VERSION.RELEASE)
                put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                put("freeRamMb", mem.availMem / (1024 * 1024))
                put("totalRamMb", mem.totalMem / (1024 * 1024))
            }.toString()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        tts?.stop()
        tts?.shutdown()
        val sessionToClose = activeSession
        activeSession = null
        CoroutineScope(Dispatchers.IO).launch { runCatching { sessionToClose?.close() } }
        scope.cancel()
    }

    private fun buildNativeCodeUi(fileName: String, code: String): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#1E1E1E")) }
        val title = Regex("""TopAppBar[^{]*title\s*=\s*\{\s*Text\s*\(\s*"([^"]+)"""").find(code)?.groupValues?.get(1)
            ?: fileName.substringBeforeLast('.')
        root.addView(TextView(this).apply {
            text = title; setTextColor(Color.WHITE); textSize = 18f; setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#252526")); setPadding(40, 48, 40, 36)
        })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 24, 36, 36) }
        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun inflateXml(xml: String): View {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser().apply { setInput(StringReader(xml)) }
        val stack = ArrayDeque<ViewGroup>()
        var root: View? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val tag = parser.name.substringAfterLast('.')
                val v: View = when (tag) {
                    "LinearLayout" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    "FrameLayout", "ConstraintLayout", "RelativeLayout" -> FrameLayout(this)
                    else -> TextView(this).apply { text = "<$tag>"; setTextColor(Color.WHITE); setPadding(16, 16, 16, 16) }
                }
                if (root == null) root = v else stack.lastOrNull()?.addView(v)
                if (v is ViewGroup) stack.addLast(v)
            } else if (event == XmlPullParser.END_TAG && stack.isNotEmpty()) {
                val tag = parser.name.substringAfterLast('.')
                if (tag in setOf("LinearLayout", "FrameLayout", "ConstraintLayout", "RelativeLayout")) stack.removeLast()
            }
            event = parser.next()
        }
        return root ?: TextView(this).apply { text = "Empty XML"; setTextColor(Color.WHITE) }
    }
}
