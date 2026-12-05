package com.luna.adie.engine

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.*
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

object LunaDeviceHelper {

    fun setFlashlight(context: Context, enable: Boolean): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false
            cm.setTorchMode(camId, enable)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun vibrate(context: Context, ms: Long = 80L) {
        val duration = ms.coerceIn(20L, 1000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun sendNotification(context: Context, title: String, message: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel("luna_alerts", "Luna Alerts", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannel(channel)
        val notif = Notification.Builder(context, "luna_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(System.currentTimeMillis().toInt(), notif)
    }

    fun savePhotoToGallery(context: Context, dataUrl: String): String {
        return try {
            val b64 = dataUrl.substringAfter("base64,", "")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val fileName = "LunaCam_${System.currentTimeMillis()}.jpg"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LunaCam")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    return "Saved to Gallery: Pictures/LunaCam/$fileName"
                }
            }
            val dir = File(context.filesDir, "luna_storage").apply { mkdirs() }
            File(dir, fileName).writeBytes(bytes)
            "Saved: $fileName"
        } catch (e: Exception) {
            "Save error: ${e.message}"
        }
    }

    fun saveStorageFile(context: Context, name: String, content: String): String {
        val dir = File(context.filesDir, "luna_storage").apply { mkdirs() }
        val safeName = File(name).name.ifEmpty { "note.txt" }
        File(dir, safeName).writeText(content)
        return safeName
    }

    fun readStorageFile(context: Context, name: String): String {
        val dir = File(context.filesDir, "luna_storage")
        val file = File(dir, File(name).name)
        return if (file.exists()) file.readText() else ""
    }

    fun listStorageFiles(context: Context): String {
        val dir = File(context.filesDir, "luna_storage").apply { mkdirs() }
        val arr = JSONArray()
        dir.listFiles()?.sortedBy { it.name }?.forEach { arr.put(it.name) }
        return arr.toString()
    }

    fun getDeviceInfoJson(context: Context): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return JSONObject().apply {
            put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("android", Build.VERSION.RELEASE)
            put("battery", battery)
            put("freeRamMb", mem.availMem / (1024 * 1024))
            put("totalRamMb", mem.totalMem / (1024 * 1024))
        }.toString()
    }

    fun bitmapToDataUrl(bitmap: Bitmap): String {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }
}
