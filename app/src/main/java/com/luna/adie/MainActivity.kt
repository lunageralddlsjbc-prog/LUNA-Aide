package com.luna.adie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luna.adie.model.BottomTab
import com.luna.adie.model.IdeLanguage
import com.luna.adie.model.LogSeverity
import com.luna.adie.ui.components.CodeEditorScreen
import com.luna.adie.ui.components.ConsoleScreen
import com.luna.adie.ui.components.InstallScreen
import com.luna.adie.ui.components.PreviewScreen
import com.luna.adie.ui.theme.LunaColors
import com.luna.adie.ui.theme.LunaTheme
import com.luna.adie.viewmodel.LunaViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LunaTheme { LunaAdieApp() } }
    }
}

@Composable
fun LunaAdieApp(vm: LunaViewModel = viewModel()) {
    val clipboard = LocalClipboardManager.current
    var showRenameDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = LunaColors.EditorBg,
        topBar = {
            IdeTopBar(
                fileName = vm.fileName,
                    language = vm.language,
                language = vm.language,
                onFileNameClick = { showRenameDialog = true },
                onSave = { vm.saveCurrentFile() },
                onCopy = { clipboard.setText(AnnotatedString(vm.codeField.text)); vm.addLog(LogSeverity.INFO, "Copied code.") },
                onPaste = { vm.pasteFromAi(clipboard.getText()?.text.orEmpty()) },
                onClear = { vm.clearCode() }
            )
        },
        bottomBar = {
            IdeBottomBar(vm.activeTab, vm.diagnostics.count { it.isError }, vm.canInstall) { vm.selectTab(it) }
        },
        floatingActionButton = {
            if (vm.activeTab == BottomTab.EDITOR || vm.activeTab == BottomTab.PREVIEW) {
                ExtendedFloatingActionButton(
                    onClick = { vm.runCode() },
                    containerColor = LunaColors.RunGreen,
                    contentColor = Color.Black,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "RUN")
                    Spacer(Modifier.width(4.dp))
                    Text("RUN", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (vm.activeTab) {
                BottomTab.EDITOR -> CodeEditorScreen(vm.codeField, vm.language, vm.diagnostics, vm::updateCode, vm::jumpToLine)
                BottomTab.PREVIEW -> PreviewScreen(vm.previewResult, vm::runCode, vm::addLog)
                BottomTab.CONSOLE -> ConsoleScreen(vm.consoleEntries, vm::clearConsole, vm::jumpToLine)
                BottomTab.INSTALL -> InstallScreen(
                    fileName = vm.fileName,
                    language = vm.language,
                    appName = vm.appName,
                    packageId = vm.currentPackageId,
                    logoPreset = vm.logoPreset,
                    logoBitmap = vm.currentLogoBitmap(),
                    hasErrors = vm.hasErrors,
                    hasSuccessfulRun = vm.hasSuccessfulRun,
                    buildStage = vm.buildStage,
                    onAppNameChange = vm::updateAppName,
                    onBumpPackageId = vm::bumpUniquePackageId,
                    onSelectLogoPreset = vm::selectLogoPreset,
                    onPickPhotoLogo = vm::importCustomLogoPhoto,
                    onBuildAndInstall = vm::buildAndInstall,
                    onSaveApkToFile = vm::saveApkToFile,
                    onSaveSourceToDownloads = vm::saveSourceToDownloads
                )
            }
            vm.statusBanner?.let { msg ->
                Surface(
                    color = LunaColors.CardBg, shape = RoundedCornerShape(10.dp), shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp).clickable { vm.dismissBanner() }
                ) {
                    Text(msg, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        }
    }

    if (showRenameDialog) {
        FileSettingsDialog(vm.fileName, vm.language, { showRenameDialog = false }) { name, lang ->
            vm.changeLanguage(lang); vm.updateFileName(name); showRenameDialog = false
        }
    }
}

@Composable
private fun IdeTopBar(
    fileName: String, language: IdeLanguage, onFileNameClick: () -> Unit,
    onSave: () -> Unit, onCopy: () -> Unit, onPaste: () -> Unit, onClear: () -> Unit
) {
    Surface(color = LunaColors.PanelBg, tonalElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).clickable(onClick = onFileNameClick).padding(horizontal = 4.dp)) {
                Text(fileName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                Text("${language.label} • Tap to switch", color = LunaColors.SynType, fontSize = 11.sp)
            }
            IconButton(onClick = onSave) { Icon(Icons.Rounded.Save, contentDescription = "Save", tint = LunaColors.TextPrimary) }
            IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = LunaColors.TextPrimary) }
            IconButton(onClick = onPaste) { Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", tint = LunaColors.AccentBlue) }
            IconButton(onClick = onClear) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear", tint = LunaColors.TextMuted) }
        }
    }
}

@Composable
private fun IdeBottomBar(activeTab: BottomTab, errorCount: Int, canInstall: Boolean, onSelectTab: (BottomTab) -> Unit) {
    NavigationBar(containerColor = LunaColors.PanelBg) {
        BottomTab.entries.forEach { tab ->
            val icon = when (tab) {
                BottomTab.EDITOR -> Icons.Rounded.Code
                BottomTab.PREVIEW -> Icons.Rounded.Visibility
                BottomTab.CONSOLE -> Icons.Rounded.Terminal
                BottomTab.INSTALL -> Icons.Rounded.InstallMobile
            }
            NavigationBarItem(
                selected = activeTab == tab,
                onClick = { onSelectTab(tab) },
                icon = {
                    BadgedBox(badge = {
                        if (tab == BottomTab.CONSOLE && errorCount > 0) Badge(containerColor = LunaColors.ErrorRed) { Text("$errorCount", color = Color.White) }
                        else if (tab == BottomTab.INSTALL && canInstall) Badge(containerColor = LunaColors.RunGreen)
                    }) { Icon(icon, contentDescription = tab.title) }
                },
                label = { Text(tab.title, fontSize = 11.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = LunaColors.AccentBlue, selectedTextColor = Color.White,
                    unselectedIconColor = LunaColors.TextMuted, unselectedTextColor = LunaColors.TextMuted,
                    indicatorColor = LunaColors.CardBg
                )
            )
        }
    }
}

@Composable
private fun FileSettingsDialog(currentName: String, currentLang: IdeLanguage, onDismiss: () -> Unit, onSave: (String, IdeLanguage) -> Unit) {
    var name by remember { mutableStateOf(currentName) }
    var selectedLang by remember { mutableStateOf(currentLang) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = LunaColors.PanelBg,
        title = { Text("File & Language", color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("File Name") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IdeLanguage.entries.forEach { lang ->
                        FilterChip(selected = selectedLang == lang, onClick = {
                            selectedLang = lang; name = "${name.substringBeforeLast('.')}.${lang.extension}"
                        }, label = { Text(lang.label, fontSize = 11.sp) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, selectedLang) }) { Text("Apply", color = LunaColors.AccentBlue) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = LunaColors.TextMuted) } }
    )
}
