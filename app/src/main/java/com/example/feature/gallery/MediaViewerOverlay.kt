package com.example.feature.gallery

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.AsyncImage
import com.example.R
import com.example.core.media.DeviceGalleryBridge
import com.example.core.media.ShareDestination
import com.example.core.media.ShareFormatMode
import com.example.core.media.ShareLaunchResult
import com.example.core.media.SocialShareManager
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.TechnicalSlate
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerOverlay(
    items: List<MediaItemModel>,
    initialIndex: Int,
    viewerMessage: String?,
    onSelectItem: (MediaItemModel) -> Unit,
    onToggleFavorite: (MediaItemModel) -> Unit,
    onDelete: (MediaItemModel) -> Unit,
    onSaveLeveledCopy: (item: MediaItemModel, angleDegrees: Float, autoCrop: Boolean) -> Unit,
    onCoverSaved: (fileName: String) -> Unit,
    onOpenEditor: (MediaItemModel) -> Unit,
    onAnalyzeWithAi: (MediaItemModel) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial) { items.size }
    val currentPage = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val item = items[currentPage]

    var confirmDelete by remember { mutableStateOf(false) }
    var showStraightenSheet by remember { mutableStateOf(false) }
    var showKeyFrameSheet by remember { mutableStateOf(false) }
    var shareFormatMode by remember { mutableStateOf(ShareFormatMode.REAL_LIVE) }
    var preparingShare by remember { mutableStateOf<ShareDestination?>(null) }
    var isSavingMp4Copy by remember { mutableStateOf(false) }
    var shareStatusText by remember(item.id) { mutableStateOf<String?>(null) }
    var shareStatusIsError by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        onSelectItem(item)
    }

    val isLivePhoto = item.mediaType == MediaType.LIVE_PHOTO
    val isVideo = item.mediaType == MediaType.VIDEO

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // iOS Photos-style swipeable HorizontalPager
        HorizontalPager(
            state = pagerState,
            key = { page -> items.getOrNull(page)?.id ?: page.toLong() },
            modifier = Modifier
                .fillMaxSize()
                .testTag("media_viewer_pager")
        ) { page ->
            val pageItem = items[page]
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                when (pageItem.mediaType) {
                    MediaType.VIDEO -> {
                        SafeVideoPlayer(
                            videoUriString = pageItem.uriString,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    MediaType.LIVE_PHOTO -> {
                        LivePhotoPlayer(
                            stillUriString = pageItem.uriString,
                            clipUriString = pageItem.motionClipUriString,
                            displayName = pageItem.displayName,
                            autoPlayPeek = pagerState.currentPage == page,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    MediaType.PHOTO -> {
                        AsyncImage(
                            model = pageItem.uriString.toUri(),
                            contentDescription = pageItem.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Top controls with X / N counter pill
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(HudScrim)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("viewer_back_button")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = OpticalWhite)
                }
                if (items.size > 1) {
                    Surface(
                        color = CharcoalSurface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.testTag("viewer_page_counter")
                    ) {
                        Text(
                            text = "${currentPage + 1} / ${items.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberGold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Row {
                IconButton(
                    onClick = { DeviceGalleryBridge.openItemInDeviceGallery(context, item.uriString, item.mimeType) },
                    modifier = Modifier.testTag("open_in_device_gallery_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = stringResource(R.string.gallery_open_in_device),
                        tint = OpticalWhite
                    )
                }
                IconButton(onClick = { onToggleFavorite(item) }, modifier = Modifier.testTag("viewer_favorite_button")) {
                    Icon(
                        imageVector = if (item.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(R.string.cd_favorite),
                        tint = if (item.isFavorite) AmberGold else OpticalWhite
                    )
                }
                IconButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("viewer_delete_button")) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.cd_delete_media), tint = StatusAlert)
                }
            }
        }

        // Metadata + Actions footer
        Surface(
            color = HudScrim,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                viewerMessage?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = StatusSupported)
                }

                Text(item.displayName, style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                val metaParts = buildList {
                    add(item.captureFormat)
                    if (isLivePhoto && item.isOwnedByApp) add(stringResource(R.string.viewer_saved_in_dcim))
                    if (item.width > 0 && item.height > 0) add("${item.width}×${item.height}")
                    item.iso?.let { add("ISO $it") }
                    item.capturedRollDegrees?.let {
                        add(String.format(Locale.US, "Roll %+.1f°", it))
                    }
                    if (item.durationMs > 0L) add(String.format(Locale.US, "%.1fs", item.durationMs / 1000f))
                }
                Text(metaParts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = AmberGold)

                if (isLivePhoto) {
                    Text(
                        text = stringResource(R.string.live_photo_pipeline_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = TechnicalSlate
                    )
                }

                // Quick Share with Real Live vs MP4 toggle (TikTok, Instagram, Facebook, Share Sheet, Save MP4)
                if (isLivePhoto || isVideo) {
                    SocialShareBar(
                        isLivePhoto = isLivePhoto,
                        shareFormatMode = shareFormatMode,
                        preparingDestination = preparingShare,
                        isSavingMp4Copy = isSavingMp4Copy,
                        statusMessage = shareStatusText,
                        statusIsError = shareStatusIsError,
                        onSelectFormatMode = { shareFormatMode = it },
                        onShare = { destination ->
                            scope.launch {
                                preparingShare = destination
                                shareStatusText = null
                                shareStatusIsError = false
                                when (val result = SocialShareManager.shareItem(context, item, destination, shareFormatMode)) {
                                    is ShareLaunchResult.Launched -> {
                                        shareStatusText = result.message
                                        shareStatusIsError = false
                                    }
                                    is ShareLaunchResult.Unavailable -> {
                                        shareStatusText = result.message
                                        shareStatusIsError = true
                                    }
                                }
                                preparingShare = null
                            }
                        },
                        onSaveMp4Copy = {
                            scope.launch {
                                isSavingMp4Copy = true
                                shareStatusText = null
                                shareStatusIsError = false
                                val savedName = SocialShareManager.saveStandaloneMp4Copy(context, item)
                                if (savedName != null) {
                                    shareStatusText = "Saved $savedName to DCIM/BBAIC"
                                    shareStatusIsError = false
                                } else {
                                    shareStatusText = "No embedded motion clip available to export."
                                    shareStatusIsError = true
                                }
                                isSavingMp4Copy = false
                            }
                        }
                    )
                }

                // Action Row: AI Analyze, Edit, Cover (Live Photo), Straighten, Export original container
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (item.mediaType != MediaType.VIDEO) {
                        Button(
                            onClick = { onAnalyzeWithAi(item) },
                            colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("viewer_ai_analyze_button")
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.ai_analyze_action), style = MaterialTheme.typography.labelSmall)
                        }

                        if (isLivePhoto) {
                            OutlinedButton(
                                onClick = { showKeyFrameSheet = true },
                                border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("viewer_cover_picker_button")
                            ) {
                                Icon(Icons.Outlined.Collections, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.keyframe_action), style = MaterialTheme.typography.labelSmall, color = AmberGold)
                            }
                        }

                        OutlinedButton(
                            onClick = { onOpenEditor(item) },
                            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("viewer_edit_photo_button")
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.editor_action), style = MaterialTheme.typography.labelSmall, color = AmberGold)
                        }

                        OutlinedButton(
                            onClick = { showStraightenSheet = true },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("straighten_horizon_button")
                        ) {
                            Icon(Icons.Outlined.RotateRight, contentDescription = null, tint = OpticalWhite, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = item.capturedRollDegrees?.let {
                                    String.format(Locale.US, "Straighten (%+.1f°)", -it)
                                } ?: stringResource(R.string.horizon_straighten_action),
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalWhite
                            )
                        }
                    }

                    if (!isLivePhoto && !isVideo) {
                        OutlinedButton(
                            onClick = { shareUri(context, item.uriString, item.mimeType) },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("export_primary_button")
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, tint = OpticalWhite, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.live_photo_export_jpg),
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalWhite
                            )
                        }
                    }
                }
            }
        }
    }

    if (showKeyFrameSheet && isLivePhoto) {
        LivePhotoKeyFrameSheet(
            item = item,
            onSaved = { savedName ->
                showKeyFrameSheet = false
                shareStatusText = "Saved cover frame $savedName to DCIM/BBAIC"
                shareStatusIsError = false
                onCoverSaved(savedName)
            },
            onDismiss = { showKeyFrameSheet = false }
        )
    }

    if (showStraightenSheet) {
        StraightenHorizonSheet(
            item = item,
            onDismiss = { showStraightenSheet = false },
            onSave = { angleDeg, autoCrop ->
                showStraightenSheet = false
                onSaveLeveledCopy(item, angleDeg, autoCrop)
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CharcoalSurface,
            titleContentColor = OpticalWhite,
            textContentColor = TechnicalSlate,
            title = { Text(stringResource(R.string.gallery_delete_confirm_title)) },
            text = { Text(stringResource(R.string.gallery_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(item)
                }) {
                    Text(stringResource(R.string.gallery_delete_action), color = StatusAlert)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.gallery_cancel), color = OpticalWhite)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StraightenHorizonSheet(
    item: MediaItemModel,
    onDismiss: () -> Unit,
    onSave: (Float, Boolean) -> Unit
) {
    val suggestedRotation = (-(item.capturedRollDegrees ?: 0f)).coerceIn(-15f, 15f)
    var rotationDeg by remember { mutableFloatStateOf(suggestedRotation) }
    var autoCrop by remember { mutableStateOf(true) }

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
            Text(stringResource(R.string.horizon_straighten_title), style = MaterialTheme.typography.headlineSmall, color = OpticalWhite)
            Text(stringResource(R.string.horizon_straighten_subtitle), style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(OledBlack, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = item.uriString.toUri(),
                    contentDescription = "Straighten preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = rotationDeg }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Rotation Angle", style = MaterialTheme.typography.bodyMedium, color = OpticalWhite)
                Text(String.format(Locale.US, "%+.1f°", rotationDeg), style = MaterialTheme.typography.labelMedium, color = AmberGold)
            }

            Slider(
                value = rotationDeg,
                onValueChange = { rotationDeg = it },
                valueRange = -15f..15f,
                colors = SliderDefaults.colors(thumbColor = AmberGold, activeTrackColor = AmberGold, inactiveTrackColor = HairlineBorder)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-crop inscribed rectangle", style = MaterialTheme.typography.bodyMedium, color = OpticalWhite)
                    Text("Removes black corners after rotation", style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)
                }
                Switch(
                    checked = autoCrop,
                    onCheckedChange = { autoCrop = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = OledBlack, checkedTrackColor = AmberGold)
                )
            }

            Button(
                onClick = { onSave(rotationDeg, autoCrop) },
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_leveled_copy_button")
            ) {
                Text(stringResource(R.string.horizon_save_copy), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun shareUri(context: Context, uriString: String, mimeType: String) {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uriString.toUri())
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, "Export Media"))
}
