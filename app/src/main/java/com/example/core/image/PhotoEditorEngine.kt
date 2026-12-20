package com.example.core.image

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.core.media.DeviceGalleryBridge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class EditorPreset(
    val label: String,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
    val vignette: Float
) {
    ORIGINAL("Original", 0f, 1f, 1f, 0f, 0f),
    GOLDEN("Golden", 0.05f, 1.08f, 1.18f, 0.28f, 0.16f),
    NOIR("Noir", -0.04f, 1.32f, 0f, 0f, 0.35f),
    VIVID("Vivid", 0.04f, 1.16f, 1.42f, 0.04f, 0.08f),
    MATTE("Matte", 0.09f, 0.88f, 0.85f, 0.06f, 0.12f),
    CINE("Cine", -0.02f, 1.18f, 0.92f, -0.14f, 0.28f)
}

data class PhotoEditParams(
    val preset: EditorPreset = EditorPreset.ORIGINAL,
    val brightness: Float = 0f,      // -0.45f .. +0.45f
    val contrast: Float = 1f,        // 0.6f .. 1.6f
    val saturation: Float = 1f,      // 0f .. 2f
    val warmth: Float = 0f,          // -0.5f .. +0.5f
    val vignette: Float = 0f,        // 0f .. 1f
    val straightenDegrees: Float = 0f, // -15f .. +15f
    val quarterTurns: Int = 0        // 0..3
) {
    val isIdentity: Boolean
        get() = abs(brightness) < 0.005f &&
            abs(contrast - 1f) < 0.005f &&
            abs(saturation - 1f) < 0.005f &&
            abs(warmth) < 0.005f &&
            vignette < 0.005f &&
            abs(straightenDegrees) < 0.05f &&
            quarterTurns % 4 == 0
}

data class EditedPhotoResult(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int
)

/**
 * Non-destructive pixel pipeline for Phase 8 Photo Editor.
 * Always writes a new JPEG copy to Pictures/BBAIC with IS_PENDING = 1 -> 0 (API 29+)
 * and leaves the original photo untouched.
 */
object PhotoEditorEngine {

    /**
     * Computes a 4x5 Android ColorMatrix matching the live Compose preview and final export.
     */
    fun buildColorMatrixValues(params: PhotoEditParams): FloatArray {
        val c = params.contrast.coerceIn(0.5f, 1.8f)
        val b = params.brightness.coerceIn(-0.6f, 0.6f) * 255f
        val t = (1f - c) * 128f + b
        val w = params.warmth.coerceIn(-0.6f, 0.6f) * 42f

        val tone = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t + w,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t - w,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val sat = ColorMatrix().apply { setSaturation(params.saturation.coerceIn(0f, 2f)) }
        tone.postConcat(sat)
        return tone.array
    }

    suspend fun saveEditedCopy(
        context: Context,
        sourceUri: Uri,
        params: PhotoEditParams
    ): EditedPhotoResult? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val original = runCatching {
            resolver.openInputStream(sourceUri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@withContext null

        var rotated: Bitmap? = null
        var finalBitmap: Bitmap? = null
        var savedUri: Uri? = null

        try {
            // 1. Apply 90° quarter turns + straighten angle + inscribed crop
            val totalAngle = (params.quarterTurns % 4) * 90f + params.straightenDegrees
            rotated = if (abs(totalAngle) < 0.05f) {
                original
            } else {
                val matrix = Matrix().apply { postRotate(totalAngle) }
                val rawRot = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
                if (abs(params.straightenDegrees) >= 0.05f) {
                    val baseW = if (params.quarterTurns % 2 == 0) original.width else original.height
                    val baseH = if (params.quarterTurns % 2 == 0) original.height else original.width
                    val (cropW, cropH) = HorizonPostProcessor.computeInscribedCropSize(baseW, baseH, params.straightenDegrees)
                    val x = ((rawRot.width - cropW) / 2).coerceAtLeast(0)
                    val y = ((rawRot.height - cropH) / 2).coerceAtLeast(0)
                    val safeW = cropW.coerceAtMost(rawRot.width - x).coerceAtLeast(1)
                    val safeH = cropH.coerceAtMost(rawRot.height - y).coerceAtLeast(1)
                    val cropped = Bitmap.createBitmap(rawRot, x, y, safeW, safeH)
                    if (cropped !== rawRot) rawRot.recycle()
                    cropped
                } else {
                    rawRot
                }
            }

            // 2. Render tone/color matrix + optional vignette onto a fresh mutable ARGB_8888 bitmap
            val outW = rotated.width
            val outH = rotated.height
            finalBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(finalBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(buildColorMatrixValues(params)))
            }
            canvas.drawBitmap(rotated, 0f, 0f, paint)

            if (params.vignette > 0.01f) {
                val radius = maxOf(outW, outH) * 0.72f
                val alpha = (params.vignette.coerceIn(0f, 1f) * 190f).toInt()
                val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        outW / 2f,
                        outH / 2f,
                        radius,
                        intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(alpha, 0, 0, 0)),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), vigPaint)
            }

            // 3. Save non-destructively to Pictures/BBAIC with IS_PENDING atomic commit
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "BBAIC_${ts}_EDIT.jpg"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BBAIC")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            savedUri = uri
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("Null output stream")
            out.use { stream ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)
                stream.flush()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } else {
                DeviceGalleryBridge.scanFile(context, uri.path ?: "", "image/jpeg")
            }

            EditedPhotoResult(uri = uri, displayName = displayName, width = outW, height = outH)
        } catch (_: Exception) {
            savedUri?.let { runCatching { resolver.delete(it, null, null) } }
            null
        } finally {
            if (finalBitmap != null && !finalBitmap.isRecycled) finalBitmap.recycle()
            if (rotated != null && rotated !== original && !rotated.isRecycled) rotated.recycle()
            if (!original.isRecycled) original.recycle()
        }
    }
}
