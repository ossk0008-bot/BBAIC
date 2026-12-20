package com.example.feature.gallery

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.MotionPhotosOn
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.media.DeviceGalleryBridge
import com.example.domain.model.GalleryFilter
import com.example.domain.model.MediaItemModel
import com.example.domain.model.MediaType
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.TechnicalSlate

@Composable
fun GalleryScreen(
    uiState: GalleryUiState,
    viewModel: GalleryViewModel,
    onOpenEditor: (MediaItemModel) -> Unit,
    onAnalyzeWithAi: (MediaItemModel) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    // Sync BBAIC's MediaStore folders (Pictures/BBAIC & Movies/BBAIC) cleanly on open
    LaunchedEffect(Unit) {
        viewModel.syncWithDeviceGallery()
    }

    val selected = uiState.selectedItem
    if (selected != null) {
        val viewerItems = if (uiState.items.any { it.id == selected.id }) uiState.items else listOf(selected)
        val initialIdx = viewerItems.indexOfFirst { it.id == selected.id }.coerceAtLeast(0)
        MediaViewerOverlay(
            items = viewerItems,
            initialIndex = initialIdx,
            viewerMessage = uiState.viewerMessage,
            onSelectItem = { viewModel.selectItem(it) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onDelete = { viewModel.deleteItem(it) },
            onSaveLeveledCopy = { activeItem, angleDeg, autoCrop ->
                viewModel.saveLeveledHorizonCopy(context, activeItem, angleDeg, autoCrop)
            },
            onCoverSaved = { viewModel.syncWithDeviceGallery() },
            onOpenEditor = onOpenEditor,
            onAnalyzeWithAi = onAnalyzeWithAi,
            onBack = { viewModel.selectItem(null) }
        )
        return
    }

    BackHandler(onBack = onBack)

    // Zero-permission Android Photo Picker (photos + videos, multi-select)
    val multiPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importExternalPickedMedia(context, uris)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("gallery_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = OpticalWhite
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.gallery_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = OpticalWhite
                    )
                    Text(
                        text = if (uiState.isSyncingDeviceGallery) "Syncing device gallery…" else "${uiState.items.size} item(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { viewModel.syncWithDeviceGallery() },
                    modifier = Modifier.testTag("gallery_sync_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = stringResource(R.string.gallery_sync_device),
                        tint = OpticalWhite
                    )
                }
                IconButton(
                    onClick = { DeviceGalleryBridge.openSystemGalleryApp(context) },
                    modifier = Modifier.testTag("gallery_open_system_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInNew,
                        contentDescription = stringResource(R.string.gallery_browse_phone),
                        tint = OpticalWhite
                    )
                }
                IconButton(
                    onClick = {
                        multiPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    modifier = Modifier.testTag("gallery_photo_picker_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.gallery_pick_external),
                        tint = AmberGold
                    )
                }
            }
        }

        uiState.viewerMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = StatusSupported,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        // Filter chips (All | Photos | Live Photos | Videos | Favorites)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GalleryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = uiState.filter == filter,
                    onClick = { viewModel.setFilter(filter) },
                    label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                        selectedLabelColor = AmberGold
                    ),
                    modifier = Modifier.testTag("gallery_filter_${filter.name.lowercase()}")
                )
            }
        }

        if (uiState.items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = TechnicalSlate,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(stringResource(R.string.gallery_empty_title), style = MaterialTheme.typography.titleMedium, color = OpticalWhite)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.gallery_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = TechnicalSlate,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                multiPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.gallery_pick_external), style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = { DeviceGalleryBridge.openSystemGalleryApp(context) },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(stringResource(R.string.gallery_browse_phone), style = MaterialTheme.typography.labelLarge, color = OpticalWhite)
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.items, key = { it.id }) { item ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .background(CharcoalElevated)
                            .clickable { viewModel.selectItem(item) }
                            .testTag("gallery_item_${item.id}")
                    ) {
                        AsyncImage(
                            model = Uri.parse(item.uriString),
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.mediaType == MediaType.VIDEO) {
                            Icon(
                                imageVector = Icons.Outlined.PlayCircleOutline,
                                contentDescription = "Video",
                                tint = OpticalWhite,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(32.dp)
                            )
                        }
                        if (item.mediaType == MediaType.LIVE_PHOTO) {
                            Icon(
                                imageVector = Icons.Outlined.MotionPhotosOn,
                                contentDescription = "Live Photo",
                                tint = AmberGold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .size(18.dp)
                            )
                        }
                        if (item.isFavorite) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = "Favorite",
                                tint = AmberGold,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(16.dp)
                            )
                        }
                        Surface(
                            color = HudScrim,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = item.captureFormat,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.mediaType == MediaType.LIVE_PHOTO) AmberGold else OpticalWhite,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
