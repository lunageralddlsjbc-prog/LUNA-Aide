package com.luna.adie.runner

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.*
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import kotlinx.coroutines.*
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.Properties

private interface GgufSession {
    suspend fun complete(prompt: String, systemPrompt: String): String
    suspend fun close()
}

class RunnerActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeSession: GgufSession? = null
    private var webViewRef: WebView? = null
    private var isModelReady = false

    companion object {
        private const val REQ_PICK_GGUF = 9001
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
                    addJavascriptInterface(GgufJsBridge(), "LunaGGUF")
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

    private fun autoLoadSavedModel() {
        val saved = File(filesDir, "models/active_model.gguf")
        if (saved.exists() && saved.length() > 10_000_000L) {
            loadModelFile(saved)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_GGUF && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            importModelFromUri(uri)
        }
    }

    private fun importModelFromUri(uri: Uri) {
        notifyJs("window.onModelStatus && window.onModelStatus('Importing .gguf model...', false)")
        scope.launch(Dispatchers.IO) {
            try {
                val modelsDir = File(filesDir, "models").apply { mkdirs() }
                val dest = File(modelsDir, "active_model.gguf")
                val totalSize = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
                var copied = 0L
                var lastPct = -1

                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            copied += read
                            if (totalSize > 0) {
                                val pct = ((copied * 100) / totalSize).toInt().coerceIn(0, 100)
                                if (pct != lastPct && pct % 5 == 0) {
                                    lastPct = pct
                                    notifyJs("window.onModelStatus && window.onModelStatus('Importing model: $pct%', false)")
                                }
                            }
                        }
                    }
                } ?: throw IllegalStateException("Cannot open selected file")

                loadModelFile(dest)
            } catch (e: Exception) {
                notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Import failed: ${e.message}")}, false)")
            }
        }
    }

    private fun loadModelFile(file: File) {
        notifyJs("window.onModelStatus && window.onModelStatus('Loading Qwen GGUF into RAM...', false)")
        scope.launch(Dispatchers.IO) {
            try {
                activeSession?.close()
                isModelReady = false
                val model = Llama.loadModel(
                    modelPath = file.absolutePath,
                    config = LlamaConfig(contextSize = 1024, threads = 4)
                )
                activeSession = object : GgufSession {
                    override suspend fun complete(prompt: String, systemPrompt: String): String {
                        val res = Llama.complete(model, prompt = prompt, systemPrompt = systemPrompt, maxTokens = 256)
                        return res.text
                    }
                    override suspend fun close() { Llama.releaseModel(model) }
                }
                isModelReady = true
                notifyJs("window.onModelStatus && window.onModelStatus('Model Loaded • Offline Ready!', true)")
            } catch (e: Exception) {
                isModelReady = false
                notifyJs("window.onModelStatus && window.onModelStatus(${JSONObject.quote("Load error: ${e.message}")}, false)")
            }
        }
    }

    private fun notifyJs(js: String) {
        webViewRef?.post { webViewRef?.evaluateJavascript(js, null) }
    }

    inner class GgufJsBridge {
        @JavascriptInterface fun isAvailable(): Boolean = true
        @JavascriptInterface fun isModelLoaded(): Boolean = isModelReady

        @JavascriptInterface
        fun pickModel() {
            runOnUiThread {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(intent, REQ_PICK_GGUF)
            }
        }

        @JavascriptInterface
        fun ask(prompt: String, systemPrompt: String) {
            val session = activeSession
            if (session == null || !isModelReady) {
                notifyJs("window.onNativeAiError && window.onNativeAiError('Tap Import .gguf Model File first.')")
                return
            }
            scope.launch(Dispatchers.IO) {
                try {
                    val reply = session.complete(prompt, systemPrompt)
                    notifyJs("window.onNativeAiReply && window.onNativeAiReply(${JSONObject.quote(reply)})")
                } catch (e: Exception) {
                    notifyJs("window.onNativeAiError && window.onNativeAiError(${JSONObject.quote(e.message ?: "Inference error")})")
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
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
