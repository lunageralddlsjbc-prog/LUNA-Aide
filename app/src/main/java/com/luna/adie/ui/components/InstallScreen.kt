package com.luna.adie.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.luna.adie.engine.ApkBuilder
import com.luna.adie.model.AppLogoPreset
import com.luna.adie.model.BuildStage
import com.luna.adie.model.IdeLanguage
import com.luna.adie.ui.theme.LunaColors

@Composable
fun InstallScreen(
    fileName: String,
    language: IdeLanguage,
    appName: String,
    packageId: String,
    logoPreset: AppLogoPreset,
    logoBitmap: Bitmap,
    isCodeEmpty: Boolean,
    hasErrors: Boolean,
    hasSuccessfulRun: Boolean,
    buildStage: BuildStage,
    onAppNameChange: (String) -> Unit,
    onBumpPackageId: () -> Unit,
    onSelectLogoPreset: (AppLogoPreset) -> Unit,
    onPickPhotoLogo: (Uri) -> Unit,
    onBuildAndInstall: () -> Unit,
    onSaveApkToFile: () -> Unit,
    onSaveSourceToDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasInstallPermission by remember { mutableStateOf(ApkBuilder.canRequestPackageInstalls(context)) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickPhotoLogo(uri)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasInstallPermission = ApkBuilder.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val installAllowed = hasSuccessfulRun && !hasErrors && !isCodeEmpty
    val isBusy = buildStage == BuildStage.BUILDING || buildStage == BuildStage.PACKAGING

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LunaColors.EditorBg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Build, Save & Install App", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Card(
            colors = CardDefaults.cardColors(containerColor = LunaColors.CardBg),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Image(
                        bitmap = logoBitmap.asImageBitmap(),
                        contentDescription = "App Logo",
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, LunaColors.Border, RoundedCornerShape(16.dp))
                    )
                    OutlinedTextField(
                        value = appName,
                        onValueChange = onAppNameChange,
                        label = { Text("App Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "ID: $packageId",
                        color = LunaColors.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "+ New ID",
                        color = LunaColors.AccentBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(LunaColors.PanelBg, RoundedCornerShape(6.dp))
                            .clickable(onClick = onBumpPackageId)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Text("App Logo Style", color = LunaColors.TextMuted, fontSize = 11.sp)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AppLogoPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = logoPreset == preset,
                            onClick = {
                                if (preset == AppLogoPreset.PHOTO) {
                                    photoPicker.launch(arrayOf("image/*"))
                                } else {
                                    onSelectLogoPreset(preset)
                                }
                            },
                            label = {
                                Text(
                                    if (preset == AppLogoPreset.PHOTO) "Pick Photo" else preset.label,
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = LunaColors.CardBg), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CheckRow(
                    ok = !hasErrors && !isCodeEmpty,
                    label = when {
                        isCodeEmpty -> "Editor is empty (write or paste code)"
                        hasErrors -> "Fix error first"
                        else -> "0 syntax errors ($fileName)"
                    }
                )
                CheckRow(ok = hasSuccessfulRun && !isCodeEmpty, label = if (hasSuccessfulRun && !isCodeEmpty) "RUN verified" else "Press RUN before installing")
                CheckRow(ok = hasInstallPermission, label = if (hasInstallPermission) "Install permission granted" else "Need REQUEST_INSTALL_PACKAGES")
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = LunaColors.PanelBg), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text("Build Status", color = LunaColors.TextMuted, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildStage.label,
                    color = when (buildStage) {
                        BuildStage.BUILD_SUCCESS, BuildStage.READY_TO_INSTALL -> LunaColors.RunGreen
                        BuildStage.FAILED -> LunaColors.ErrorRed
                        else -> Color.White
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (isBusy) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (!installAllowed) {
            Text(
                text = if (isCodeEmpty) "Write or paste code first, then press RUN to unlock APK build."
                else "Fix error first and press RUN cleanly to unlock APK build & install.",
                color = LunaColors.ErrorRed,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onSaveApkToFile,
                enabled = installAllowed && !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save .APK", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            OutlinedButton(
                onClick = onSaveSourceToDownloads,
                enabled = !hasErrors && !isCodeEmpty,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save .${language.extension.uppercase()}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Button(
            onClick = onBuildAndInstall,
            enabled = installAllowed && !isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = LunaColors.AccentBlue, disabledContainerColor = LunaColors.CardBg),
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(if (installAllowed) Icons.Rounded.Build else Icons.Rounded.Lock, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    isCodeEmpty -> "Editor is empty"
                    !installAllowed -> "Fix error first"
                    !hasInstallPermission -> "Grant Install Permission"
                    else -> "Build & Install $appName"
                },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }
    }
}

@Composable
private fun CheckRow(ok: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error, contentDescription = null, tint = if (ok) LunaColors.RunGreen else LunaColors.ErrorRed, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text = label, color = LunaColors.TextPrimary, fontSize = 13.sp)
    }
}
