package com.luna.adie.runner

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.*
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Properties

class RunnerActivity : Activity() {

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
                    loadDataWithBaseURL("http://127.0.0.1:8080/", code, "text/html", "UTF-8", null)
                }
                setContentView(webView)
            }
            "XML" -> {
                val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#1E1E1E")) }
                scroll.addView(inflateXml(code))
                setContentView(scroll)
            }
            else -> setContentView(buildNativeCodeUi(fileName, code))
        }
    }

    private fun buildNativeCodeUi(fileName: String, code: String): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1E1E1E"))
        }

        val title = Regex("""TopAppBar[^{]*title\s*=\s*\{\s*Text\s*\(\s*"([^"]+)"""").find(code)?.groupValues?.get(1)
            ?: Regex("""class\s+([A-Za-z0-9_]+)""").find(code)?.groupValues?.get(1)
            ?: fileName.substringBeforeLast('.')

        root.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#252526"))
            setPadding(40, 48, 40, 36)
        })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 36)
        }

        val hasCamera = listOf("PreviewView", "CameraX", "CameraManager", "SurfaceView")
            .any { code.contains(it, ignoreCase = true) }
        if (hasCamera) {
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#0C1017"))
                setPadding(32, 90, 32, 90)
                addView(TextView(this@RunnerActivity).apply {
                    text = "[ Live Camera Skeleton ]"
                    setTextColor(Color.parseColor("#4EC9B0"))
                    typeface = Typeface.MONOSPACE
                    gravity = Gravity.CENTER
                })
                addView(Button(this@RunnerActivity).apply {
                    text = "Shutter"
                    setOnClickListener { Toast.makeText(this@RunnerActivity, "Photo captured!", Toast.LENGTH_SHORT).show() }
                })
            })
        }

        val buttonLabels = extractButtonLabels(code).distinct().take(4)

        Regex("""(?:Text\s*\(|setText\s*\(|title\s*=\s*)"([^"]+)"""").findAll(code)
            .map { it.groupValues[1] }.distinct()
            .filter { it != title && it !in buttonLabels }
            .take(8)
            .forEach { txt ->
                body.addView(TextView(this).apply {
                    text = txt
                    setTextColor(Color.parseColor("#D4D4D4"))
                    textSize = 15f
                    setPadding(0, 18, 0, 18)
                })
            }

        Regex("""(?:placeholder|hint|label)\s*=\s*(?:\{\s*Text\s*\(\s*)?"([^"]+)"""").findAll(code)
            .map { it.groupValues[1] }.distinct().take(4)
            .forEach { hintText ->
                body.addView(EditText(this).apply {
                    hint = hintText
                    setTextColor(Color.WHITE)
                    setHintTextColor(Color.GRAY)
                })
            }

        if (buttonLabels.isNotEmpty()) {
            val btnRow = LinearLayout(this).apply {
                orientation = if (buttonLabels.size > 1) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                setPadding(0, 16, 0, 16)
            }
            buttonLabels.forEachIndexed { idx, label ->
                btnRow.addView(Button(this).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor(if (idx == 0) "#007ACC" else "#2D2D30"))
                    setOnClickListener { Toast.makeText(this@RunnerActivity, "Clicked $label", Toast.LENGTH_SHORT).show() }
                }, LinearLayout.LayoutParams(
                    if (buttonLabels.size > 1) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    if (buttonLabels.size > 1) 1f else 0f
                ).apply { setMargins(8, 8, 8, 8) })
            }
            body.addView(btnRow)
        }

        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun extractButtonLabels(code: String): List<String> {
        val labels = mutableListOf<String>()
        val btnStartRegex = Regex("""\b(?:Button|OutlinedButton|TextButton)\s*\(""")
        val textRegex = Regex("""Text\s*\(\s*"([^"]+)"""")

        btnStartRegex.findAll(code).forEach { match ->
            var i = match.range.last
            var parenDepth = 1
            while (i + 1 < code.length && parenDepth > 0) {
                i++
                when (code[i]) {
                    '(' -> parenDepth++
                    ')' -> parenDepth--
                }
            }
            val bodyStart = code.indexOf('{', startIndex = i)
            if (bodyStart != -1) {
                var braceDepth = 1
                var j = bodyStart
                while (j + 1 < code.length && braceDepth > 0) {
                    j++
                    when (code[j]) {
                        '{' -> braceDepth++
                        '}' -> braceDepth--
                    }
                }
                val body = code.substring(bodyStart, (j + 1).coerceAtMost(code.length))
                textRegex.find(body)?.let { labels.add(it.groupValues[1]) }
            }
        }
        return labels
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
                val textAttr = (0 until parser.attributeCount)
                    .firstOrNull { parser.getAttributeName(it).endsWith("text") }
                    ?.let { parser.getAttributeValue(it) } ?: ""
                val v: View = when (tag) {
                    "LinearLayout" -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    "FrameLayout", "ConstraintLayout", "RelativeLayout" -> FrameLayout(this)
                    "Button", "MaterialButton" -> Button(this).apply { text = textAttr.ifEmpty { "Button" } }
                    "EditText" -> EditText(this).apply { hint = "Enter text"; setTextColor(Color.WHITE) }
                    "PreviewView", "SurfaceView" -> TextView(this).apply {
                        text = "[ Camera Viewfinder ]"; setTextColor(Color.parseColor("#4EC9B0")); setPadding(32, 80, 32, 80)
                    }
                    else -> TextView(this).apply { text = textAttr.ifEmpty { "<$tag>" }; setTextColor(Color.WHITE); setPadding(16, 16, 16, 16) }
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
