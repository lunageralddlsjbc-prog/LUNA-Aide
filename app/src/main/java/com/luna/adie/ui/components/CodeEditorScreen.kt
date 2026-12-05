package com.luna.adie.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.adie.engine.SyntaxHighlighter
import com.luna.adie.model.CodeDiagnostic
import com.luna.adie.model.IdeLanguage
import com.luna.adie.ui.theme.LunaColors

private class CachedSyntaxTransformation(
    private val language: IdeLanguage
) : VisualTransformation {
    private var lastText: String? = null
    private var lastTransformed: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val cached = lastTransformed
        if (raw == lastText && cached != null) return cached

        val highlighted = if (raw.length <= 40_000) {
            SyntaxHighlighter.highlight(raw, language)
        } else {
            buildAnnotatedString {
                append(SyntaxHighlighter.highlight(raw.take(40_000), language))
                append(raw.substring(40_000))
            }
        }
        return TransformedText(highlighted, OffsetMapping.Identity).also {
            lastText = raw
            lastTransformed = it
        }
    }
}

@Composable
fun CodeEditorScreen(
    codeField: TextFieldValue,
    language: IdeLanguage,
    diagnostics: List<CodeDiagnostic>,
    onCodeChange: (TextFieldValue) -> Unit,
    onJumpToLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val visualTransformation = remember(language) { CachedSyntaxTransformation(language) }

    var wordWrap by remember { mutableStateOf(true) }
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    val lineCount = remember(codeField.text) {
        maxOf(1, codeField.text.count { it == '\n' } + 1)
    }
    val errorLines = remember(diagnostics) {
        diagnostics.filter { it.isError }.map { it.line }.toSet()
    }

    // Build all line numbers in ONE lightweight AnnotatedString (aligned even with Word Wrap ON)
    val gutterAnnotated = remember(codeField.text, textLayoutResult, errorLines, wordWrap) {
        val text = codeField.text
        val lr = textLayoutResult
        buildAnnotatedString {
            if (wordWrap && lr != null && lr.layoutInput.text.text == text && lr.lineCount > 0) {
                val visualCount = lr.lineCount
                val visualToLogical = IntArray(visualCount)
                var logical = 1
                visualToLogical[lr.getLineForOffset(0).coerceIn(0, visualCount - 1)] = 1
                for (i in text.indices) {
                    if (text[i] == '\n') {
                        logical++
                        val vLine = lr.getLineForOffset((i + 1).coerceAtMost(text.length))
                            .coerceIn(0, visualCount - 1)
                        if (visualToLogical[vLine] == 0) {
                            visualToLogical[vLine] = logical
                        }
                    }
                }
                for (v in 0 until visualCount) {
                    val num = visualToLogical[v]
                    if (num > 0) {
                        if (num in errorLines) {
                            withStyle(SpanStyle(color = LunaColors.ErrorRed, fontWeight = FontWeight.Bold)) {
                                append(num.toString())
                            }
                        } else {
                            append(num.toString())
                        }
                    }
                    if (v < visualCount - 1) append('\n')
                }
            } else {
                for (line in 1..lineCount) {
                    if (line in errorLines) {
                        withStyle(SpanStyle(color = LunaColors.ErrorRed, fontWeight = FontWeight.Bold)) {
                            append(line.toString())
                        }
                    } else {
                        append(line.toString())
                    }
                    if (line < lineCount) append('\n')
                }
            }
        }
    }

    val editorTextStyle = TextStyle(
        color = LunaColors.TextPrimary,
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        lineHeight = 20.sp
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LunaColors.EditorBg)
    ) {
        // Compact Editor Status Bar (Lines count + 1-tap Word Wrap toggle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(LunaColors.CardBg)
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Lines: $lineCount  •  ${codeField.text.length} chars",
                color = LunaColors.TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (wordWrap) "Wrap: ON" else "Wrap: OFF",
                color = if (wordWrap) LunaColors.RunGreen else LunaColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(LunaColors.PanelBg, RoundedCornerShape(6.dp))
                    .clickable { wordWrap = !wordWrap }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }

        // Scrollable Gutter + Code Area
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(verticalScroll)
        ) {
            Box(
                modifier = Modifier
                    .widthIn(min = 38.dp)
                    .background(LunaColors.PanelBg)
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.TopEnd
            ) {
                Text(
                    text = gutterAnnotated,
                    style = editorTextStyle.copy(
                        color = LunaColors.GutterText,
                        textAlign = TextAlign.End
                    )
                )
            }

            val codeModifier = Modifier
                .weight(1f)
                .let { if (!wordWrap) it.horizontalScroll(horizontalScroll) else it }
                .padding(start = 10.dp, end = 16.dp, top = 12.dp, bottom = 96.dp)

            BasicTextField(
                value = codeField,
                onValueChange = onCodeChange,
                textStyle = editorTextStyle,
                cursorBrush = SolidColor(LunaColors.AccentBlue),
                visualTransformation = visualTransformation,
                onTextLayout = { textLayoutResult = it },
                modifier = codeModifier,
                decorationBox = { innerTextField ->
                    if (codeField.text.isEmpty()) {
                        Text(
                            text = "Paste Kotlin, Java, XML, or HTML code here...",
                            style = editorTextStyle.copy(color = LunaColors.GutterText)
                        )
                    }
                    innerTextField()
                }
            )
        }

        // Red Error Bar at bottom
        val firstError = diagnostics.firstOrNull { it.isError }
        if (firstError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LunaColors.ErrorRed.copy(alpha = 0.18f))
                    .clickable { onJumpToLine(firstError.line) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Error,
                    contentDescription = "Error",
                    tint = LunaColors.ErrorRed,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Line ${firstError.line}: ${firstError.message}",
                    color = Color(0xFFFF8A8A),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (diagnostics.size > 1) {
                    Text(
                        text = "+${diagnostics.size - 1} more",
                        color = LunaColors.ErrorRed,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .background(LunaColors.CardBg, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
