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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luna.adie.engine.CodeVisualTransformation
import com.luna.adie.model.CodeDiagnostic
import com.luna.adie.model.IdeLanguage
import com.luna.adie.ui.theme.LunaColors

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
    val visualTransformation = remember(language) { CodeVisualTransformation(language) }
    val lineCount = remember(codeField.text) { maxOf(1, codeField.text.count { it == '\n' } + 1) }
    val errorLines = remember(diagnostics) { diagnostics.filter { it.isError }.map { it.line }.toSet() }

    val editorTextStyle = TextStyle(
        color = LunaColors.TextPrimary,
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        lineHeight = 20.sp
    )

    Column(modifier = modifier.fillMaxSize().background(LunaColors.EditorBg)) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(verticalScroll)) {
            Column(
                modifier = Modifier.background(LunaColors.PanelBg).padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.End
            ) {
                for (line in 1..lineCount) {
                    val isErr = line in errorLines
                    Text(
                        text = line.toString(),
                        style = editorTextStyle.copy(
                            color = if (isErr) LunaColors.ErrorRed else LunaColors.GutterText,
                            fontWeight = if (isErr) FontWeight.Bold else FontWeight.Normal
                        ),
                        modifier = Modifier.height(20.dp)
                    )
                }
            }

            BasicTextField(
                value = codeField,
                onValueChange = onCodeChange,
                textStyle = editorTextStyle,
                cursorBrush = SolidColor(LunaColors.AccentBlue),
                visualTransformation = visualTransformation,
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(horizontalScroll)
                    .padding(start = 10.dp, end = 80.dp, top = 12.dp, bottom = 96.dp),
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
                Icon(Icons.Rounded.Error, contentDescription = "Error", tint = LunaColors.ErrorRed, modifier = Modifier.size(18.dp))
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
                        modifier = Modifier.background(LunaColors.CardBg, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}
