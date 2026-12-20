package com.example.core.media

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.camera.LivePhotoClipEncoder
import com.example.core.camera.MotionPhotoWriter
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ShareFormatMode(val label: String) {
    REAL_LIVE("Real Live"),
    MP4_VIDEO("MP4 Video")
}

enum class ShareDestination(
    val label: String,
    val candidatePackages: List<String>
) {
    TIKTOK(
        label = "TikTok",
        candidatePackages = listOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill"
        )
    ),
    INSTAGRAM(
        label = "Instagram",
        candidatePackages = listOf("com.instagram.android")
    ),
    FACEBOOK(
        label = "Facebook",
        candidatePackages = listOf("com.facebook.katana")
    ),
    SYSTEM_SHEET(
        label = "More",
        candidatePackages = emptyList()
    )
}

sealed interface ShareLaunchResult {
    data class Launched(
        val destination: ShareDestination,
        val fallbackToChooser: Boolean,
        val message: String
    ) : ShareLaunchResult

    data class Unavailable(val message: String) : ShareLaunchResult
}

data class ResolvedSharePayload(
    val uri: Uri,
    val mimeType: String,
    val isMotionVideo: Boolean
)

/**
 * Coordinates motion-preserving social sharing for BBAIC Live Photos and videos.
 *
 * Why MP4 extraction is used for social apps:
 * - TikTok, Instagram, and Facebook on Android ignore Android Motion Photo XMP containers over
 *   ACTION_SEND image intents and flatten them into static photos.
 * - BBAIC keeps the genuine Motion Photo 1.0 container untouched in DCIM/BBAIC and resolves
 *   (or extracts via MotionPhotoWriter) its playable H.264 MP4 track into a scoped FileProvider
 *   cache strictly at share time, granting temporary read permission with FLAG_GRANT_READ_URI_PERMISSION.
 */
object SocialShareManager {

    const val SHARE_CACHE_DIR_NAME = "shared_motion"
    const val DEFAULT_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L // 24 hours

    fun getShareCacheDir(context: Context): File =
        File(context.cacheDir, SHARE_CACHE_DIR_NAME).apply { mkdirs() }

