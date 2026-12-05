package com.luna.adie.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

object XmlLayoutInflator {

    fun inflate(context: Context, xml: String, onLog: (String) -> Unit): View {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val stack = ArrayDeque<ViewGroup>()
        var rootView: View? = null
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfterLast('.')
                    val attrs = readAttributes(parser)
                    val view = createViewForTag(context, tag, attrs, onLog)
                    applyCommonAttributes(context, view, attrs)
                    if (rootView == null) rootView = view
                    else if (stack.isNotEmpty()) stack.last().addView(view)
                    if (view is ViewGroup) stack.addLast(view)
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfterLast('.')
                    if (stack.isNotEmpty() && isContainerTag(tag)) stack.removeLast()
                }
            }
            event = parser.next()
        }

        return rootView ?: TextView(context).apply {
            text = "Empty XML Layout"
            setTextColor(Color.WHITE)
            setPadding(32, 32, 32, 32)
        }
    }

    private fun isContainerTag(tag: String) = tag in setOf(
        "LinearLayout", "FrameLayout", "RelativeLayout", "ConstraintLayout",
        "ScrollView", "CardView", "MaterialCardView", "CoordinatorLayout"
    )

    private fun readAttributes(parser: XmlPullParser): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (i in 0 until parser.attributeCount) {
            map[parser.getAttributeName(i).substringAfterLast(':')] = parser.getAttributeValue(i)
        }
        return map
    }

    private fun createViewForTag(
        context: Context,
        tag: String,
        attrs: Map<String, String>,
        onLog: (String) -> Unit
    ): View {
        val text = attrs["text"] ?: ""
        return when (tag) {
            "LinearLayout" -> LinearLayout(context).apply {
                orientation = if (attrs["orientation"] == "horizontal") LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            }
            "FrameLayout", "ConstraintLayout", "RelativeLayout", "CoordinatorLayout" -> FrameLayout(context)
            "ScrollView" -> ScrollView(context)
            "TextView" -> TextView(context).apply {
                this.text = text.ifEmpty { "TextView" }
                setTextColor(parseColorOr(attrs["textColor"], Color.WHITE))
                textSize = parseSp(attrs["textSize"], 16f)
            }
            "Button", "MaterialButton", "FloatingActionButton" -> Button(context).apply {
                this.text = text.ifEmpty { if (tag == "FloatingActionButton") "+" else "Button" }
                setOnClickListener { onLog("XML Button clicked: ${this.text}") }
            }
            "EditText", "TextInputEditText" -> EditText(context).apply {
                hint = attrs["hint"] ?: "Enter text..."
                setText(text)
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
            }
            "CheckBox" -> CheckBox(context).apply {
                this.text = text.ifEmpty { "CheckBox" }
                setTextColor(Color.WHITE)
            }
            "Switch", "SwitchCompat", "SwitchMaterial" -> Switch(context).apply {
                this.text = text.ifEmpty { "Switch" }
                setTextColor(Color.WHITE)
            }
            "ProgressBar" -> ProgressBar(context)
            "SeekBar" -> SeekBar(context)
            "PreviewView", "SurfaceView", "TextureView" -> LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#11161D"))
                setPadding(32, 64, 32, 64)
                addView(TextView(context).apply {
                    this.text = "[ $tag • Camera Viewfinder ]"
                    setTextColor(Color.parseColor("#4EC9B0"))
                    typeface = Typeface.MONOSPACE
                    gravity = Gravity.CENTER
                })
                addView(Button(context).apply {
                    this.text = "Simulate Shutter"
                    setOnClickListener { onLog("Camera skeleton shutter triggered.") }
                })
            }
            "ImageView" -> ImageView(context).apply {
                setImageResource(android.R.drawable.ic_menu_gallery)
                setBackgroundColor(Color.parseColor("#2D2D30"))
                setPadding(24, 24, 24, 24)
            }
            else -> TextView(context).apply {
                this.text = "<$tag> $text".trim()
                setTextColor(Color.LTGRAY)
                setPadding(16, 16, 16, 16)
            }
        }
    }

    private fun applyCommonAttributes(context: Context, view: View, attrs: Map<String, String>) {
        val dp = context.resources.displayMetrics.density
        val width = parseDimen(attrs["layout_width"], dp, ViewGroup.LayoutParams.MATCH_PARENT)
        val height = parseDimen(attrs["layout_height"], dp, ViewGroup.LayoutParams.WRAP_CONTENT)
        view.layoutParams = LinearLayout.LayoutParams(width, height).apply {
            val margin = parsePx(attrs["layout_margin"], dp, 0)
            setMargins(margin, margin, margin, margin)
        }
        val padding = parsePx(attrs["padding"], dp, 12)
        view.setPadding(padding, padding, padding, padding)
        attrs["background"]?.let { runCatching { view.setBackgroundColor(Color.parseColor(it)) } }
    }

    private fun parseDimen(value: String?, dp: Float, defaultSize: Int): Int = when (value) {
        "match_parent", "fill_parent" -> ViewGroup.LayoutParams.MATCH_PARENT
        "wrap_content" -> ViewGroup.LayoutParams.WRAP_CONTENT
        null -> defaultSize
        else -> parsePx(value, dp, defaultSize)
    }

    private fun parsePx(value: String?, dp: Float, fallback: Int): Int {
        val numeric = value?.replace("dp", "")?.replace("px", "")?.toFloatOrNull() ?: return fallback
        return (numeric * dp).toInt()
    }

    private fun parseSp(value: String?, fallback: Float): Float =
        value?.replace("sp", "")?.replace("dp", "")?.toFloatOrNull() ?: fallback

    private fun parseColorOr(value: String?, fallback: Int): Int = try {
        if (value != null && value.startsWith("#")) Color.parseColor(value) else fallback
    } catch (_: Exception) { fallback }
}
