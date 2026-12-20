package com.example.core.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.domain.model.PerformanceProfile
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque

data class LivePhotoFrame(
    val jpegBytes: ByteArray,
    val timestampMs: Long,
    val width: Int,
    val height: Int
)

/**
 * Maintains a genuine rolling in-memory pre-shutter ring buffer fed by CameraX ImageAnalysis,
 * and seamlessly appends post-shutter frames upon capture trigger.
 *
 * Uses bounded row/buffer reads so devices whose trailing Y/U/V rows omit padding bytes
 * never throw IndexOutOfBoundsException and silently drop frames.
 */
class LivePhotoBufferAnalyzer(
    private val profile: PerformanceProfile,
    private val onBufferUpdated: (frameCount: Int, spanMs: Long) -> Unit = { _, _ -> }
) : ImageAnalysis.Analyzer {

    private val lock = Any()
    private val preBuffer = ArrayDeque<LivePhotoFrame>()
    private var postCollecting = false
    private val postFrames = mutableListOf<LivePhotoFrame>()
    private var postDeadlineMs = 0L
    private var postCompleteCallback: ((List<LivePhotoFrame>) -> Unit)? = null
    private var preSnapshot: List<LivePhotoFrame> = emptyList()
    private var lastFrameMs = 0L

    private val maxPreFrames: Int = if (profile == PerformanceProfile.STANDARD) 18 else 22
    private val minIntervalMs: Long = if (profile == PerformanceProfile.STANDARD) 85L else 66L
    private val jpegQuality: Int = if (profile == PerformanceProfile.STANDARD) 76 else 84

    /**
     * Snapshots all pre-shutter buffered frames immediately and records post-shutter frames
     * for [postDurationMs] before invoking [onComplete] with the combined chronological clip.
     */
    fun triggerCaptureWindow(
        postDurationMs: Long = 1500L,
        onComplete: (List<LivePhotoFrame>) -> Unit
    ) {
        synchronized(lock) {
            preSnapshot = preBuffer.toList()
            postFrames.clear()
            postCollecting = true
            postDeadlineMs = System.currentTimeMillis() + postDurationMs
            postCompleteCallback = onComplete
        }
    }

    fun clear() {
        synchronized(lock) {
            preBuffer.clear()
            postFrames.clear()
            postCollecting = false
            postCompleteCallback = null
            preSnapshot = emptyList()
        }
    }

    override fun analyze(image: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastFrameMs < minIntervalMs) {
            image.close()
            return
        }
        lastFrameMs = now

        try {
            val frame = encodeImageProxyToJpegFrame(image, now, jpegQuality) ?: return
            var callbackToFire: ((List<LivePhotoFrame>) -> Unit)? = null
            var combinedToDeliver: List<LivePhotoFrame>? = null
            var count = 0
            var span = 0L

            synchronized(lock) {
                preBuffer.addLast(frame)
                while (preBuffer.size > maxPreFrames) {
                    preBuffer.removeFirst()
                }
                count = preBuffer.size
                span = if (count >= 2) preBuffer.last.timestampMs - preBuffer.first.timestampMs else 0L

                if (postCollecting) {
                    postFrames.add(frame)
                    if (now >= postDeadlineMs || postFrames.size >= maxPreFrames + 2) {
                        postCollecting = false
                        combinedToDeliver = (preSnapshot + postFrames)
                            .distinctBy { it.timestampMs }
                            .sortedBy { it.timestampMs }
                        callbackToFire = postCompleteCallback
                        postCompleteCallback = null
                        postFrames.clear()
                        preSnapshot = emptyList()
                    }
                }
            }

            onBufferUpdated(count, span)
            if (callbackToFire != null && combinedToDeliver != null) {
                callbackToFire.invoke(combinedToDeliver)
            }
        } finally {
            image.close()
        }
    }

    private fun encodeImageProxyToJpegFrame(
        image: ImageProxy,
        timestampMs: Long,
        quality: Int
    ): LivePhotoFrame? {
        return runCatching {
            val nv21 = yuv420ToNv21(image) ?: return null
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            val rawOut = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), quality, rawOut)
            val rawJpeg = rawOut.toByteArray()

            val rotation = image.imageInfo.rotationDegrees
            if (rotation == 0) {
                LivePhotoFrame(rawJpeg, timestampMs, image.width, image.height)
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return null
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                val outW = rotated.width
                val outH = rotated.height
                val out = ByteArrayOutputStream()
                rotated.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (rotated !== bmp) rotated.recycle()
                bmp.recycle()
                LivePhotoFrame(out.toByteArray(), timestampMs, outW, outH)
            }
        }.getOrNull()
    }

    private fun yuv420ToNv21(image: ImageProxy): ByteArray? {
        if (image.planes.size < 3) return null
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val width = image.width
        val height = image.height
        val nv21 = ByteArray(width * height + (width * height / 2))

        val yBuf = yPlane.buffer.duplicate().apply { rewind() }
        val uBuf = uPlane.buffer.duplicate().apply { rewind() }
        val vBuf = vPlane.buffer.duplicate().apply { rewind() }

        val yLimit = yBuf.limit()
        val uLimit = uBuf.limit()
        val vLimit = vBuf.limit()

        // Copy Y plane row by row with strict bounds checks
        var pos = 0
        for (row in 0 until height) {
            val rowStart = row * yPlane.rowStride
            for (col in 0 until width) {
                val idx = rowStart + col * yPlane.pixelStride
                if (idx >= yLimit) return null
                nv21[pos++] = yBuf.get(idx)
            }
        }

        // Interleave V and U planes (NV21 = YYYYYYYY VUVU)
        val chromaHeight = height / 2
        val chromaWidth = width / 2
        for (row in 0 until chromaHeight) {
            val vRow = row * vPlane.rowStride
            val uRow = row * uPlane.rowStride
            for (col in 0 until chromaWidth) {
                val vIdx = vRow + col * vPlane.pixelStride
                val uIdx = uRow + col * uPlane.pixelStride
                nv21[pos++] = if (vIdx < vLimit) vBuf.get(vIdx) else 128.toByte()
                nv21[pos++] = if (uIdx < uLimit) uBuf.get(uIdx) else 128.toByte()
            }
        }
        return nv21
    }

    companion object {
        /**
         * Pure helper for deterministic JVM tests verifying ring-buffer trimming logic.
         */
        fun trimWindow(frames: List<LivePhotoFrame>, maxSize: Int): List<LivePhotoFrame> {
            return if (frames.size <= maxSize) frames else frames.takeLast(maxSize.coerceAtLeast(0))
        }
    }
}
