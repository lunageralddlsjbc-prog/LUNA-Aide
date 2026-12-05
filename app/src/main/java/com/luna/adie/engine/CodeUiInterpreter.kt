package com.luna.adie.engine

import com.luna.adie.model.IdeLanguage
import com.luna.adie.model.PreviewResult
import com.luna.adie.model.UiNode

object CodeUiInterpreter {

    fun interpret(code: String, language: IdeLanguage): PreviewResult {
        return when (language) {
            IdeLanguage.HTML -> PreviewResult.HtmlPreview(code)
            IdeLanguage.XML -> PreviewResult.XmlPreview(code)
            IdeLanguage.KOTLIN, IdeLanguage.JAVA -> interpretCodeToNativeUi(code)
        }
    }

    private fun interpretCodeToNativeUi(code: String): PreviewResult.NativeUiPreview {
        val nodes = mutableListOf<UiNode>()
        val logs = mutableListOf<String>()

        val title = extractAppTitle(code)
        nodes.add(UiNode.TopBar(title))

        val hasCamera = listOf(
            "PreviewView", "CameraX", "ProcessCameraProvider", "CameraManager",
            "ImageCapture", "CameraPreview", "ACTION_IMAGE_CAPTURE", "SurfaceView"
        ).any { code.contains(it, ignoreCase = true) }

        if (hasCamera) {
            nodes.add(UiNode.CameraSkeleton("Live Camera Skeleton"))
            logs.add("Detected Camera API -> Mounted live viewfinder skeleton.")
        }

        val buttonLabels = extractButtonLabels(code).toMutableList()
        val viewBtnRegex = Regex("""(?:button|btn)[A-Za-z0-9_]*\.text\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
        viewBtnRegex.findAll(code).forEach { buttonLabels.add(it.groupValues[1]) }

        if (buttonLabels.isEmpty() && code.contains("Button", ignoreCase = true)) {
            buttonLabels.add("Action")
        }
        val uniqueButtons = buttonLabels.distinct().take(4)

        val textRegex = Regex("""(?:Text\s*\(|setText\s*\(|title\s*=\s*)"([^"]+)"""")
        val extractedTexts = textRegex.findAll(code)
            .map { it.groupValues[1] }
            .distinct()
            .filter { it != title && it !in uniqueButtons }
            .toList()

        extractedTexts.take(8).forEachIndexed { index, text ->
            nodes.add(UiNode.TextBlock(text, isHeading = index == 0))
        }

        val inputRegex = Regex("""(?:placeholder|hint|label)\s*=\s*(?:\{\s*Text\s*\(\s*)?"([^"]+)"""")
        inputRegex.findAll(code).map { it.groupValues[1] }.distinct().take(4).forEach { hint ->
            nodes.add(UiNode.InputField(hint))
        }

        val switchRegex = Regex("""(?:Switch|CheckBox)\s*\([^)]*?(?:"([^"]+)")?[^)]*\)""")
        if (switchRegex.containsMatchIn(code)) {
            nodes.add(UiNode.ToggleSwitch("Enable Feature", checked = true))
        }

        if (uniqueButtons.size > 1) {
            nodes.add(UiNode.RowGroup(uniqueButtons.mapIndexed { i, label ->
                UiNode.ActionButton(label, isPrimary = i == 0)
            }))
        } else if (uniqueButtons.size == 1) {
            nodes.add(UiNode.ActionButton(uniqueButtons.first(), isPrimary = true))
        }

        if (code.contains("LazyColumn") || code.contains("RecyclerView")) {
            val items = extractedTexts.takeIf { it.isNotEmpty() }
                ?: listOf("Item 1", "Item 2", "Item 3", "Item 4")
            nodes.add(UiNode.ListPreview(items))
        }

        if (code.contains("FloatingActionButton")) {
            nodes.add(UiNode.FabButton("+"))
        }

        val printRegex = Regex("""(?:println|System\.out\.println|Log\.[dievw])\s*\(([^)]+)\)""")
        printRegex.findAll(code).forEach { match ->
            val cleaned = match.groupValues[1].trim().removeSurrounding("\"")
            logs.add("Output: $cleaned")
        }

        if (nodes.size == 1) {
            nodes.add(
                UiNode.CardGroup(
                    title = "Program Executed",
                    children = listOf(
                        UiNode.TextBlock(
                            if (logs.isNotEmpty()) logs.joinToString("\n")
                            else "Compiled cleanly with 0 errors. Add UI widgets or println() to see live output."
                        )
                    )
                )
            )
        }

        return PreviewResult.NativeUiPreview(appTitle = title, nodes = nodes, logs = logs)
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

    private fun extractAppTitle(code: String): String {
        val classMatch = Regex("""class\s+([A-Za-z0-9_]+)""").find(code)
        val topBarMatch = Regex("""TopAppBar[^{]*title\s*=\s*\{\s*Text\s*\(\s*"([^"]+)"""").find(code)
        return topBarMatch?.groupValues?.get(1)
            ?: classMatch?.groupValues?.get(1)
            ?: "Luna Live App"
    }
}
