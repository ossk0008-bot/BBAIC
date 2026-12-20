package com.example.core.media

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.data.local.MediaItemDao
import com.example.data.local.MediaItemEntity
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Connects BBAIC cleanly with the Android device gallery (Google Photos / System Gallery)
 * while staying strictly compliant with Google Play Developer Policy:
 *
 * - Never requests broad storage permissions (READ_EXTERNAL_STORAGE / READ_MEDIA_*).
 * - Syncs app-owned captures from Pictures/BBAIC and Movies/BBAIC via MediaStore (API 29+ zero-perm).
 * - Uses Android Photo Picker (PickVisualMedia / PickMultipleVisualMedia) for external gallery items.
 * - Launches system Gallery via standard ACTION_VIEW / CATEGORY_APP_GALLERY intents.
 */
object DeviceGalleryBridge {

    /**
     * Opens a single media item in the user's preferred device gallery app.
     */
    fun openItemInDeviceGallery(context: Context, uriString: String, mimeType: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType.ifBlank { "image/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "Open in Device Gallery").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }

    /**
     * Opens the device's system Gallery / Photos app so users can browse all phone albums.
     */
    fun openSystemGalleryApp(context: Context): Boolean {
        val galleryIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_APP_GALLERY)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(galleryIntent); true }.getOrDefault(false)) {
            return true
        }
        val fallback = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    /**
     * Requests persistable read permission for a Photo Picker URI when the provider allows it.
     */
    fun tryPersistReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    /**
     * Ensures MediaStore immediately indexes an app-saved file path on older APIs.
     */
    fun scanFile(context: Context, path: String, mimeType: String) {
        runCatching {
            MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
        }
    }

    /**
     * Syncs BBAIC-owned media from MediaStore (Pictures/BBAIC and Movies/BBAIC) into Room
     * so captures remain connected with the device gallery across reinstalls/refreshes.
     * Requires zero runtime storage permissions on API 29+.
     */
    suspend fun syncAppOwnedMediaFromMediaStore(
        context: Context,
        dao: MediaItemDao,
        existingUris: Set<String>
    ): Int = withContext(Dispatchers.IO) {
        var added = 0
        val resolver = context.contentResolver

        // 1. Sync Pictures/BBAIC
        runCatching {
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.MIME_TYPE)
                add(MediaStore.Images.Media.WIDTH)
                add(MediaStore.Images.Media.HEIGHT)
                add(MediaStore.Images.Media.SIZE)
                add(MediaStore.Images.Media.DATE_ADDED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                    add(MediaStore.Images.Media.IS_PENDING)
                }
            }.toTypedArray()

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.IS_PENDING} = 0"
            } else {
                "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            }
            val args = arrayOf("%BBAIC%")

            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    val uriStr = uri.toString()
                    if (existingUris.contains(uriStr)) continue

                    val name = cursor.getString(nameCol) ?: "BBAIC_$id.jpg"
                    val mime = cursor.getString(mimeCol) ?: "image/jpeg"
                    val isLiveMotion = name.startsWith("MVIMG_", ignoreCase = true) ||
                        name.contains("_LIVE.", ignoreCase = true)
                    val format = when {
                        isLiveMotion && mime.contains("heic", ignoreCase = true) -> "LIVE HEIC"
                        isLiveMotion -> "LIVE JPG"
                        name.contains("_EDIT", ignoreCase = true) -> "EDIT"
                        name.contains("_LVL", ignoreCase = true) -> "JPEG LVL"
                        mime.contains("heic", ignoreCase = true) -> "HEIC"
                        else -> "JPEG"
                    }
                    dao.insert(
                        MediaItemEntity(
                            uriString = uriStr,
                            displayName = name,
                            mimeType = mime,
                            mediaType = if (isLiveMotion) MediaType.LIVE_PHOTO.name else MediaType.PHOTO.name,
                            captureFormat = format,
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            durationMs = 0L,
                            sizeBytes = cursor.getLong(sizeCol),
                            cameraId = null,
                            iso = null,
                            exposureTimeNs = null,
                            focalLengthMm = null,
                            isFavorite = false,
                            isOwnedByApp = true,
                            createdAtMs = cursor.getLong(dateCol) * 1000L
                        )
                    )
                    added++
                }
            }
        }

        // 2. Sync standalone Videos from Movies/BBAIC (exclude *_LIVE.mp4 helper clips)
        runCatching {
            val projection = buildList {
                add(MediaStore.Video.Media._ID)
                add(MediaStore.Video.Media.DISPLAY_NAME)
                add(MediaStore.Video.Media.MIME_TYPE)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
                add(MediaStore.Video.Media.DURATION)
                add(MediaStore.Video.Media.SIZE)
                add(MediaStore.Video.Media.DATE_ADDED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Video.Media.RELATIVE_PATH)
                    add(MediaStore.Video.Media.IS_PENDING)
                }
            }.toTypedArray()

            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.IS_PENDING} = 0"
            } else {
                "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
            }
            val args = arrayOf("%BBAIC%")

            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "BBAIC_$id.mp4"
                    if (name.contains("_LIVE.", ignoreCase = true)) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    val uriStr = uri.toString()
                    if (existingUris.contains(uriStr)) continue

                    val mime = cursor.getString(mimeCol) ?: "video/mp4"
                    dao.insert(
                        MediaItemEntity(
                            uriString = uriStr,
                            displayName = name,
                            mimeType = mime,
                            mediaType = MediaType.VIDEO.name,
                            captureFormat = "MP4",
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            durationMs = cursor.getLong(durCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            cameraId = null,
                            iso = null,
                            exposureTimeNs = null,
                            focalLengthMm = null,
                            isFavorite = false,
                            isOwnedByApp = true,
                            createdAtMs = cursor.getLong(dateCol) * 1000L
                        )
                    )
                    added++
                }
            }
        }

        added
    }
}
