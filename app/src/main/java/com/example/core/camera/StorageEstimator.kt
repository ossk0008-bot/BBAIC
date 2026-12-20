package com.example.core.camera

import android.os.Environment
import android.os.StatFs
import com.example.domain.model.StorageEstimate
import com.example.domain.model.VideoQualityOption

/**
 * Queries real available storage bytes from StatFs and calculates conservative
 * remaining video recording duration for the selected bitrate profile.
 */
object StorageEstimator {
    fun estimate(quality: VideoQualityOption, availableBytesOverride: Long? = null): StorageEstimate {
        val availableBytes = availableBytesOverride ?: runCatching {
            val dir = Environment.getExternalStorageDirectory()
            val stat = StatFs(dir.path)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(0L)

        val bytesPerMinute = (quality.estimatedMbps * 1_000_000L / 8L) * 60L
        val minutes = if (bytesPerMinute > 0L && availableBytes > 0L) {
            (availableBytes / bytesPerMinute).toInt().coerceAtLeast(0)
        } else {
            0
        }
        return StorageEstimate(
            availableBytes = availableBytes,
            estimatedMinutesRemaining = minutes
        )
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.0f MB", bytes / 1_048_576.0)
            bytes > 0L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
            else -> "0 MB"
        }
    }
}
