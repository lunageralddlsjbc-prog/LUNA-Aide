package com.luna.adie.engine

import android.graphics.*
import com.luna.adie.model.AppLogoPreset
import kotlin.math.min

object AppBrandingEngine {

    fun detectCategory(code: String, fileName: String): AppLogoPreset {
        val text = "$fileName\n$code".lowercase()
        val isCamera = listOf("previewview", "camerax", "takephoto", "imagecapture", "camera", "setflash")
            .any { text.contains(it) }
        if (isCamera) return AppLogoPreset.CAMERA

        val isMap = listOf("googlemap", "mapview", "openstreetmap", "leaflet", "latlng", "geolocation", "lunamap")
            .any { text.contains(it) }
        if (isMap) return AppLogoPreset.MAP

        val isAi = listOf("lunagguf", "llama", "chatgpt", "openai", "groq", "assistant", "gguf", "lunaai", "qwen")
            .any { text.contains(it) }
        if (isAi) return AppLogoPreset.AI

        return AppLogoPreset.DEFAULT
    }

    fun suggestAppName(preset: AppLogoPreset, code: String, fileName: String): String {
        val resolved = if (preset == AppLogoPreset.AUTO) detectCategory(code, fileName) else preset
        return when (resolved) {
            AppLogoPreset.CAMERA -> "LunaCam"
            AppLogoPreset.MAP -> "LunaMap"
            AppLogoPreset.AI -> "LunaAi"
            AppLogoPreset.DEFAULT, AppLogoPreset.AUTO, AppLogoPreset.PHOTO -> {
                val base = fileName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9]"), "")
                when {
                    base.isEmpty() || base.equals("MainActivity", true) || base.equals("Untitled", true) -> "LunaApp"
                    base.startsWith("Luna", ignoreCase = true) -> "Luna" + base.drop(4)
                    else -> "Luna${base.replaceFirstChar { it.uppercase() }}"
                }
            }
        }
    }

    fun normalizeLunaName(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return "LunaApp"
        return if (clean.startsWith("Luna", ignoreCase = true)) {
            "Luna" + clean.drop(4)
        } else {
            "Luna${clean.replaceFirstChar { it.uppercase() }}"
        }
    }

    fun toPackageId(appName: String): String {
        val slug = appName.lowercase().replace(Regex("[^a-z0-9]"), "").ifEmpty { "lunaapp" }
        return "com.luna.app.$slug"
    }

    fun generateIconBitmap(
        preset: AppLogoPreset,
        code: String,
        fileName: String,
        customPhoto: Bitmap?
    ): Bitmap {
        val size = 512
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val clipPath = Path().apply {
            addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 112f, 112f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        val effective = if (preset == AppLogoPreset.AUTO) detectCategory(code, fileName) else preset

        if (effective == AppLogoPreset.PHOTO && customPhoto != null) {
            drawCroppedPhoto(canvas, customPhoto, size, paint)
        } else {
            when (effective) {
                AppLogoPreset.CAMERA -> drawCameraLogo(canvas, size, paint)
                AppLogoPreset.MAP -> drawMapLogo(canvas, size, paint)
                AppLogoPreset.AI -> drawAiLogo(canvas, size, paint)
                else -> drawDefaultLunaLogo(canvas, size, paint)
            }
        }

        // Subtle inner glass highlight border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.shader = null
        paint.color = Color.argb(45, 255, 255, 255)
        canvas.drawRoundRect(RectF(3f, 3f, size - 3f, size - 3f), 110f, 110f, paint)
        canvas.restore()
        return out
    }

    private fun drawCroppedPhoto(canvas: Canvas, src: Bitmap, size: Int, paint: Paint) {
        val minDim = min(src.width, src.height)
        val left = (src.width - minDim) / 2
        val top = (src.height - minDim) / 2
        val srcRect = Rect(left, top, left + minDim, top + minDim)
        val dstRect = Rect(0, 0, size, size)
        canvas.drawBitmap(src, srcRect, dstRect, paint)
    }

    private fun drawCameraLogo(canvas: Canvas, size: Int, paint: Paint) {
        val s = size.toFloat()
        paint.shader = LinearGradient(0f, 0f, s, s, Color.parseColor("#1B2330"), Color.parseColor("#0B0E14"), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)
        paint.shader = null

        // Camera body top bump + rounded chassis
        paint.color = Color.parseColor("#2B3444")
        canvas.drawRoundRect(RectF(s * 0.34f, s * 0.21f, s * 0.66f, s * 0.34f), 22f, 22f, paint)
        paint.shader = LinearGradient(0f, s * 0.26f, 0f, s * 0.78f, Color.parseColor("#3B4659"), Color.parseColor("#1D2430"), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(s * 0.13f, s * 0.27f, s * 0.87f, s * 0.78f), 46f, 46f, paint)
        paint.shader = null

        // Flash dot & red shutter accent
        paint.color = Color.parseColor("#FFD166")
        canvas.drawCircle(s * 0.76f, s * 0.37f, s * 0.028f, paint)
        paint.color = Color.parseColor("#EF476F")
        canvas.drawCircle(s * 0.23f, s * 0.37f, s * 0.022f, paint)

        // Outer lens ring
        paint.color = Color.parseColor("#0F141C")
        canvas.drawCircle(s * 0.5f, s * 0.54f, s * 0.19f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 10f
        paint.color = Color.parseColor("#7D8FA8")
        canvas.drawCircle(s * 0.5f, s * 0.54f, s * 0.175f, paint)
        paint.style = Paint.Style.FILL

        // Sapphire glass lens
        paint.shader = RadialGradient(s * 0.46f, s * 0.49f, s * 0.16f, Color.parseColor("#38BDF8"), Color.parseColor("#0F172A"), Shader.TileMode.CLAMP)
        canvas.drawCircle(s * 0.5f, s * 0.54f, s * 0.13f, paint)
        paint.shader = null

        // Lens highlight reflection
        paint.color = Color.argb(180, 255, 255, 255)
        canvas.drawCircle(s * 0.45f, s * 0.49f, s * 0.032f, paint)
        paint.color = Color.argb(90, 255, 255, 255)
        canvas.drawCircle(s * 0.54f, s * 0.58f, s * 0.016f, paint)
    }

    private fun drawMapLogo(canvas: Canvas, size: Int, paint: Paint) {
        val s = size.toFloat()
        paint.shader = LinearGradient(0f, 0f, s, s, Color.parseColor("#102A3A"), Color.parseColor("#0B1924"), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)
        paint.shader = null

        // Map street blocks & roads
        paint.color = Color.parseColor("#1C3B4E")
        canvas.drawRoundRect(RectF(s * 0.12f, s * 0.14f, s * 0.88f, s * 0.86f), 42f, 42f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 22f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.parseColor("#2A556E")
        canvas.drawLine(s * 0.14f, s * 0.65f, s * 0.86f, s * 0.35f, paint)
        canvas.drawLine(s * 0.25f, s * 0.16f, s * 0.68f, s * 0.84f, paint)

        // Glowing navigation route
        paint.strokeWidth = 18f
        paint.color = Color.parseColor("#38BDF8")
        val route = Path().apply {
            moveTo(s * 0.24f, s * 0.72f)
            quadTo(s * 0.40f, s * 0.48f, s * 0.52f, s * 0.58f)
            lineTo(s * 0.52f, s * 0.50f)
        }
        canvas.drawPath(route, paint)
        paint.style = Paint.Style.FILL

        // Location Pin Shadow
        paint.color = Color.argb(100, 0, 0, 0)
        canvas.drawOval(RectF(s * 0.40f, s * 0.68f, s * 0.64f, s * 0.75f), paint)

        // Red Map Pin
        paint.shader = LinearGradient(s * 0.5f, s * 0.18f, s * 0.5f, s * 0.70f, Color.parseColor("#FF5A5F"), Color.parseColor("#C81D25"), Shader.TileMode.CLAMP)
        val pin = Path().apply {
            addCircle(s * 0.52f, s * 0.38f, s * 0.14f, Path.Direction.CW)
            moveTo(s * 0.39f, s * 0.43f)
            lineTo(s * 0.52f, s * 0.71f)
            lineTo(s * 0.65f, s * 0.43f)
            close()
        }
        canvas.drawPath(pin, paint)
        paint.shader = null

        paint.color = Color.WHITE
        canvas.drawCircle(s * 0.52f, s * 0.38f, s * 0.058f, paint)
    }

    private fun drawAiLogo(canvas: Canvas, size: Int, paint: Paint) {
        val s = size.toFloat()
        paint.shader = LinearGradient(0f, 0f, s, s, Color.parseColor("#1A103D"), Color.parseColor("#0A2E2B"), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)
        paint.shader = null

        // Outer glowing AI halo
        paint.shader = RadialGradient(s * 0.5f, s * 0.5f, s * 0.42f, Color.argb(130, 16, 185, 129), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.42f, paint)
        paint.shader = null

        // Neural orbit ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 10f
        paint.color = Color.argb(170, 56, 189, 248)
        canvas.drawCircle(s * 0.5f, s * 0.5f, s * 0.30f, paint)
        paint.style = Paint.Style.FILL

        // Orbit nodes
        paint.color = Color.parseColor("#34D399")
        canvas.drawCircle(s * 0.5f, s * 0.20f, 14f, paint)
        canvas.drawCircle(s * 0.78f, s * 0.62f, 14f, paint)
        canvas.drawCircle(s * 0.22f, s * 0.62f, 14f, paint)

        // Center 4-point AI Sparkle
        paint.shader = LinearGradient(s * 0.3f, s * 0.3f, s * 0.7f, s * 0.7f, Color.WHITE, Color.parseColor("#A7F3D0"), Shader.TileMode.CLAMP)
        val star = Path().apply {
            moveTo(s * 0.50f, s * 0.24f)
            quadTo(s * 0.53f, s * 0.47f, s * 0.76f, s * 0.50f)
            quadTo(s * 0.53f, s * 0.53f, s * 0.50f, s * 0.76f)
            quadTo(s * 0.47f, s * 0.53f, s * 0.24f, s * 0.50f)
            quadTo(s * 0.47f, s * 0.47f, s * 0.50f, s * 0.24f)
            close()
        }
        canvas.drawPath(star, paint)
        paint.shader = null
    }

    private fun drawDefaultLunaLogo(canvas: Canvas, size: Int, paint: Paint) {
        val s = size.toFloat()
        paint.shader = LinearGradient(0f, 0f, s, s, Color.parseColor("#007ACC"), Color.parseColor("#1E1E2E"), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, s, s, paint)
        paint.shader = null

        paint.color = Color.WHITE
        canvas.drawCircle(s * 0.48f, s * 0.5f, s * 0.24f, paint)
        paint.color = Color.parseColor("#0F4A78")
        canvas.drawCircle(s * 0.58f, s * 0.45f, s * 0.20f, paint)
    }
}
