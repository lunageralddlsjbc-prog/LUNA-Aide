package com.luna.adie.engine

import com.luna.adie.model.CodeDiagnostic
import com.luna.adie.model.IdeLanguage
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

object CodeValidator {

    fun validate(code: String, language: IdeLanguage): List<CodeDiagnostic> {
        if (code.isBlank()) {
            return listOf(CodeDiagnostic(1, "Editor is empty. Paste or write code first."))
        }
        return when (language) {
            IdeLanguage.XML -> validateXml(code)
            IdeLanguage.HTML -> validateHtml(code)
            IdeLanguage.KOTLIN -> validateBracedLanguage(code, requireSemicolons = false)
            IdeLanguage.JAVA -> validateBracedLanguage(code, requireSemicolons = true)
        }
    }

    private fun validateXml(xml: String): List<CodeDiagnostic> {
        val errors = mutableListOf<CodeDiagnostic>()
        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var hasRoot = false
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) hasRoot = true
                event = parser.next()
            }
            if (!hasRoot) {
                errors.add(CodeDiagnostic(1, "No root XML layout tag found."))
            }
        } catch (e: XmlPullParserException) {
            val line = if (e.lineNumber > 0) e.lineNumber else 1
            errors.add(CodeDiagnostic(line, "XML Error: ${e.message?.substringBefore('\n') ?: "Malformed XML"}"))
        } catch (e: Exception) {
            errors.add(CodeDiagnostic(1, "XML Parse Error: ${e.message ?: "Invalid XML"}"))
        }
        return errors
    }

    private fun validateHtml(html: String): List<CodeDiagnostic> {
        val errors = mutableListOf<CodeDiagnostic>()
        val voidTags = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr", "!doctype"
        )
        val tagRegex = Regex("<(/?)([a-zA-Z!][a-zA-Z0-9-]*)[^>]*?(/?)>")
        val stack = ArrayDeque<Pair<String, Int>>()

        html.lines().forEachIndexed { index, rawLine ->
            val lineNum = index + 1
            val line = rawLine.replace(Regex("<!--.*?-->"), "")
            tagRegex.findAll(line).forEach { match ->
                val isClosing = match.groupValues[1] == "/"
                val tag = match.groupValues[2].lowercase()
                val isSelfClosing = match.groupValues[3] == "/"
                if (tag !in voidTags && !isSelfClosing) {
                    if (!isClosing) {
                        stack.addLast(tag to lineNum)
                    } else {
                        if (stack.isEmpty()) {
                            errors.add(CodeDiagnostic(lineNum, "Unexpected closing tag </$tag>"))
                        } else if (stack.last().first != tag) {
                            errors.add(
                                CodeDiagnostic(
                                    lineNum,
                                    "Mismatched closing tag </$tag>, expected </${stack.last().first}>"
                                )
                            )
                        } else {
                            stack.removeLast()
                        }
                    }
                }
            }
        }
        while (stack.isNotEmpty()) {
            val (tag, line) = stack.removeLast()
            errors.add(CodeDiagnostic(line, "Unclosed HTML tag <$tag>"))
        }
        return errors
    }

    private fun validateBracedLanguage(code: String, requireSemicolons: Boolean): List<CodeDiagnostic> {
        val errors = mutableListOf<CodeDiagnostic>()
        val stack = ArrayDeque<Pair<Char, Int>>()
        val matching = mapOf(')' to '(', '}' to '{', ']' to '[')

        var inBlockComment = false
        val lines = code.lines()

        lines.forEachIndexed { idx, line ->
            val lineNum = idx + 1
            var inString = false
            var stringChar = '"'
            var i = 0
            while (i < line.length) {
                val c = line[i]
                val next = line.getOrNull(i + 1)

                if (inBlockComment) {
                    if (c == '*' && next == '/') {
                        inBlockComment = false
                        i += 2
                        continue
                    }
                    i++
                    continue
                }

                if (!inString && c == '/' && next == '/') break
                if (!inString && c == '/' && next == '*') {
                    inBlockComment = true
                    i += 2
                    continue
                }

                if (inString) {
                    if (c == '\\') {
                        i += 2
                        continue
                    }
                    if (c == stringChar) inString = false
                    i++
                    continue
                }

                if (c == '"' || c == '\'') {
                    inString = true
                    stringChar = c
                    i++
                    continue
                }

                when (c) {
                    '(', '{', '[' -> stack.addLast(c to lineNum)
                    ')', '}', ']' -> {
                        val expected = matching[c]
                        if (stack.isEmpty() || stack.last().first != expected) {
                            errors.add(CodeDiagnostic(lineNum, "Unexpected '$c'"))
                        } else {
                            stack.removeLast()
                        }
                    }
                }
                i++
            }

            if (inString) {
                errors.add(CodeDiagnostic(lineNum, "Unclosed string literal"))
            }

            if (requireSemicolons) {
                val trimmed = line.substringBefore("//").trim()
                val looksLikeStatement = trimmed.isNotEmpty() &&
                    !trimmed.startsWith("@") &&
                    !trimmed.startsWith("*") &&
                    !trimmed.startsWith("/*") &&
                    !trimmed.endsWith("{") &&
                    !trimmed.endsWith("}") &&
                    !trimmed.endsWith(";") &&
                    !trimmed.endsWith(",") &&
                    !trimmed.endsWith("(") &&
                    !trimmed.startsWith("if") &&
                    !trimmed.startsWith("else") &&
                    !trimmed.startsWith("for") &&
                    !trimmed.startsWith("while") &&
                    !trimmed.contains("class ") &&
                    (trimmed.contains("=") || trimmed.startsWith("return ") ||
                        trimmed.startsWith("import ") || trimmed.startsWith("package ") ||
                        trimmed.endsWith(")"))
                if (looksLikeStatement) {
                    errors.add(CodeDiagnostic(lineNum, "Missing semicolon ';'"))
                }
            }
        }

        if (inBlockComment) {
            errors.add(CodeDiagnostic(lines.size, "Unclosed multi-line comment /* ... */"))
        }

        while (stack.isNotEmpty()) {
            val (ch, line) = stack.removeLast()
            errors.add(CodeDiagnostic(line, "Unclosed '$ch'"))
        }
        return errors
    }
}
