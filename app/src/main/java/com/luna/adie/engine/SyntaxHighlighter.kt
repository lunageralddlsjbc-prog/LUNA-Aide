package com.luna.adie.engine

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.luna.adie.model.IdeLanguage
import com.luna.adie.ui.theme.LunaColors

class CodeVisualTransformation(
    private val language: IdeLanguage
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(
            text = SyntaxHighlighter.highlight(text.text, language),
            offsetMapping = OffsetMapping.Identity
        )
    }
}

object SyntaxHighlighter {
    private val kotlinKeywords = setOf(
        "package", "import", "class", "interface", "object", "fun", "val", "var",
        "override", "private", "public", "internal", "protected", "open", "data",
        "sealed", "enum", "companion", "true", "false", "null", "this", "super", "in", "is", "as"
    )
    private val javaKeywords = setOf(
        "package", "import", "class", "interface", "enum", "public", "private",
        "protected", "static", "final", "void", "int", "boolean", "double", "float",
        "long", "new", "extends", "implements", "true", "false", "null", "this", "super"
    )
    private val controlKeywords = setOf(
        "if", "else", "for", "while", "do", "when", "switch", "case", "default",
        "return", "break", "continue", "try", "catch", "finally", "throw"
    )

    private val commentRegex = Regex("//.*|/\\*[\\s\\S]*?\\*/|<!--([\\s\\S]*?)-->")
    private val stringRegex = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
    private val numberRegex = Regex("\\b\\d+(\\.\\d+)?[fFL]?\\b")
    private val xmlTagRegex = Regex("</?\\s*[A-Za-z0-9:._-]+|/?>")
    private val xmlAttrRegex = Regex("\\b[A-Za-z0-9:_-]+(?==)")
    private val annotationRegex = Regex("@[A-Za-z_][A-Za-z0-9_]*")
    private val wordRegex = Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b")

    fun highlight(code: String, language: IdeLanguage): AnnotatedString {
        if (code.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            append(code)
            when (language) {
                IdeLanguage.KOTLIN, IdeLanguage.JAVA -> highlightCode(code, language)
                IdeLanguage.XML, IdeLanguage.HTML -> highlightMarkup(code)
            }
        }
    }

    private fun AnnotatedString.Builder.highlightCode(code: String, language: IdeLanguage) {
        val keywords = if (language == IdeLanguage.KOTLIN) kotlinKeywords else javaKeywords

        wordRegex.findAll(code).forEach { m ->
            val word = m.value
            val color = when {
                word in controlKeywords -> LunaColors.SynControl
                word in keywords -> LunaColors.SynKeyword
                word.first().isUpperCase() -> LunaColors.SynType
                m.range.last + 1 < code.length && code[m.range.last + 1] == '(' -> LunaColors.SynFunction
                else -> null
            }
            if (color != null) {
                addStyle(SpanStyle(color = color), m.range.first, m.range.last + 1)
            }
        }

        annotationRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynFunction), it.range.first, it.range.last + 1)
        }
        numberRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynNumber), it.range.first, it.range.last + 1)
        }
        stringRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynString), it.range.first, it.range.last + 1)
        }
        commentRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynComment), it.range.first, it.range.last + 1)
        }
    }

    private fun AnnotatedString.Builder.highlightMarkup(code: String) {
        xmlTagRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynKeyword), it.range.first, it.range.last + 1)
        }
        xmlAttrRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynAttribute), it.range.first, it.range.last + 1)
        }
        stringRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynString), it.range.first, it.range.last + 1)
        }
        commentRegex.findAll(code).forEach {
            addStyle(SpanStyle(color = LunaColors.SynComment), it.range.first, it.range.last + 1)
        }
    }
}
