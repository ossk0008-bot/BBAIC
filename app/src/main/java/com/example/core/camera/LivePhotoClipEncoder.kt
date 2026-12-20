package com.example.core.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EncodedClipResult(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long
)

/**
 * Encodes captured Live Photo frames into a standards-compliant, playable H.264 MP4 clip.
 *
 * Root-cause fix for "Can't play this video":
 * 1. Uses deterministic ByteBuffer YUV420 (NV12 / I420) input with strictly monotonic
 *    presentationTimeUs instead of Canvas.lockCanvas() on MediaCodec's InputSurface
 *    (which fails or writes invalid PTS timestamps on many Snapdragon/MediaTek/Exynos codecs).
 * 2. Aligns width & height to multiples of 16 for universal hardware/software H.264 support.
 * 3. Validates the output MP4 (file size + MediaExtractor video track check) BEFORE inserting
 *    into MediaStore, and uses IS_PENDING = 1 -> 0 (API 29+) so 0-byte or corrupt MP4 rows
 *    are never exposed to VideoView or the device Gallery.
 */
object LivePhotoClipEncoder {

    private const val MIN_VALID_MP4_BYTES = 1024L
    private const val TIMEOUT_US = 10_000L

    suspend fun encodeToMediaStoreMp4(
        context: Context,
        frames: List<LivePhotoFrame>,
        baseDisplayName: String
    ): EncodedClipResult? = withContext(Dispatchers.Default) {
        if (frames.size < 2) return@withContext null

        val sortedFrames = frames.distinctBy { it.timestampMs }.sortedBy { it.timestampMs }
        if (sortedFrames.size < 2) return@withContext null

        val first = sortedFrames.first()
        val width = alignTo16(first.width, min = 160, max = 720)
        val height = alignTo16(first.height, min = 160, max = 720)

        val totalSpanMs = (sortedFrames.last().timestampMs - sortedFrames.first().timestampMs)
            .coerceAtLeast((sortedFrames.size * 66L).coerceAtLeast(600L))
        val avgFps = ((sortedFrames.size * 1000.0) / totalSpanMs).toInt().coerceIn(12, 30)
        val frameDurationUs = (1_000_000L / avgFps).coerceAtLeast(33_333L)

        val tempFile = File.createTempFile("bbaic_live_", ".mp4", context.cacheDir)
        try {
            val encoded = encodeWithByteBufferYuv(
                tempFile = tempFile,
                frames = sortedFrames,
                width = width,
                height = height,
                fps = avgFps,
                frameDurationUs = frameDurationUs
            ) || encodeWithInputSurfaceFallback(
                tempFile = tempFile,
                frames = sortedFrames,
                width = width,
                height = height,
                fps = avgFps,
                frameDurationUs = frameDurationUs
            )

            if (!encoded || !isPlayableMp4(tempFile)) {
                return@withContext null
            }

            val mp4Name = baseDisplayName.removeSuffix(".jpg").removeSuffix(".JPG") + "_LIVE.mp4"
            val durationMs = ((sortedFrames.size * frameDurationUs) / 1000L).coerceAtLeast(400L)
            val uri = writeTempMp4ToMediaStore(context, tempFile, mp4Name, durationMs)
                ?: return@withContext null

            EncodedClipResult(
                uri = uri,
                displayName = mp4Name,
                durationMs = durationMs
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    /**
     * Encodes frames into a validated temporary H.264 MP4 file (caller deletes when done).
     * Used by MotionPhotoWriter to embed the motion clip directly inside a single Motion Photo file.
     */
    suspend fun encodeToTempMp4(
        context: Context,
        frames: List<LivePhotoFrame>
    ): Pair<File, Long>? = withContext(Dispatchers.Default) {
        if (frames.size < 2) return@withContext null
        val sortedFrames = frames.distinctBy { it.timestampMs }.sortedBy { it.timestampMs }
        if (sortedFrames.size < 2) return@withContext null

        val first = sortedFrames.first()
        val width = alignTo16(first.width, min = 160, max = 720)
        val height = alignTo16(first.height, min = 160, max = 720)
        val totalSpanMs = (sortedFrames.last().timestampMs - sortedFrames.first().timestampMs)
            .coerceAtLeast((sortedFrames.size * 66L).coerceAtLeast(600L))
        val avgFps = ((sortedFrames.size * 1000.0) / totalSpanMs).toInt().coerceIn(12, 30)
        val frameDurationUs = (1_000_000L / avgFps).coerceAtLeast(33_333L)
        val durationMs = ((sortedFrames.size * frameDurationUs) / 1000L).coerceAtLeast(400L)

        val tempFile = File.createTempFile("bbaic_motion_", ".mp4", context.cacheDir)
        val encoded = encodeWithByteBufferYuv(
            tempFile = tempFile,
            frames = sortedFrames,
            width = width,
            height = height,
            fps = avgFps,
            frameDurationUs = frameDurationUs
        ) || encodeWithInputSurfaceFallback(
            tempFile = tempFile,
            frames = sortedFrames,
            width = width,
            height = height,
            fps = avgFps,
            frameDurationUs = frameDurationUs
        )

        if (!encoded || !isPlayableMp4(tempFile)) {
            runCatching { tempFile.delete() }
            return@withContext null
        }
        tempFile to durationMs
    }

    internal fun alignTo16(value: Int, min: Int = 160, max: Int = 640): Int {
        val clamped = value.coerceIn(min, max)
        return ((clamped + 8) / 16).coerceAtLeast(1) * 16
    }

    internal fun selectColorFormat(capabilities: MediaCodecInfo.CodecCapabilities): Pair<Int, Boolean>? {
        val formats = capabilities.colorFormats ?: return null
        // Prefer standard SemiPlanar (NV12) then Planar (I420) for deterministic packing
        return when {
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar to true
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar to false
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible to true
            else -> null
        }
    }

    private fun findAvcEncoder(requireByteBufferYuv: Boolean): Pair<String, Pair<Int, Boolean>>? {
        val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        // Prefer hardware encoders first, fall back to Google software AVC encoder if needed
        val ordered = codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
            .sortedBy { if (it.name.startsWith("OMX.google.", true) || it.name.startsWith("c2.android.", true)) 1 else 0 }

        for (info in ordered) {
            val caps = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull()
                ?: continue
            if (requireByteBufferYuv) {
                val chosen = selectColorFormat(caps) ?: continue
                return info.name to chosen
            } else {
                if (caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)) {
                    return info.name to (MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface to false)
                }
            }
        }
        return null
    }

    private fun encodeWithByteBufferYuv(
        tempFile: File,
        frames: List<LivePhotoFrame>,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long
    ): Boolean {
        val selected = findAvcEncoder(requireByteBufferYuv = true) ?: return false
        val (codecName, formatPair) = selected
        val (colorFormat, isSemiPlanar) = formatPair

        if (tempFile.exists()) tempFile.delete()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var samplesWritten = 0

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            }

            codec = MediaCodec.createByCodecName(codecName)
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (_: Exception) {
                // Retry without explicit profile constraint if vendor encoder prefers default profile
                val fallbackFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                    setInteger(MediaFormat.KEY_BIT_RATE, 1_800_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                codec.reset()
                codec.configure(fallbackFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            codec.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var lastPtsUs = -1L
            val bufferInfo = MediaCodec.BufferInfo()
            val argbPixels = IntArray(width * height)
            val yuvBuffer = ByteArray(width * height * 3 / 2)

            fun drain(endOfStream: Boolean) {
                val activeCodec = codec ?: return
                val activeMuxer = muxer ?: return
                var emptyRetries = 0
                while (true) {
                    val outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            emptyRetries++
                            if (!endOfStream || emptyRetries > 60) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = activeMuxer.addTrack(activeCodec.outputFormat)
                                activeMuxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            emptyRetries = 0
                            val encodedData = activeCodec.getOutputBuffer(outIdx)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (encodedData != null && bufferInfo.size > 0 && muxerStarted && !isConfig) {
                                // Enforce strictly monotonic PTS
                                if (bufferInfo.presentationTimeUs <= lastPtsUs) {
                                    bufferInfo.presentationTimeUs = lastPtsUs + frameDurationUs
                                }
                                lastPtsUs = bufferInfo.presentationTimeUs
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                activeMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                                samplesWritten++
                            }
                            activeCodec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            var queuedCount = 0
            for (frame in frames) {
                val decoded = BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size) ?: continue
                val scaled = if (decoded.width == width && decoded.height == height) {
                    decoded
                } else {
                    Bitmap.createScaledBitmap(decoded, width, height, true)
                }
                scaled.getPixels(argbPixels, 0, width, 0, 0, width, height)
                if (scaled !== decoded) scaled.recycle()
                decoded.recycle()

                encodeArgbToYuv420(argbPixels, yuvBuffer, width, height, isSemiPlanar)

                val inIdx = codec.dequeueInputBuffer(TIMEOUT_US * 3)
                if (inIdx >= 0) {
                    val inputBuf = codec.getInputBuffer(inIdx)
                    if (inputBuf != null) {
                        inputBuf.clear()
                        val copyLen = minOf(yuvBuffer.size, inputBuf.remaining())
                        inputBuf.put(yuvBuffer, 0, copyLen)
                        val ptsUs = queuedCount * frameDurationUs
                        codec.queueInputBuffer(inIdx, 0, copyLen, ptsUs, 0)
                        queuedCount++
                    }
                }
                drain(endOfStream = false)
            }

            if (queuedCount < 2) return false

            // Signal End-Of-Stream cleanly via input buffer
            var eosSent = false
            for (attempt in 0 until 20) {
                val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                if (inIdx >= 0) {
                    val ptsUs = queuedCount * frameDurationUs
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosSent = true
                    break
                }
                drain(endOfStream = false)
            }
            if (eosSent) {
                drain(endOfStream = true)
            }
            return muxerStarted && samplesWritten > 0
        } catch (_: Exception) {
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun encodeWithInputSurfaceFallback(
        tempFile: File,
        frames: List<LivePhotoFrame>,
        width: Int,
        height: Int,
        fps: Int,
        frameDurationUs: Long
    ): Boolean {
        if (tempFile.exists()) tempFile.delete()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var samplesWritten = 0

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var ptsIndex = 0L
            val bufferInfo = MediaCodec.BufferInfo()

            fun drain(endOfStream: Boolean) {
                if (endOfStream) runCatching { codec?.signalEndOfInputStream() }
                val activeCodec = codec ?: return
                val activeMuxer = muxer ?: return
                var emptyRetries = 0
                while (true) {
                    val outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            emptyRetries++
                            if (!endOfStream || emptyRetries > 50) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = activeMuxer.addTrack(activeCodec.outputFormat)
                                activeMuxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            emptyRetries = 0
                            val encodedData = activeCodec.getOutputBuffer(outIdx)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (encodedData != null && bufferInfo.size > 0 && muxerStarted && !isConfig) {
                                // Replace unreliable monotonic surface timestamps with clean deterministic PTS
                                bufferInfo.presentationTimeUs = ptsIndex * frameDurationUs
                                ptsIndex++
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                activeMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                                samplesWritten++
                            }
                            activeCodec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in frames) {
                val bmp = BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size) ?: continue
                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    canvas.drawBitmap(bmp, null, Rect(0, 0, width, height), null)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                    bmp.recycle()
                }
                drain(endOfStream = false)
            }
            drain(endOfStream = true)
            inputSurface.release()
            return muxerStarted && samplesWritten > 0
        } catch (_: Exception) {
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    /**
     * Converts packed ARGB pixels into either NV12 (semi-planar: Y plane + interleaved UV)
     * or I420 (planar: Y plane + U plane + V plane) using BT.601 studio swing math.
     */
    internal fun encodeArgbToYuv420(
        argb: IntArray,
        out: ByteArray,
        width: Int,
        height: Int,
        semiPlanarNv12: Boolean
    ) {
        val frameSize = width * height
        var yIndex = 0
        var uvIndex = frameSize
        var vIndex = frameSize + frameSize / 4

        for (j in 0 until height) {
            for (i in 0 until width) {
                val pixel = argb[yIndex]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = y.coerceIn(0, 255).toByte()

                if (j % 2 == 0 && i % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    if (semiPlanarNv12) {
                        out[uvIndex++] = u.coerceIn(0, 255).toByte()
                        out[uvIndex++] = v.coerceIn(0, 255).toByte()
                    } else {
                        out[uvIndex++] = u.coerceIn(0, 255).toByte()
                        out[vIndex++] = v.coerceIn(0, 255).toByte()
                    }
                }
            }
        }
    }

    internal fun isPlayableMp4(file: File): Boolean {
        if (!file.exists() || file.length() < MIN_VALID_MP4_BYTES) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var hasVideoTrack = false
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    hasVideoTrack = true
                    break
                }
            }
            hasVideoTrack
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun writeTempMp4ToMediaStore(
        context: Context,
        tempFile: File,
        displayName: String,
        durationMs: Long
    ): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.DURATION, durationMs)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/BBAIC")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("Null output stream")
            out.use { stream ->
                tempFile.inputStream().use { inp -> inp.copyTo(stream) }
                stream.flush()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } else {
                MediaScannerConnection.scanFile(context, arrayOf(tempFile.absolutePath), arrayOf("video/mp4"), null)
            }
            uri
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }
}
