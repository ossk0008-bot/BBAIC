package com.example.core.security

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

sealed class SanitizedImageResult {
    data class Success(val jpegBytes: ByteArray, val width: Int, val height: Int) : SanitizedImageResult()
    data class Rejected(val reason: String) : SanitizedImageResult()
}

/**
 * Client-side privacy sanitizer reserved for opt-in AI Photographer frame/photo uploads (Phases 6–7).
 *
 * Decoding pixels and re-encoding to a fresh JPEG buffer strips ALL EXIF metadata:
 * GPS location, timestamps, device make/model, serial numbers, thumbnails, and MakerNotes.
 * Also downscales frames and enforces strict max payload size limits before upload.
 */
object ExifStripper {

    const val DEFAULT_MAX_DIMENSION_PX = 1280
    const val DEFAULT_MAX_BYTES = 1_500_000 // 1.5 MB ceiling

    fun stripAndDownscaleJpeg(
        rawBytes: ByteArray,
        maxDimensionPx: Int = DEFAULT_MAX_DIMENSION_PX,
        maxBytes: Int = DEFAULT_MAX_BYTES,
        quality: Int = 82
    ): SanitizedImageResult {
        if (rawBytes.isEmpty()) {
            return SanitizedImageResult.Rejected("Image payload is empty.")
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return SanitizedImageResult.Rejected("Invalid or unsupported image data.")
        }

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return SanitizedImageResult.Rejected("Failed to decode image for sanitization.")

        val scaled = scaleIfNeeded(decoded, maxDimensionPx)
        val outWidth = scaled.width
        val outHeight = scaled.height
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 95), output)
        val sanitized = output.toByteArray()

        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()

        if (sanitized.size > maxBytes) {
            return SanitizedImageResult.Rejected(
                "Sanitized image (${sanitized.size} bytes) exceeds max limit ($maxBytes bytes)."
            )
        }
        return SanitizedImageResult.Success(sanitized, outWidth, outHeight)
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val largest = maxOf(width, height)
        while ((largest / sample) > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun scaleIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
