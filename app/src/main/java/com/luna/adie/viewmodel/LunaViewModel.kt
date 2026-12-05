package com.luna.adie.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luna.adie.engine.ApkBuilder
import com.luna.adie.engine.AppBrandingEngine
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
    var canUndo by mutableStateOf(false); private set
    var savedFiles by mutableStateOf<List<String>>(emptyList()); private set

    var appName by mutableStateOf("LunaCam"); private set
    var logoPreset by mutableStateOf(AppLogoPreset.AUTO); private set
    var customLogoBitmap by mutableStateOf<Bitmap?>(null); private set
    private var idSuffixCounter by mutableIntStateOf(0)
    private var userEditedAppName = false

    private val undoHistory = ArrayDeque<TextFieldValue>()
    private val projectsDir = File(application.filesDir, "projects").apply { mkdirs() }
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    init {
        refreshSavedFiles()
    }

    val isCodeEmpty: Boolean get() = codeField.text.isBlank()
    val hasErrors: Boolean get() = diagnostics.any { it.isError }
    val canInstall: Boolean get() = hasSuccessfulRun && !hasErrors && !isCodeEmpty

    val currentPackageId: String
        get() {
            val base = AppBrandingEngine.toPackageId(AppBrandingEngine.normalizeLunaName(appName))
            return if (idSuffixCounter == 0) base else "${base}_v$idSuffixCounter"
        }

    fun bumpUniquePackageId() { idSuffixCounter++ }

    fun currentLogoBitmap(): Bitmap =
        AppBrandingEngine.generateIconBitmap(logoPreset, codeField.text, fileName, customLogoBitmap)

    fun updateAppName(name: String) {
        appName = name
        userEditedAppName = true
        idSuffixCounter = 0
    }

    fun selectLogoPreset(preset: AppLogoPreset) {
        logoPreset = preset
        if (preset != AppLogoPreset.PHOTO) {
            userEditedAppName = false
            appName = AppBrandingEngine.suggestAppName(preset, codeField.text, fileName)
            idSuffixCounter = 0
        }
    }

    fun importCustomLogoPhoto(uri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.onSuccess { bmp ->
            if (bmp != null) {
                customLogoBitmap = bmp
                logoPreset = AppLogoPreset.PHOTO
                addLog(LogSeverity.SUCCESS, "Custom photo logo loaded.")
            }
        }
    }

    private fun refreshAutoBranding() {
        if (!userEditedAppName && logoPreset != AppLogoPreset.PHOTO) {
            appName = AppBrandingEngine.suggestAppName(logoPreset, codeField.text, fileName)
            idSuffixCounter = 0
        }
    }

    private fun pushUndoSnapshot(snapshot: TextFieldValue) {
        if (undoHistory.lastOrNull()?.text == snapshot.text) return
        if (undoHistory.size >= 40) undoHistory.removeFirst()
        undoHistory.addLast(snapshot)
        canUndo = undoHistory.isNotEmpty()
    }

    fun undo() {
        if (undoHistory.isEmpty()) return
        val previous = undoHistory.removeLast()
        canUndo = undoHistory.isNotEmpty()
        codeField = previous
        hasSuccessfulRun = false
        buildStage = BuildStage.IDLE
        diagnostics = CodeValidator.validate(previous.text, language)
        statusBanner = "Undid last change"
    }

    fun updateCode(newValue: TextFieldValue) {
        val changed = newValue.text != codeField.text
        if (changed) {
            pushUndoSnapshot(codeField)
            codeField = newValue
            hasSuccessfulRun = false
            buildStage = BuildStage.IDLE
            statusBanner = null
            diagnostics = CodeValidator.validate(newValue.text, language)
        } else {
            codeField = newValue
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
        refreshAutoBranding()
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
        pushUndoSnapshot(codeField)
        changeLanguage(detected)
        codeField = TextFieldValue(cleanCode, TextRange(0))
        diagnostics = CodeValidator.validate(cleanCode, detected)
        hasSuccessfulRun = false
        buildStage = BuildStage.IDLE
        refreshAutoBranding()
        addLog(LogSeverity.INFO, "Pasted ${cleanCode.lines().size} lines (${detected.label}) -> $appName.")
        statusBanner = "Pasted ${detected.label} • App: $appName"
    }

    fun clearCode() {
        if (codeField.text.isNotEmpty()) {
            pushUndoSnapshot(codeField)
        }
        codeField = TextFieldValue("")
        diagnostics = emptyList()
        hasSuccessfulRun = false
        previewResult = PreviewResult.Empty
        buildStage = BuildStage.IDLE
        statusBanner = "Editor cleared (tap Undo to restore)"
    }

    fun refreshSavedFiles() {
        savedFiles = projectsDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.name }
            ?: emptyList()
    }

    fun saveCurrentFile() {
        val file = File(projectsDir, fileName)
        file.writeText(codeField.text)
        refreshSavedFiles()
        addLog(LogSeverity.SUCCESS, "Saved $fileName (${file.length()} bytes)")
        statusBanner = "Saved $fileName"
    }

    fun openSavedFile(name: String) {
        val file = File(projectsDir, name)
        if (!file.exists()) {
            statusBanner = "File not found: $name"
            return
        }
        val text = file.readText()
        pushUndoSnapshot(codeField)
        fileName = name
        language = IdeLanguage.fromFileName(name)
        codeField = TextFieldValue(text, TextRange(0))
        diagnostics = CodeValidator.validate(text, language)
        hasSuccessfulRun = false
        previewResult = PreviewResult.Empty
        buildStage = BuildStage.IDLE
        userEditedAppName = false
        refreshAutoBranding()
        activeTab = BottomTab.EDITOR
        addLog(LogSeverity.INFO, "Opened $name (${text.lines().size} lines)")
        statusBanner = "Opened $name"
    }

    fun deleteSavedFile(name: String) {
        val file = File(projectsDir, name)
        if (file.exists() && file.delete()) {
            refreshSavedFiles()
            statusBanner = "Deleted $name"
        }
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
        if (codeField.text.isBlank()) {
            hasSuccessfulRun = false
            previewResult = PreviewResult.Empty
            addLog(LogSeverity.WARNING, "Editor is empty. Write or paste code before running.")
            statusBanner = "Editor is empty"
            return
        }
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
        refreshAutoBranding()
        addLog(LogSeverity.SUCCESS, "RUN succeeded ($fileName -> $appName) with 0 errors.")
        if (result is PreviewResult.NativeUiPreview) {
            result.logs.forEach { addLog(LogSeverity.INFO, it) }
        }
        activeTab = BottomTab.PREVIEW
    }

    fun buildAndInstall() {
        if (isCodeEmpty) {
            statusBanner = "Write or paste code first"
            return
        }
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
        val finalName = AppBrandingEngine.normalizeLunaName(appName)
        appName = finalName
        val packageId = currentPackageId
        val logo = currentLogoBitmap()

        viewModelScope.launch {
            val outcome = ApkBuilder.buildApk(
                context = ctx,
                fileName = fileName,
                appLabel = finalName,
                packageId = packageId,
                iconBitmap = logo,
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

    fun saveApkToFile() {
        if (isCodeEmpty) {
            statusBanner = "Write or paste code first"
            return
        }
        val foundErrors = CodeValidator.validate(codeField.text, language)
        diagnostics = foundErrors
        if (foundErrors.any { it.isError } || !hasSuccessfulRun) {
            statusBanner = "Fix error first"
            addLog(LogSeverity.ERROR, "Save APK blocked: Fix error first and press RUN.")
            return
        }
        val ctx = getApplication<Application>()
        val finalName = AppBrandingEngine.normalizeLunaName(appName)
        appName = finalName
        val packageId = currentPackageId
        val logo = currentLogoBitmap()

        viewModelScope.launch {
            val outcome = ApkBuilder.buildApk(
                context = ctx,
                fileName = fileName,
                appLabel = finalName,
                packageId = packageId,
                iconBitmap = logo,
                code = codeField.text,
                language = language,
                onStageChange = { buildStage = it },
                onLog = { addLog(LogSeverity.INFO, it) }
            )
            if (outcome.success && outcome.apkFile != null) {
                runCatching {
                    val savedMsg = ApkBuilder.saveBytesToDownloads(
                        context = ctx,
                        exportName = "${finalName}.apk",
                        mimeType = "application/vnd.android.package-archive",
                        bytes = outcome.apkFile.readBytes()
                    )
                    addLog(LogSeverity.SUCCESS, savedMsg)
                    statusBanner = savedMsg
                }.onFailure {
                    addLog(LogSeverity.ERROR, "Save failed: ${it.message}")
                    statusBanner = "Save failed: ${it.message}"
                }
            }
        }
    }

    fun saveSourceToDownloads() {
        if (isCodeEmpty) {
            statusBanner = "Write or paste code first"
            return
        }
        val foundErrors = CodeValidator.validate(codeField.text, language)
        diagnostics = foundErrors
        if (foundErrors.any { it.isError }) {
            statusBanner = "Fix error first"
            addLog(LogSeverity.ERROR, "Save blocked: Fix error first.")
            return
        }
        val ctx = getApplication<Application>()
        val finalName = AppBrandingEngine.normalizeLunaName(appName)
        val exportName = "${finalName}.${language.extension}"
        val mime = if (language == IdeLanguage.HTML) "text/html" else "text/plain"

        viewModelScope.launch {
            runCatching {
                val savedMsg = ApkBuilder.saveBytesToDownloads(
                    context = ctx,
                    exportName = exportName,
                    mimeType = mime,
                    bytes = codeField.text.toByteArray(Charsets.UTF_8)
                )
                addLog(LogSeverity.SUCCESS, savedMsg)
                statusBanner = savedMsg
            }.onFailure {
                addLog(LogSeverity.ERROR, "Save failed: ${it.message}")
                statusBanner = "Save failed: ${it.message}"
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
