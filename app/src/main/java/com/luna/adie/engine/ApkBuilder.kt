package com.luna.adie.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.android.apksig.ApkSigner
import com.luna.adie.model.BuildStage
import com.luna.adie.model.IdeLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BuildOutcome(
    val success: Boolean,
    val apkFile: File? = null,
    val message: String
)

private class CountingOutputStream(private val out: OutputStream) : OutputStream() {
    var count: Long = 0L; private set
    override fun write(b: Int) { out.write(b); count++ }
    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
    override fun flush() = out.flush()
    override fun close() = out.close()
}

object ApkBuilder {

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.packageManager.canRequestPackageInstalls() else true

    fun requestInstallPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    suspend fun saveBytesToDownloads(
        context: Context,
        exportName: String,
        mimeType: String,
        bytes: ByteArray
    ): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, exportName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/LunaBuilds")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Cannot save to Downloads")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Cannot write output stream")
            "Saved to Downloads/LunaBuilds/$exportName"
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
                "LunaBuilds"
            ).apply { mkdirs() }
            val outFile = File(dir, exportName)
            outFile.writeBytes(bytes)
            "Saved: ${outFile.absolutePath}"
        }
    }

    suspend fun buildApk(
        context: Context,
        fileName: String,
        appLabel: String,
        packageId: String,
        iconBitmap: Bitmap,
        code: String,
        language: IdeLanguage,
        onStageChange: (BuildStage) -> Unit,
        onLog: (String) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        try {
            onStageChange(BuildStage.BUILDING)
            onLog("Building '$appLabel' ($packageId)...")

            val buildDir = File(context.filesDir, "builds").apply { mkdirs() }
            val unsignedApk = File(buildDir, "unsigned.apk")
            val signedApk = File(buildDir, "${packageId.substringAfterLast('.')}.apk")

            val pngBytes = ByteArrayOutputStream().apply {
                iconBitmap.compress(Bitmap.CompressFormat.PNG, 100, this)
            }.toByteArray()

            @Suppress("DEPRECATION")
            val webpBytes = ByteArrayOutputStream().apply {
                iconBitmap.compress(Bitmap.CompressFormat.WEBP, 95, this)
            }.toByteArray()

            onStageChange(BuildStage.PACKAGING)
            onLog("Patching manifest & custom logo...")

            CountingOutputStream(FileOutputStream(unsignedApk)).use { countingOut ->
                ZipOutputStream(countingOut).use { zos ->
                    context.assets.open("luna-runner-base.apk").use { assetStream ->
                        ZipInputStream(assetStream).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                val name = entry.name
                                val skip = name.startsWith("META-INF/") ||
                                    name == "assets/luna_code.txt" ||
                                    name == "assets/luna_meta.properties"
                                if (!skip && !entry.isDirectory) {
                                    var data = zis.readBytes()

                                    if (name == "AndroidManifest.xml") {
                                        data = AxmlPatcher.patchManifest(
                                            axmlBytes = data,
                                            oldPkg = "com.luna.adie.runner",
                                            newPkg = packageId,
                                            keepActivityClass = "com.luna.adie.runner.RunnerActivity",
                                            oldLabel = "LunaAppPlaceholder",
                                            newLabel = appLabel
                                        )
                                    } else if ((name.startsWith("res/mipmap") || name.startsWith("res/drawable")) &&
                                        name.contains("ic_launcher") &&
                                        !name.endsWith(".9.png")
                                    ) {
                                        if (name.endsWith(".png")) data = pngBytes
                                        else if (name.endsWith(".webp")) data = webpBytes
                                    }

                                    if (name == "resources.arsc" || name.endsWith(".so")) {
                                        zos.flush()
                                        val align = if (name.endsWith(".so")) 16384 else 4
                                        val nameBytes = name.toByteArray(Charsets.UTF_8)
                                        val mod = ((countingOut.count + 30 + nameBytes.size) % align).toInt()
                                        val pad = if (mod == 0) 0 else align - mod
                                        val crc = CRC32().apply { update(data) }.value
                                        val storedEntry = ZipEntry(name).apply {
                                            method = ZipEntry.STORED
                                            size = data.size.toLong()
                                            compressedSize = data.size.toLong()
                                            this.crc = crc
                                            if (pad > 0) extra = ByteArray(pad)
                                        }
                                        zos.putNextEntry(storedEntry)
                                        zos.write(data)
                                        zos.closeEntry()
                                    } else {
                                        zos.putNextEntry(ZipEntry(name))
                                        zos.write(data)
                                        zos.closeEntry()
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    }

                    zos.putNextEntry(ZipEntry("assets/luna_code.txt"))
                    zos.write(code.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("assets/luna_meta.properties"))
                    zos.write("language=${language.name}\nfileName=$fileName\nappName=$appLabel\n".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            onLog("Signing APK (v1 + v2)...")
            val keyStore = KeyStore.getInstance("PKCS12").apply {
                context.assets.open("luna-debug.p12").use { load(it, "android".toCharArray()) }
            }
            val alias = keyStore.aliases().nextElement()
            val privateKey = keyStore.getKey(alias, "android".toCharArray()) as PrivateKey
            val certs = keyStore.getCertificateChain(alias).map { it as X509Certificate }

            val signerConfig = ApkSigner.SignerConfig.Builder("LUNA", privateKey, certs).build()
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedApk)
                .setOutputApk(signedApk)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(false)
                .setMinSdkVersion(26)
                .build()
                .sign()

            unsignedApk.delete()
            onStageChange(BuildStage.BUILD_SUCCESS)
            onLog("Build Success -> ${signedApk.name} (${signedApk.length()} bytes)")
            onStageChange(BuildStage.READY_TO_INSTALL)
            BuildOutcome(true, signedApk, "$appLabel ($packageId) ready!")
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
