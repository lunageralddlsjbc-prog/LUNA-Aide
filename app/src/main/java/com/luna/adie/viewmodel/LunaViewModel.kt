package com.luna.adie.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luna.adie.engine.ApkBuilder
import com.luna.adie.engine.CodeUiInterpreter
import com.luna.adie.engine.CodeValidator
import com.luna.adie.model.*
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LunaViewModel(application: Application) : AndroidViewModel(application) {

    var fileName by mutableStateOf("MainActivity.kt"); private set
    var language by mutableStateOf(IdeLanguage.KOTLIN); private set
    var codeField by mutableStateOf(TextFieldValue(DEFAULT_SAMPLE_KOTLIN)); private set
    var activeTab by mutableStateOf(BottomTab.EDITOR); private set
    var diagnostics by mutableStateOf<List<CodeDiagnostic>>(emptyList()); private set
    var consoleEntries by mutableStateOf<List<ConsoleEntry>>(emptyList()); private set
    var previewResult by mutableStateOf<PreviewResult>(PreviewResult.Empty); private set
    var hasSuccessfulRun by mutableStateOf(false); private set
    var buildStage by mutableStateOf(BuildStage.IDLE); private set
    var statusBanner by mutableStateOf<String?>(null); private set

    private val projectsDir = File(application.filesDir, "projects").apply { mkdirs() }
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    val hasErrors: Boolean get() = diagnostics.any { it.isError }
    val canInstall: Boolean get() = hasSuccessfulRun && !hasErrors

    fun updateCode(newValue: TextFieldValue) {
        val changed = newValue.text != codeField.text
        codeField = newValue
        if (changed) {
            hasSuccessfulRun = false
            buildStage = BuildStage.IDLE
            statusBanner = null
            diagnostics = CodeValidator.validate(newValue.text, language)
        }
    }

    fun selectTab(tab: BottomTab) { activeTab = tab }

    fun changeLanguage(newLang: IdeLanguage) {
        language = newLang
        fileName = "${fileName.substringBeforeLast('.')}.${newLang.extension}"
        hasSuccessfulRun = false
        diagnostics = CodeValidator.validate(codeField.text, language)
    }

    fun updateFileName(name: String) {
        val clean = name.trim().ifEmpty { "Untitled.${language.extension}" }
        fileName = clean
        language = IdeLanguage.fromFileName(clean)
        diagnostics = CodeValidator.validate(codeField.text, language)
    }

    fun pasteFromAi(rawClipboard: String) {
        val trimmed = rawClipboard.trim()
        if (trimmed.isEmpty()) {
            statusBanner = "Clipboard is empty"
            return
        }
        val fenceRegex = Regex("^```([a-zA-Z]*)\\s*\\n([\\s\\S]*?)\\n```$")
        val match = fenceRegex.find(trimmed)
        val cleanCode = match?.groupValues?.get(2)?.trim() ?: trimmed
        val hint = match?.groupValues?.get(1)?.lowercase()

        val detected = when {
            hint == "kotlin" || hint == "kt" -> IdeLanguage.KOTLIN
            hint == "java" -> IdeLanguage.JAVA
            hint == "xml" -> IdeLanguage.XML
            hint == "html" -> IdeLanguage.HTML
            cleanCode.contains("<html", true) || cleanCode.contains("<!DOCTYPE", true) -> IdeLanguage.HTML
            cleanCode.trimStart().startsWith("<") -> IdeLanguage.XML
            cleanCode.contains("fun ") || cleanCode.contains("val ") || cleanCode.contains("@Composable") -> IdeLanguage.KOTLIN
            cleanCode.contains("public class ") || cleanCode.contains("System.out.println") -> IdeLanguage.JAVA
            else -> language
        }
        changeLanguage(detected)
        codeField = TextFieldValue(cleanCode, TextRange(0))
        diagnostics = CodeValidator.validate(cleanCode, detected)
        hasSuccessfulRun = false
        buildStage = BuildStage.IDLE
        addLog(LogSeverity.INFO, "Pasted ${cleanCode.lines().size} lines (${detected.label}).")
        statusBanner = "Pasted & detected ${detected.label}"
    }

    fun clearCode() {
        codeField = TextFieldValue("")
        diagnostics = emptyList()
        hasSuccessfulRun = false
        previewResult = PreviewResult.Empty
        buildStage = BuildStage.IDLE
        statusBanner = "Editor cleared"
    }

    fun saveCurrentFile() {
        val file = File(projectsDir, fileName)
        file.writeText(codeField.text)
        addLog(LogSeverity.SUCCESS, "Saved $fileName (${file.length()} bytes)")
        statusBanner = "Saved $fileName"
    }

    fun jumpToLine(lineNumber: Int) {
        val lines = codeField.text.lines()
        val safeLine = (lineNumber - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        var offset = 0
        for (i in 0 until safeLine) offset += lines[i].length + 1
        codeField = codeField.copy(selection = TextRange(offset.coerceAtMost(codeField.text.length)))
        activeTab = BottomTab.EDITOR
    }

    fun runCode() {
        val foundErrors = CodeValidator.validate(codeField.text, language)
        diagnostics = foundErrors
        if (foundErrors.any { it.isError }) {
            hasSuccessfulRun = false
            foundErrors.forEach { addLog(LogSeverity.ERROR, it.message, it.line) }
            statusBanner = "Error on line ${foundErrors.first().line}: Fix error first"
            return
        }
        val result = CodeUiInterpreter.interpret(codeField.text, language)
        previewResult = result
        hasSuccessfulRun = true
        addLog(LogSeverity.SUCCESS, "RUN succeeded ($fileName) with 0 errors.")
        if (result is PreviewResult.NativeUiPreview) {
            result.logs.forEach { addLog(LogSeverity.INFO, it) }
        }
        activeTab = BottomTab.PREVIEW
    }

    fun buildAndInstall() {
        val foundErrors = CodeValidator.validate(codeField.text, language)
        diagnostics = foundErrors
        if (foundErrors.any { it.isError } || !hasSuccessfulRun) {
            statusBanner = "Fix error first"
            addLog(LogSeverity.ERROR, "Install blocked: Fix error first and press RUN.")
            return
        }
        val ctx = getApplication<Application>()
        if (!ApkBuilder.canRequestPackageInstalls(ctx)) {
            addLog(LogSeverity.WARNING, "Permission REQUEST_INSTALL_PACKAGES required.")
            ctx.startActivity(ApkBuilder.requestInstallPermissionIntent(ctx))
            return
        }
        viewModelScope.launch {
            val outcome = ApkBuilder.buildApk(
                context = ctx,
                appName = fileName,
                code = codeField.text,
                language = language,
                onStageChange = { buildStage = it },
                onLog = { addLog(LogSeverity.INFO, it) }
            )
            if (outcome.success && outcome.apkFile != null) {
                addLog(LogSeverity.SUCCESS, outcome.message)
                ApkBuilder.launchAndroidInstallPopup(ctx, outcome.apkFile)
            } else {
                addLog(LogSeverity.ERROR, outcome.message)
                statusBanner = outcome.message
            }
        }
    }

    fun addLog(severity: LogSeverity, message: String, line: Int? = null) {
        val entry = ConsoleEntry(severity = severity, message = message, line = line, timestamp = timeFormat.format(Date()))
        consoleEntries = (listOf(entry) + consoleEntries).take(150)
    }

    fun clearConsole() { consoleEntries = emptyList() }
    fun dismissBanner() { statusBanner = null }

    companion object {
        private val DEFAULT_SAMPLE_KOTLIN = """
            @Composable
            fun CameraSampleApp() {
                Scaffold(
                    topBar = { TopAppBar(title = { Text("Luna Camera") }) }
                ) {
                    Column {
                        PreviewView()
                        Text("Ready to capture photo")
                        Row {
                            Button(onClick = { println("Photo captured!") }) {
                                Text("Capture")
                            }
                            Button(onClick = { println("Switched lens") }) {
                                Text("Flip")
                            }
                        }
                    }
                }
            }
        """.trimIndent()
    }
}
