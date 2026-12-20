package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.media.ShareDestination
import com.example.core.media.SocialShareManager
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Pinned to 36 for Robolectric 4.16.1
class BbaicSocialShareTest {

    @Test
    fun `share destinations declare exact play-safe package lists`() {
        assertTrue(ShareDestination.TIKTOK.candidatePackages.contains("com.zhiliaoapp.musically"))
        assertTrue(ShareDestination.TIKTOK.candidatePackages.contains("com.ss.android.ugc.trill"))
        assertEquals(listOf("com.instagram.android"), ShareDestination.INSTAGRAM.candidatePackages)
        assertEquals(listOf("com.facebook.katana"), ShareDestination.FACEBOOK.candidatePackages)
        assertTrue(ShareDestination.SYSTEM_SHEET.candidatePackages.isEmpty())
    }

    @Test
    fun `buildShareIntent sets video mp4 mime, stream extra, clipData, and read permission grant`() {
        val uri = Uri.parse("content://com.example.fileprovider/shared_motion/clip.mp4")
        val targeted = SocialShareManager.buildShareIntent(
            uri = uri,
            mimeType = "video/mp4",
            targetPackage = "com.instagram.android",
            chooserTitle = "Share Motion Clip"
        )
        assertEquals(Intent.ACTION_SEND, targeted.action)
        assertEquals("video/mp4", targeted.type)
        assertEquals("com.instagram.android", targeted.`package`)
        assertEquals(uri, targeted.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertNotNull(targeted.clipData)
        assertTrue((targeted.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val chooser = SocialShareManager.buildShareIntent(
            uri = uri,
            mimeType = "video/mp4",
            targetPackage = null,
            chooserTitle = "Share Motion Clip"
        )
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue((chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    @Test
    fun `findInstalledPackage detects installed apps and returns null otherwise`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNull(SocialShareManager.findInstalledPackage(context, ShareDestination.TIKTOK))
        assertNull(SocialShareManager.findInstalledPackage(context, ShareDestination.INSTAGRAM))
        assertNull(SocialShareManager.findInstalledPackage(context, ShareDestination.FACEBOOK))

        val shadowPm = shadowOf(context.packageManager)
        val info = PackageInfo().apply { packageName = "com.ss.android.ugc.trill" }
        shadowPm.installPackage(info)

        assertEquals(
            "com.ss.android.ugc.trill",
            SocialShareManager.findInstalledPackage(context, ShareDestination.TIKTOK)
        )
        assertNull(SocialShareManager.findInstalledPackage(context, ShareDestination.SYSTEM_SHEET))
    }

    @Test
    fun `copyToShareCache sanitizes filenames and pruneExpiredShareCache deletes only old clips`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File.createTempFile("src_clip_", ".mp4", context.cacheDir)
        try {
            source.writeBytes(ByteArray(2048) { 7 })
            val copied = SocialShareManager.copyToShareCache(context, source, "MVIMG:2026/test live!.jpg")
            assertNotNull(copied)
            assertTrue(copied!!.exists())
            assertTrue(copied.name.endsWith("_share.mp4"))
            assertFalse(copied.name.contains(":"))
            assertFalse(copied.name.contains("/"))

            val cacheDir = SocialShareManager.getShareCacheDir(context)
            val staleFile = File(cacheDir, "stale_old_share.mp4").apply {
                writeBytes(ByteArray(64) { 1 })
                setLastModified(1_000L)
            }
            val nowMs = 1_000L + SocialShareManager.DEFAULT_CACHE_MAX_AGE_MS + 10_000L
            copied.setLastModified(nowMs - 5_000L)

            val pruned = SocialShareManager.pruneExpiredShareCache(context, nowMs = nowMs)
            assertEquals(1, pruned)
            assertFalse(staleFile.exists())
            assertTrue(copied.exists())
        } finally {
            source.delete()
        }
    }

    @Test
    fun `resolveSharePayload returns expected mime types for video and photo items`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val videoItem = MediaItemModel(
            id = 1L,
            uriString = "content://media/external/video/media/42",
            displayName = "BBAIC_VID.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
            captureFormat = "MP4",
            width = 1920,
            height = 1080,
            durationMs = 3000L,
            sizeBytes = 1024L,
            cameraId = "0",
            iso = null,
            exposureTimeNs = null,
            focalLengthMm = null,
            isFavorite = false,
            isOwnedByApp = true,
            createdAtMs = 1L
        )
        val videoPayload = SocialShareManager.resolveSharePayload(context, videoItem)
        assertNotNull(videoPayload)
        assertEquals("video/mp4", videoPayload!!.mimeType)
        assertTrue(videoPayload.isMotionVideo)

        val photoItem = videoItem.copy(
            id = 2L,
            uriString = "content://media/external/images/media/99",
            displayName = "BBAIC_PHOTO.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.PHOTO,
            captureFormat = "JPEG",
            durationMs = 0L
        )
        val photoPayload = SocialShareManager.resolveSharePayload(context, photoItem)
        assertNotNull(photoPayload)
        assertEquals("image/jpeg", photoPayload!!.mimeType)
        assertFalse(photoPayload.isMotionVideo)
    }

    @Test
    fun `resolveSharePayload respects REAL_LIVE vs MP4_VIDEO toggle for live photos`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val liveItem = MediaItemModel(
            id = 3L,
            uriString = "content://media/external/images/media/123",
            displayName = "MVIMG_20261219_120000.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.LIVE_PHOTO,
            captureFormat = "LIVE JPG",
            width = 1920,
            height = 1080,
            durationMs = 3000L,
            sizeBytes = 4096L,
            cameraId = "0",
            iso = null,
            exposureTimeNs = null,
            focalLengthMm = null,
            isFavorite = false,
            isOwnedByApp = true,
            createdAtMs = 1L,
            motionClipUriString = null
        )

        val realLivePayload = SocialShareManager.resolveSharePayload(
            context = context,
            item = liveItem,
            formatMode = com.example.core.media.ShareFormatMode.REAL_LIVE
        )
        assertNotNull(realLivePayload)
        assertEquals("image/jpeg", realLivePayload!!.mimeType)
        assertFalse(realLivePayload.isMotionVideo)
        assertEquals(liveItem.uriString, realLivePayload.uri.toString())

        val mp4FallbackPayload = SocialShareManager.resolveSharePayload(
            context = context,
            item = liveItem,
            formatMode = com.example.core.media.ShareFormatMode.MP4_VIDEO
        )
        // Without a real backing Motion Photo file in Robolectric, MP4 extraction cleanly returns null
        assertNull(mp4FallbackPayload)
    }
}

