package com.example.core.camera

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.domain.model.PerformanceProfile
import kotlin.math.abs

data class ProAnalysisFrame(
    val histogramBins: FloatArray = FloatArray(32),
    val peakingGridWidth: Int = 0,
    val peakingGridHeight: Int = 0,
    val peakingMask: BooleanArray = BooleanArray(0),
    val rotationDegrees: Int = 0
)

/**
 * Lightweight Y-plane luminance analyzer powering real Pro Mode Histogram & Focus Peaking.
 * Throttled strictly for 4 GB RAM budget performance with zero Bitmap allocations.
 */
class FrameAnalyzer(
    private val profile: PerformanceProfile,
    private val computeHistogram: () -> Boolean,
    private val computePeaking: () -> Boolean,
    private val onResult: (ProAnalysisFrame) -> Unit
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedMs = 0L

    override fun analyze(image: ImageProxy) {
        val wantHist = computeHistogram()
        val wantPeak = computePeaking()
        val now = System.currentTimeMillis()
        val minIntervalMs = if (profile == PerformanceProfile.STANDARD) 160L else 100L

        if ((!wantHist && !wantPeak) || (now - lastAnalyzedMs) < minIntervalMs) {
            image.close()
            return
        }
        lastAnalyzedMs = now

        try {
            val yPlane = image.planes.firstOrNull() ?: return
            val buffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride
            val width = image.width
            val height = image.height

            val bins = if (wantHist) {
                computeLuminanceHistogram(buffer, width, height, rowStride, pixelStride)
            } else {
                FloatArray(32)
            }

            val gridW = 48
            val gridH = 36
            val mask = if (wantPeak) {
                computeFocusPeakingMask(buffer, width, height, rowStride, pixelStride, gridW, gridH)
            } else {
                BooleanArray(0)
            }

            onResult(
                ProAnalysisFrame(
                    histogramBins = bins,
                    peakingGridWidth = if (wantPeak) gridW else 0,
                    peakingGridHeight = if (wantPeak) gridH else 0,
                    peakingMask = mask,
                    rotationDegrees = image.imageInfo.rotationDegrees
                )
            )
        } finally {
            image.close()
        }
    }

    private fun computeLuminanceHistogram(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): FloatArray {
        val counts = IntArray(32)
        val step = if (width > 240) 4 else 2
        var maxCount = 1

        var y = 0
        while (y < height) {
            val rowOffset = y * rowStride
            var x = 0
            while (x < width) {
                val idx = rowOffset + x * pixelStride
                if (idx >= 0 && idx < buffer.limit()) {
                    val luma = buffer.get(idx).toInt() and 0xFF
                    val bin = (luma shr 3).coerceIn(0, 31)
                    val c = counts[bin] + 1
                    counts[bin] = c
                    if (c > maxCount) maxCount = c
                }
                x += step
            }
            y += step
        }

        return FloatArray(32) { i -> counts[i].toFloat() / maxCount.toFloat() }
    }

    private fun computeFocusPeakingMask(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        gridW: Int,
        gridH: Int
    ): BooleanArray {
        val mask = BooleanArray(gridW * gridH)
        if (width < 4 || height < 4) return mask
        val threshold = 48

        fun sample(gx: Int, gy: Int): Int {
            val x = (gx * (width - 1) / (gridW - 1)).coerceIn(0, width - 1)
            val y = (gy * (height - 1) / (gridH - 1)).coerceIn(0, height - 1)
            val idx = y * rowStride + x * pixelStride
            return if (idx in 0 until buffer.limit()) buffer.get(idx).toInt() and 0xFF else 0
        }

        for (gy in 1 until gridH - 1) {
            for (gx in 1 until gridW - 1) {
                val dx = abs(sample(gx + 1, gy) - sample(gx - 1, gy))
                val dy = abs(sample(gx, gy + 1) - sample(gx, gy - 1))
                if (dx + dy >= threshold) {
                    mask[gy * gridW + gx] = true
                }
            }
        }
        return mask
    }
}
