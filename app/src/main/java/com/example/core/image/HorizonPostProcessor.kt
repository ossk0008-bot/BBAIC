package com.example.core.image

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LeveledCopyResult(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int,
    val appliedRotationDegrees: Float
)

/**
 * Function D: Post-Processing Horizon Correction engine.
 *
 * Strictly distinct from:
 * - A. Screen/UI Orientation Lock
 * - B. Live Horizon Alignment Guidance (sensor overlay)
 * - C. Electronic Video Stabilization (EIS)
 *
 * Rotates pixels by [rotationDegrees] and optionally crops to the largest inscribed
 * axis-aligned rectangle so zero black corner triangles appear. Saves a NEW copy
 * while preserving the original photograph untouched.
 */
object HorizonPostProcessor {

    /**
     * Pure math calculating the largest inscribed axis-aligned rectangle inside a
     * rectangle of (width, height) rotated by [angleDegrees].
     */
    fun computeInscribedCropSize(width: Int, height: Int, angleDegrees: Float): Pair<Int, Int> {
        val w = width.toDouble().coerceAtLeast(1.0)
        val h = height.toDouble().coerceAtLeast(1.0)
        val rad = Math.toRadians(abs(angleDegrees).toDouble())
        val sinA = sin(rad)
        val cosA = cos(rad)
        if (sinA < 1e-4) return width to height

        val sideLong = maxOf(w, h)
        val sideShort = minOf(w, h)

        val scale = if (sideShort <= 2.0 * sinA * cosA * sideLong || abs(cosA - sinA) < 1e-6) {
            val x = 0.5 * sideShort
            val rLong = if (w >= h) x / sinA else x / cosA
            val rShort = if (w >= h) x / cosA else x / sinA
            minOf(1.0, minOf(rLong, w) / w, minOf(rShort, h) / h)
        } else {
            val cos2a = cosA * cosA - sinA * sinA
            val cropW = (w * cosA - h * sinA) / cos2a
            val cropH = (h * cosA - w * sinA) / cos2a
            minOf(1.0, maxOf(1.0, cropW) / w, maxOf(1.0, cropH) / h)
        }

        val finalW = (w * scale).toInt().coerceIn(1, width)
        val finalH = (h * scale).toInt().coerceIn(1, height)
        return finalW to finalH
    }

    suspend fun saveLeveledCopy(
        context: Context,
        sourceUri: Uri,
        rotationDegrees: Float,
        autoCropInscribed: Boolean
    ): LeveledCopyResult? = withContext(Dispatchers.Default) {
        val source = context.contentResolver.openInputStream(sourceUri)?.use { inp ->
            BitmapFactory.decodeStream(inp)
        } ?: return@withContext null

        try {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)

            val outputBmp = if (autoCropInscribed && abs(rotationDegrees) >= 0.1f) {
                val (cropW, cropH) = computeInscribedCropSize(source.width, source.height, rotationDegrees)
                val left = ((rotated.width - cropW) / 2).coerceAtLeast(0)
                val top = ((rotated.height - cropH) / 2).coerceAtLeast(0)
                val safeW = cropW.coerceAtMost(rotated.width - left).coerceAtLeast(1)
                val safeH = cropH.coerceAtMost(rotated.height - top).coerceAtLeast(1)
                Bitmap.createBitmap(rotated, left, top, safeW, safeH)
            } else {
                rotated
            }

            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val name = "BBAIC_${ts}_LVL.jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BBAIC")
                }
            }
            val destUri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null

            context.contentResolver.openOutputStream(destUri)?.use { out ->
                outputBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }

            val outW = outputBmp.width
            val outH = outputBmp.height
            if (outputBmp !== rotated) outputBmp.recycle()
            if (rotated !== source) rotated.recycle()

            LeveledCopyResult(
                uri = destUri,
                displayName = name,
                width = outW,
                height = outH,
                appliedRotationDegrees = rotationDegrees
            )
        } catch (_: Exception) {
            null
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }
}