    /**
     * Deletes extracted temporary share clips older than [maxAgeMs] to keep storage lean.
     */
    fun pruneExpiredShareCache(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = DEFAULT_CACHE_MAX_AGE_MS
    ): Int {
        val dir = File(context.cacheDir, SHARE_CACHE_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return 0
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (nowMs - file.lastModified()) > maxAgeMs) {
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    removed++
                }
            }
        }
        return removed
    }

    /**
     * Checks package visibility strictly for the apps declared inside AndroidManifest <queries>.
     */
    fun findInstalledPackage(
        context: Context,
        destination: ShareDestination
    ): String? {
        if (destination.candidatePackages.isEmpty()) return null
        val pm = context.packageManager
        return destination.candidatePackages.firstOrNull { pkg ->
            isPackageInstalled(pm, pkg)
        }
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)

    /**
     * Builds a standards-compliant ACTION_SEND Intent with ClipData read permission grant.
     */
    fun buildShareIntent(
        uri: Uri,
        mimeType: String,
        targetPackage: String? = null,
        chooserTitle: String = "Share Live Photo"
    ): Intent {
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
        }
        return if (!targetPackage.isNullOrBlank()) {
            baseIntent
        } else {
            Intent.createChooser(baseIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    /**
     * Resolves a shareable URI preserving motion whenever possible:
     * - VIDEO -> primary MP4 URI.
     * - LIVE_PHOTO -> paired sidecar MP4 URI, OR extracts embedded MP4 from single-file
     *   MVIMG_*.jpg Motion Photo into cache/shared_motion and exposes it via FileProvider.
     * - PHOTO -> primary image URI.
     */
    suspend fun resolveSharePayload(
        context: Context,
        item: MediaItemModel,
        formatMode: ShareFormatMode = ShareFormatMode.REAL_LIVE
    ): ResolvedSharePayload? = withContext(Dispatchers.IO) {
        pruneExpiredShareCache(context)

        when (item.mediaType) {
            MediaType.VIDEO -> ResolvedSharePayload(
                uri = Uri.parse(item.uriString),
                mimeType = "video/mp4",
                isMotionVideo = true
            )

            MediaType.PHOTO -> ResolvedSharePayload(
                uri = Uri.parse(item.uriString),
                mimeType = item.mimeType.ifBlank { "image/jpeg" },
                isMotionVideo = false
            )

            MediaType.LIVE_PHOTO -> {
                if (formatMode == ShareFormatMode.REAL_LIVE) {
                    return@withContext ResolvedSharePayload(
                        uri = Uri.parse(item.uriString),
                        mimeType = item.mimeType.ifBlank { "image/jpeg" },
                        isMotionVideo = false
                    )
                }

                // MP4_VIDEO mode: prefer already-persisted sidecar MP4 (e.g., HEIC + paired MP4)
                val sidecar = item.motionClipUriString
                if (!sidecar.isNullOrBlank()) {
                    val sidecarUri = Uri.parse(sidecar)
                    val readable = runCatching {
                        context.contentResolver.openAssetFileDescriptor(sidecarUri, "r")?.use { true } ?: false
                    }.getOrDefault(false)
                    if (readable) {
                        return@withContext ResolvedSharePayload(
                            uri = sidecarUri,
                            mimeType = "video/mp4",
                            isMotionVideo = true
                        )
                    }
                }

                // 2. Otherwise extract embedded MP4 from single-file Google Motion Photo (.jpg)
                val extracted = MotionPhotoWriter.extractEmbeddedMp4ToCache(
                    context = context,
                    motionPhotoUri = Uri.parse(item.uriString)
                ) ?: return@withContext null

                if (!LivePhotoClipEncoder.isPlayableMp4(extracted)) return@withContext null

                val shareFile = copyToShareCache(context, extracted, item.displayName) ?: return@withContext null
                val contentUri = runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        shareFile
                    )
                }.getOrNull() ?: return@withContext null

                ResolvedSharePayload(
                    uri = contentUri,
                    mimeType = "video/mp4",
                    isMotionVideo = true
                )
            }
        }
    }

    /**
     * Copies an extracted MP4 into the FileProvider-scoped cache/shared_motion directory.
     */
    fun copyToShareCache(
        context: Context,
        sourceFile: File,
        displayNameHint: String
    ): File? = runCatching {
        val dir = getShareCacheDir(context)
        val safeBase = displayNameHint
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(40)
            .ifBlank { "BBAIC_LIVE" }
        val target = File(dir, "${safeBase}_share.mp4")
        sourceFile.inputStream().use { inp ->
            target.outputStream().use { out ->
                inp.copyTo(out)
                out.flush()
            }
        }
        target.setLastModified(System.currentTimeMillis())
        target
    }.getOrNull()

    /**
     * Prepares the playable motion MP4 and launches the selected social app (or falls back
     * seamlessly to the Android system Share Sheet if the target app isn't installed).
     */
    suspend fun shareItem(
        context: Context,
        item: MediaItemModel,
        destination: ShareDestination,
        formatMode: ShareFormatMode = ShareFormatMode.REAL_LIVE
    ): ShareLaunchResult {
        val payload = resolveSharePayload(context, item, formatMode)
            ?: return ShareLaunchResult.Unavailable(
                "No playable motion clip found — re-shoot in LIVE mode or switch to Real Live."
            )

        val installedPkg = findInstalledPackage(context, destination)
        val shouldFallback = destination != ShareDestination.SYSTEM_SHEET && installedPkg == null
        val effectivePkg = if (destination == ShareDestination.SYSTEM_SHEET) null else installedPkg

        val title = when {
            payload.isMotionVideo -> "Share Motion Clip (${destination.label})"
            item.mediaType == MediaType.LIVE_PHOTO -> "Share Real Live Photo (${destination.label})"
            else -> "Share Photo"
        }

        val intent = buildShareIntent(
            uri = payload.uri,
            mimeType = payload.mimeType,
            targetPackage = effectivePkg,
            chooserTitle = title
        )

        val launchedDirect = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        if (launchedDirect) {
            val formatTag = when {
                payload.isMotionVideo -> "MP4"
                item.mediaType == MediaType.LIVE_PHOTO -> "Real Live (${item.captureFormat})"
                else -> "photo"
            }
            val msg = when {
                destination == ShareDestination.SYSTEM_SHEET -> "Opened Share Sheet ($formatTag)"
                shouldFallback -> "${destination.label} not installed — opened Share Sheet ($formatTag)"
                else -> "Opening ${destination.label} with $formatTag…"
            }
            return ShareLaunchResult.Launched(
                destination = destination,
                fallbackToChooser = shouldFallback,
                message = msg
            )
        }

        // Last-resort fallback to system Share Sheet if targeted launch threw ActivityNotFoundException
        val chooserIntent = buildShareIntent(
            uri = payload.uri,
            mimeType = payload.mimeType,
            targetPackage = null,
            chooserTitle = title
        )
        return runCatching {
            context.startActivity(chooserIntent)
            ShareLaunchResult.Launched(
                destination = destination,
                fallbackToChooser = true,
                message = "${destination.label} couldn't accept directly — opened Share Sheet"
            )
        }.getOrElse {
            ShareLaunchResult.Unavailable("No app available to share this file.")
        }
    }

    /**
     * Saves a standalone playable MP4 copy of a Live Photo directly into DCIM/BBAIC so users
     * can also pick it straight from Recents inside TikTok, Instagram, or Facebook.
     */
    suspend fun saveStandaloneMp4Copy(
        context: Context,
        item: MediaItemModel
    ): String? = withContext(Dispatchers.IO) {
        if (item.mediaType != MediaType.LIVE_PHOTO) return@withContext null

        val sourceStreamProvider: (() -> java.io.InputStream?)? = when {
            !item.motionClipUriString.isNullOrBlank() -> {
                val clipUri = Uri.parse(item.motionClipUriString)
                ({ context.contentResolver.openInputStream(clipUri) })
            }
            else -> {
                val extracted = MotionPhotoWriter.extractEmbeddedMp4ToCache(
                    context = context,
                    motionPhotoUri = Uri.parse(item.uriString)
                ) ?: return@withContext null
                ({ extracted.inputStream() })
            }
        }

        val openStream = sourceStreamProvider ?: return@withContext null
        val safeBase = item.displayName
            .substringBeforeLast('.')
            .removePrefix("MVIMG_")
            .removeSuffix("_LIVE")
            .ifBlank { "BBAIC_${System.currentTimeMillis()}" }
        val fileName = "${safeBase}_VIDEO.mp4"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (item.durationMs > 0L) {
                put(MediaStore.Video.Media.DURATION, item.durationMs)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/BBAIC")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val destUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            val input = openStream() ?: throw IllegalStateException("Null MP4 input stream")
            input.use { inp ->
                val out = resolver.openOutputStream(destUri) ?: throw IllegalStateException("Null output stream")
                out.use { stream ->
                    inp.copyTo(stream)
                    stream.flush()
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    destUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
            } else {
                MediaScannerConnection.scanFile(context, arrayOf(destUri.path ?: ""), arrayOf("video/mp4"), null)
            }
            fileName
        } catch (_: Exception) {
            runCatching { resolver.delete(destUri, null, null) }
            null
        }
    }
}
