package com.luna.adie.model

enum class IdeLanguage(val label: String, val extension: String) {
    KOTLIN("Kotlin", "kt"),
    JAVA("Java", "java"),
    XML("XML", "xml"),
    HTML("HTML", "html");

    companion object {
        fun fromFileName(name: String): IdeLanguage {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { it.extension == ext } ?: KOTLIN
        }
    }
}

enum class BottomTab(val title: String) {
    EDITOR("Editor"),
    PREVIEW("Preview"),
    CONSOLE("Console"),
    INSTALL("Install")
}

enum class LogSeverity {
    INFO,
    WARNING,
    ERROR,
    SUCCESS
}

data class ConsoleEntry(
    val id: Long = System.nanoTime(),
    val severity: LogSeverity,
    val message: String,
    val line: Int? = null,
    val timestamp: String = ""
)

data class CodeDiagnostic(
    val line: Int,
    val message: String,
    val isError: Boolean = true
)

enum class BuildStage(val label: String) {
    IDLE("Ready to build"),
    BUILDING("Building..."),
    PACKAGING("Packaging APK..."),
    BUILD_SUCCESS("Build Success"),
    READY_TO_INSTALL("Ready to Install"),
    FAILED("Build Failed")
}

enum class AppLogoPreset(val label: String) {
    AUTO("Auto"),
    AI("AI"),
    MAP("Map"),
    CAMERA("Camera"),
    DEFAULT("Luna"),
    PHOTO("Photo")
}

sealed class PreviewResult {
    data object Empty : PreviewResult()
    data class HtmlPreview(val html: String) : PreviewResult()
    data class XmlPreview(val xml: String) : PreviewResult()
    data class NativeUiPreview(
        val appTitle: String,
        val nodes: List<UiNode>,
        val logs: List<String>
    ) : PreviewResult()
}

sealed class UiNode {
    data class TopBar(val title: String) : UiNode()
    data class TextBlock(val text: String, val isHeading: Boolean = false) : UiNode()
    data class ActionButton(val label: String, val isPrimary: Boolean = true) : UiNode()
    data class InputField(val hint: String, val initialValue: String = "") : UiNode()
    data class ToggleSwitch(val label: String, val checked: Boolean = false) : UiNode()
    data class CameraSkeleton(val title: String = "Camera Preview") : UiNode()
    data class CardGroup(val title: String, val children: List<UiNode>) : UiNode()
    data class RowGroup(val children: List<UiNode>) : UiNode()
    data class FabButton(val label: String) : UiNode()
    data class ListPreview(val items: List<String>) : UiNode()
}
