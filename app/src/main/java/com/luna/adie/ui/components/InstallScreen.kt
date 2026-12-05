package com.luna.adie.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.luna.adie.engine.ApkBuilder
import com.luna.adie.model.BuildStage
import com.luna.adie.ui.theme.LunaColors

@Composable
fun InstallScreen(
    fileName: String,
    hasErrors: Boolean,
    hasSuccessfulRun: Boolean,
    buildStage: BuildStage,
    onBuildAndInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasInstallPermission by remember { mutableStateOf(ApkBuilder.canRequestPackageInstalls(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasInstallPermission = ApkBuilder.canRequestPackageInstalls(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val installAllowed = hasSuccessfulRun && !hasErrors

    Column(
        modifier = modifier.fillMaxSize().background(LunaColors.EditorBg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Build & Install APK", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = LunaColors.CardBg), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CheckRow(ok = !hasErrors, label = if (hasErrors) "Fix error first" else "0 syntax errors ($fileName)")
                CheckRow(ok = hasSuccessfulRun, label = if (hasSuccessfulRun) "RUN verified" else "Press RUN before installing")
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
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (buildStage == BuildStage.BUILDING || buildStage == BuildStage.PACKAGING) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        if (!installAllowed) {
            Text("Fix error first and press RUN cleanly to unlock APK installation.", color = LunaColors.ErrorRed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = onBuildAndInstall,
            enabled = installAllowed && buildStage != BuildStage.BUILDING && buildStage != BuildStage.PACKAGING,
            colors = ButtonDefaults.buttonColors(containerColor = LunaColors.AccentBlue, disabledContainerColor = LunaColors.CardBg),
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(if (installAllowed) Icons.Rounded.Build else Icons.Rounded.Lock, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    !installAllowed -> "Fix error first"
                    !hasInstallPermission -> "Grant Install Permission"
                    else -> "Build & Install APK"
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
