package com.example.feature.gallery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.media.ShareDestination
import com.example.core.media.ShareFormatMode
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.TechnicalSlate

/**
 * Compact OLED-black Quick Share bar for Live Photos and videos:
 * - Includes an explicit Real Live (MVIMG Motion Photo) vs MP4 Video segmented toggle so users
 *   can choose native Motion Photo sharing OR guaranteed motion playback on TikTok/Instagram/Facebook.
 */
@Composable
fun SocialShareBar(
    isLivePhoto: Boolean,
    shareFormatMode: ShareFormatMode,
    preparingDestination: ShareDestination?,
    isSavingMp4Copy: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onSelectFormatMode: (ShareFormatMode) -> Unit,
    onShare: (ShareDestination) -> Unit,
    onSaveMp4Copy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBusy = preparingDestination != null || isSavingMp4Copy

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (isLivePhoto) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.share_format_header),
                    style = MaterialTheme.typography.labelSmall,
                    color = TechnicalSlate
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShareFormatMode.entries.forEach { mode ->
                        val selected = mode == shareFormatMode
                        FilterChip(
                            selected = selected,
                            enabled = !isBusy,
                            onClick = { onSelectFormatMode(mode) },
                            label = {
                                Text(
                                    text = if (mode == ShareFormatMode.REAL_LIVE) {
                                        stringResource(R.string.share_mode_real_live)
                                    } else {
                                        stringResource(R.string.share_mode_mp4)
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold,
                                selectedLabelColor = OledBlack
                            ),
                            modifier = Modifier.testTag("share_format_${mode.name.lowercase()}")
                        )
                    }
                }
            }
            Text(
                text = stringResource(
                    if (shareFormatMode == ShareFormatMode.REAL_LIVE) R.string.share_real_live_tip
                    else R.string.share_mp4_tip
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TechnicalSlate
            )
        } else {
            Text(
                text = stringResource(R.string.share_video_header),
                style = MaterialTheme.typography.labelSmall,
                color = TechnicalSlate
            )
        }

        statusMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (statusIsError) StatusAlert else StatusSupported,
                modifier = Modifier.testTag("social_share_status_text")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickShareChip(
                label = stringResource(R.string.share_target_tiktok),
                icon = Icons.Outlined.MusicNote,
                accentColor = AmberGold,
                filled = true,
                loading = preparingDestination == ShareDestination.TIKTOK,
                enabled = !isBusy,
                testTag = "quick_share_tiktok",
                onClick = { onShare(ShareDestination.TIKTOK) }
            )
            QuickShareChip(
                label = stringResource(R.string.share_target_instagram),
                icon = Icons.Outlined.PhotoCamera,
                accentColor = AmberGold,
                filled = false,
                loading = preparingDestination == ShareDestination.INSTAGRAM,
                enabled = !isBusy,
                testTag = "quick_share_instagram",
                onClick = { onShare(ShareDestination.INSTAGRAM) }
            )
            QuickShareChip(
                label = stringResource(R.string.share_target_facebook),
                icon = Icons.Outlined.Public,
                accentColor = AmberGold,
                filled = false,
                loading = preparingDestination == ShareDestination.FACEBOOK,
                enabled = !isBusy,
                testTag = "quick_share_facebook",
                onClick = { onShare(ShareDestination.FACEBOOK) }
            )
            QuickShareChip(
                label = stringResource(R.string.share_target_more),
                icon = Icons.Outlined.Share,
                accentColor = OpticalWhite,
                filled = false,
                loading = preparingDestination == ShareDestination.SYSTEM_SHEET,
                enabled = !isBusy,
                testTag = "quick_share_more",
                onClick = { onShare(ShareDestination.SYSTEM_SHEET) }
            )
            if (isLivePhoto) {
                QuickShareChip(
                    label = stringResource(R.string.share_save_mp4_copy),
                    icon = Icons.Outlined.Download,
                    accentColor = OpticalWhite,
                    filled = false,
                    loading = isSavingMp4Copy,
                    enabled = !isBusy,
                    testTag = "save_live_mp4_copy_button",
                    onClick = onSaveMp4Copy
                )
            }
        }
    }
}

@Composable
private fun QuickShareChip(
    label: String,
    icon: ImageVector,
    accentColor: Color,
    filled: Boolean,
    loading: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val container = if (filled) AmberGold else CharcoalSurface.copy(alpha = 0.92f)
    val content = if (filled) OledBlack else accentColor
    val border = if (filled) null else BorderStroke(1.dp, if (enabled) accentColor.copy(alpha = 0.55f) else HairlineBorder)

    Surface(
        onClick = onClick,
        enabled = enabled,
        color = if (enabled) container else container.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp),
        border = border,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = content,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) content else content.copy(alpha = 0.45f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) content else content.copy(alpha = 0.45f),
                maxLines = 1
            )
        }
    }
}
