package com.example.feature.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.ScreenLockLandscape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.camera.StorageEstimator
import com.example.domain.model.StorageEstimate
import com.example.domain.model.VideoFrameRate
import com.example.domain.model.VideoQualityOption
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.TechnicalSlate

@Composable
fun RecordingTimerPill(
    elapsedSeconds: Int,
    modifier: Modifier = Modifier
) {
    val mins = elapsedSeconds / 60
    val secs = elapsedSeconds % 60
    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, StatusAlert.copy(alpha = 0.7f)),
        modifier = modifier.testTag("recording_timer_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(StatusAlert)
            )
            Text(
                text = String.format(java.util.Locale.US, "%02d:%02d", mins, secs),
                style = MaterialTheme.typography.labelMedium,
                color = OpticalWhite
            )
        }
    }
}

@Composable
fun VideoControlsStrip(
    selectedQuality: VideoQualityOption,
    supportedQualities: List<VideoQualityOption>,
    selectedFps: VideoFrameRate,
    supportedFps: List<VideoFrameRate>,
    eisEnabled: Boolean,
    horizonLockEnabled: Boolean,
    audioEnabled: Boolean,
    storageEstimate: StorageEstimate,
    isRecording: Boolean,
    onSelectQuality: (VideoQualityOption) -> Unit,
    onSelectFps: (VideoFrameRate) -> Unit,
    onToggleEis: () -> Unit,
    onToggleHorizonLock: () -> Unit,
    onToggleAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CharcoalSurface.copy(alpha = 0.9f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        val videoSupported = supportedQualities.isNotEmpty()
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (!videoSupported) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.video_encoder_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusAlert,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .testTag("video_encoder_unavailable_notice")
                    )
                    FilterChip(
                        selected = horizonLockEnabled,
                        enabled = !isRecording,
                        onClick = onToggleHorizonLock,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.ScreenLockLandscape,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = { Text("H-LOCK", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold,
                            selectedLabelColor = HudScrim,
                            selectedLeadingIconColor = HudScrim
                        ),
                        modifier = Modifier.testTag("video_toggle_hlock")
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    supportedQualities.forEach { q ->
                        FilterChip(
                            selected = q == selectedQuality,
                            enabled = !isRecording,
                            onClick = { onSelectQuality(q) },
                            label = { Text(q.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier.testTag("video_quality_${q.name.lowercase()}")
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    supportedFps.forEach { f ->
                        FilterChip(
                            selected = f == selectedFps,
                            enabled = !isRecording,
                            onClick = { onSelectFps(f) },
                            label = { Text("${f.label}p", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier.testTag("video_fps_${f.fps}")
                        )
                    }
                    FilterChip(
                        selected = eisEnabled,
                        enabled = !isRecording,
                        onClick = onToggleEis,
                        label = { Text("EIS", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                            selectedLabelColor = AmberGold
                        ),
                        modifier = Modifier.testTag("video_toggle_eis")
                    )
                    FilterChip(
                        selected = horizonLockEnabled,
                        enabled = !isRecording,
                        onClick = onToggleHorizonLock,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.ScreenLockLandscape,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = { Text("H-LOCK", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold,
                            selectedLabelColor = HudScrim,
                            selectedLeadingIconColor = HudScrim
                        ),
                        modifier = Modifier.testTag("video_toggle_hlock")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Free: ${StorageEstimator.formatBytes(storageEstimate.availableBytes)} (~${storageEstimate.estimatedMinutesRemaining}m left)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TechnicalSlate
                )
                IconButton(
                    onClick = onToggleAudio,
                    enabled = !isRecording && videoSupported,
                    modifier = Modifier.testTag("video_toggle_audio")
                ) {
                    Icon(
                        imageVector = if (audioEnabled) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                        contentDescription = stringResource(R.string.cd_audio_toggle),
                        tint = if (audioEnabled) AmberGold else TechnicalSlate,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
