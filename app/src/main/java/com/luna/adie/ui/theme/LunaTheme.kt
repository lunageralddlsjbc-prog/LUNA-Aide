package com.luna.adie.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object LunaColors {
    val EditorBg = Color(0xFF1E1E1E)
    val PanelBg = Color(0xFF252526)
    val CardBg = Color(0xFF2D2D30)
    val Border = Color(0xFF3E3E42)
    val GutterText = Color(0xFF858585)
    val TextPrimary = Color(0xFFD4D4D4)
    val TextMuted = Color(0xFF9DA0A6)

    val AccentBlue = Color(0xFF007ACC)
    val RunGreen = Color(0xFF3FB950)
    val ErrorRed = Color(0xFFF44747)
    val WarningYellow = Color(0xFFCCA700)

    val SynKeyword = Color(0xFF569CD6)
    val SynControl = Color(0xFFC586C0)
    val SynType = Color(0xFF4EC9B0)
    val SynString = Color(0xFFCE9178)
    val SynNumber = Color(0xFFB5CEA8)
    val SynComment = Color(0xFF6A9955)
    val SynFunction = Color(0xFFDCDCAA)
    val SynAttribute = Color(0xFF9CDCFE)
}

private val LunaDarkScheme = darkColorScheme(
    primary = LunaColors.AccentBlue,
    secondary = LunaColors.RunGreen,
    background = LunaColors.EditorBg,
    surface = LunaColors.PanelBg,
    surfaceVariant = LunaColors.CardBg,
    onPrimary = Color.White,
    onBackground = LunaColors.TextPrimary,
    onSurface = LunaColors.TextPrimary,
    error = LunaColors.ErrorRed
)

@Composable
fun LunaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LunaDarkScheme,
        content = content
    )
}
