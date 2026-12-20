package com.example.feature.gallery

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.camera.MotionPhotoWriter
import com.example.core.media.DeviceGalleryBridge
import com.example.domain.model.MediaItemModel
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.TechnicalSlate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class KeyFrameOption(
    val timestampMs: Long,
    val bitmap: Bitmap
)

/**
 * iOS-style Key-Frame Cover Picker for Live Photos:
 * Extracts crisp candidate frames from the Live Photo's embedded/sidecar MP4 clip,
 * displays a scrollable amber-gold filmstrip, and saves the chosen key frame non-destructively
 * to DCIM/BBAIC as a standalone JPEG still photo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivePhotoKeyFrameSheet(
    item: MediaItemModel,
    onSaved: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var frames by remember { mutableStateOf<List<KeyFrameOption>>(emptyList()) }
    var selectedIdx by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id, item.uriString) {
        isLoading = true
        errorMessage = null
        val loaded = extractCandidateKeyFrames(context, item, targetCount = 8)
        if (loaded.isEmpty()) {
            errorMessage = "Could not read motion frames from this Live Photo."
        } else {
            frames = loaded
            selectedIdx = loaded.size / 2
        }
        isLoading = false
    }

    DisposableEffect(Unit) {
        onDispose {
            frames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CharcoalSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.keyframe_picker_title), style = MaterialTheme.typography.headlineSmall, color = OpticalWhite)
            Text(stringResource(R.string.keyframe_picker_subtitle), style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(OledBlack, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AmberGold)
                    }
                }
                errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .background(OledBlack, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(errorMessage!!, style = MaterialTheme.typography.bodySmall, color = StatusAlert)
                    }
                }
                frames.isNotEmpty() -> {
                    val active = frames[selectedIdx.coerceIn(frames.indices)]
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(OledBlack),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = active.bitmap.asImageBitmap(),
                            contentDescription = "Selected key frame",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Surface(
                            color = OledBlack.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, AmberGold),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.2fs", active.timestampMs / 1000f),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Filmstrip selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        frames.forEachIndexed { idx, frame ->
                            val isSelected = idx == selectedIdx
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { selectedIdx = idx }
                                    .testTag("keyframe_thumb_$idx")
                            ) {
                                Image(
                                    bitmap = frame.bitmap.asImageBitmap(),
                                    contentDescription = "Frame ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(62.dp)
                                        .height(62.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) AmberGold else HairlineBorder,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1fs", frame.timestampMs / 1000f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) AmberGold else TechnicalSlate
                                )
                            }
                        }
                    }

                    Button(
                        enabled = !isSaving,
                        onClick = {
                            scope.launch {
                                isSaving = true
                                val savedName = saveKeyFrameAsJpeg(context, active.bitmap)
                                isSaving = false
                                if (savedName != null) {
                                    onSaved(savedName)
                                } else {
                                    errorMessage = "Could not save cover frame to DCIM/BBAIC."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_keyframe_cover_button")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(color = OledBlack, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text(stringResource(R.string.keyframe_save_cta), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun extractCandidateKeyFrames(
    context: Context,
    item: MediaItemModel,
    targetCount: Int
): List<KeyFrameOption> = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        val sidecar = item.motionClipUriString
        if (!sidecar.isNullOrBlank() && sidecar != item.uriString) {
            retriever.setDataSource(context, Uri.parse(sidecar))
        } else {
            val extracted = MotionPhotoWriter.extractEmbeddedMp4ToCache(context, Uri.parse(item.uriString))
                ?: return@withContext emptyList()
            retriever.setDataSource(extracted.absolutePath)
        }

        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()
            ?.coerceAtLeast(300L)
            ?: item.durationMs.coerceAtLeast(300L)

        val count = targetCount.coerceIn(3, 10)
        val out = mutableListOf<KeyFrameOption>()
        for (i in 0 until count) {
            val fraction = if (count == 1) 0.5f else i.toFloat() / (count - 1).toFloat()
            val tsMs = (durationMs * fraction).toLong()
            val bmp = retriever.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            if (bmp != null) {
                out += KeyFrameOption(timestampMs = tsMs, bitmap = bmp)
            }
        }
        out
    } catch (_: Exception) {
        emptyList()
    } finally {
        runCatching { retriever.release() }
    }
}

private suspend fun saveKeyFrameAsJpeg(
    context: Context,
    bitmap: Bitmap
): String? = withContext(Dispatchers.IO) {
    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val fileName = "BBAIC_${ts}_COVER.jpg"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/BBAIC")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
    try {
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.flush()
        } ?: throw IllegalStateException("Null output stream")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } else {
            DeviceGalleryBridge.scanFile(context, uri.path ?: "", "image/jpeg")
        }
        fileName
    } catch (_: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        null
    }
}
