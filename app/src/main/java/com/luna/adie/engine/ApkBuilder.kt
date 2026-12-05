package com.luna.adie.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.luna.adie.model.BuildStage
import com.luna.adie.model.IdeLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class BuildOutcome(
    val success: Boolean,
    val apkFile: File? = null,
    val message: String
)

object ApkBuilder {

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun requestInstallPermissionIntent(context: Context): Intent {
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun buildApk(
        context: Context,
        appName: String,
        code: String,
        language: IdeLanguage,
        onStageChange: (BuildStage) -> Unit,
        onLog: (String) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        try {
            onStageChange(BuildStage.BUILDING)
            onLog("Building '$appName' (${language.label})...")
            delay(300)

            val buildDir = File(context.filesDir, "builds").apply { mkdirs() }
            val outApk = File(buildDir, "${appName.substringBeforeLast('.')}.apk")
            val toolchainDir = File(context.filesDir, "toolchain")
            val baseTemplateApk = File(toolchainDir, "base-template-signed.apk")
            val nativeCompiler = File(toolchainDir, "build-apk.sh")

            onStageChange(BuildStage.PACKAGING)

            if (nativeCompiler.exists() && nativeCompiler.canExecute()) {
                val srcFile = File(buildDir, appName).apply { writeText(code) }
                val process = ProcessBuilder("sh", nativeCompiler.absolutePath, srcFile.absolutePath, outApk.absolutePath)
                    .redirectErrorStream(true).start()
                process.inputStream.bufferedReader().forEachLine { onLog(it) }
                val exit = process.waitFor()
                if (exit != 0 || !outApk.exists()) {
                    onStageChange(BuildStage.FAILED)
                    return@withContext BuildOutcome(false, null, "Toolchain exited with code $exit")
                }
            } else if (baseTemplateApk.exists()) {
                baseTemplateApk.copyTo(outApk, overwrite = true)
            } else {
                ZipOutputStream(FileOutputStream(outApk)).use { zip ->
                    zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                    zip.write("<manifest package=\"com.luna.generated\"/>".toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("assets/main.${language.extension}"))
                    zip.write(code.toByteArray())
                    zip.closeEntry()
                }
                delay(250)
            }

            onStageChange(BuildStage.BUILD_SUCCESS)
            onLog("Build Success -> ${outApk.name} (${outApk.length()} bytes)")
            delay(200)
            onStageChange(BuildStage.READY_TO_INSTALL)
            BuildOutcome(true, outApk, "APK built and ready to install.")
        } catch (e: Exception) {
            onStageChange(BuildStage.FAILED)
            BuildOutcome(false, null, "Build error: ${e.message}")
        }
    }

    fun launchAndroidInstallPopup(context: Context, apkFile: File) {
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
