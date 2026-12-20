package com.example.feature.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.camera.ProAnalysisFrame
import com.example.domain.model.CameraModuleCapability
import com.example.domain.model.CaptureFormat
import com.example.domain.model.ManualControlsState
import com.example.domain.model.WhiteBalancePreset
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.TechnicalSlate

private enum class ProControlTab(val label: String) {
    ISO("ISO"),
    SHUTTER("S"),
    FOCUS("MF"),
    WB("WB"),
    FORMAT("FMT")
}

@Composable
fun FocusPeakingOverlay(
    frame: ProAnalysisFrame,
    modifier: Modifier = Modifier
) {
    if (frame.peakingGridWidth <= 0 || frame.peakingGridHeight <= 0 || frame.peakingMask.isEmpty()) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val gw = frame.peakingGridWidth
        val gh = frame.peakingGridHeight
        val cellW = size.width / gw
        val cellH = size.height / gh
        val dotColor = AmberGold.copy(alpha = 0.72f)
        val dotR = (minOf(cellW, cellH) * 0.22f).coerceIn(1.5f, 4f)

        for (y in 0 until gh) {
            for (x in 0 until gw) {
                if (frame.peakingMask[y * gw + x]) {
                    drawCircle(
                        color = dotColor,
                        radius = dotR,
                        center = Offset((x + 0.5f) * cellW, (y + 0.5f) * cellH)
                    )
                }
            }
        }
    }
}

@Composable
fun HistogramOverlay(
    bins: FloatArray,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
            .width(116.dp)
            .height(50.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            val count = bins.size.coerceAtLeast(1)
            val barW = size.width / count
            for (i in 0 until count) {
                val h = (bins[i].coerceIn(0f, 1f)) * size.height
                drawRect(
                    color = if (i >= count - 3) AmberGold else OpticalWhite.copy(alpha = 0.72f),
                    topLeft = Offset(i * barW, size.height - h),
                    size = Size((barW - 0.8f).coerceAtLeast(1f), h)
                )
            }
        }
    }
}

@Composable
fun ProControlsPanel(
    manual: ManualControlsState,
    activeCap: CameraModuleCapability?,
    minFocusDistance: Float,
    onIsoChange: (auto: Boolean, iso: Int) -> Unit,
    onShutterChange: (auto: Boolean, ns: Long) -> Unit,
    onFocusChange: (auto: Boolean, diopters: Float) -> Unit,
    onWhiteBalanceChange: (WhiteBalancePreset) -> Unit,
    onFormatChange: (CaptureFormat) -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleFocusPeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(ProControlTab.ISO) }

    Surface(
        color = CharcoalSurface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProControlTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                            selectedLabelColor = AmberGold
                        ),
                        modifier = Modifier.testTag("pro_tab_${tab.name.lowercase()}")
                    )
                }

                FilterChip(
                    selected = manual.showHistogram,
                    onClick = onToggleHistogram,
                    label = { Text("HIST", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                        selectedLabelColor = AmberGold
                    ),
                    modifier = Modifier.testTag("pro_toggle_histogram")
                )

                FilterChip(
                    selected = manual.showFocusPeaking,
                    onClick = onToggleFocusPeaking,
                    label = { Text("PEAK", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                        selectedLabelColor = AmberGold
                    ),
                    modifier = Modifier.testTag("pro_toggle_peaking")
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            when (selectedTab) {
                ProControlTab.ISO -> {
                    val range = activeCap?.isoRange
                    if (range == null || activeCap.supportsManualExposure.not()) {
                        UnsupportedRow("Manual ISO not supported on this lens.")
                    } else {
                        ManualSliderRow(
                            label = "ISO",
                            valueLabel = if (manual.isoAuto) "AUTO" else manual.isoValue.toString(),
                            isAuto = manual.isoAuto,
                            onToggleAuto = { onIsoChange(!manual.isoAuto, manual.isoValue) },
                            value = manual.isoValue.toFloat(),
                            valueRange = range.first.toFloat()..range.second.toFloat(),
                            onValueChange = { onIsoChange(false, it.toInt()) }
                        )
                    }
                }
                ProControlTab.SHUTTER -> {
                    val range = activeCap?.exposureTimeRangeNs
                    if (range == null || activeCap.supportsManualExposure.not()) {
                        UnsupportedRow("Manual shutter speed not supported on this lens.")
                    } else {
                        // Use safe 1/1000s..1/2s practical range clamped to hardware limits
                        val minNs = range.first.coerceAtLeast(250_000L)
                        val maxNs = range.second.coerceAtMost(1_000_000_000L).coerceAtLeast(minNs + 1L)
                        val currentDenom = (1_000_000_000.0 / manual.shutterTimeNs.coerceAtLeast(1L)).toInt().coerceAtLeast(1)
                        ManualSliderRow(
                            label = "S",
                            valueLabel = if (manual.shutterAuto) "AUTO" else "1/${currentDenom}s",
                            isAuto = manual.shutterAuto,
                            onToggleAuto = { onShutterChange(!manual.shutterAuto, manual.shutterTimeNs) },
                            value = manual.shutterTimeNs.coerceIn(minNs, maxNs).toFloat(),
                            valueRange = minNs.toFloat()..maxNs.toFloat(),
                            onValueChange = { onShutterChange(false, it.toLong()) }
                        )
                    }
                }
                ProControlTab.FOCUS -> {
                    if (minFocusDistance <= 0f || activeCap?.supportsManualFocus == false) {
                        UnsupportedRow("Manual focus not supported on this fixed-focus lens.")
                    } else {
                        ManualSliderRow(
                            label = "MF",
                            valueLabel = if (manual.focusAuto) "AF" else String.format(java.util.Locale.US, "%.1f D", manual.focusDistanceDiopters),
                            isAuto = manual.focusAuto,
                            onToggleAuto = { onFocusChange(!manual.focusAuto, manual.focusDistanceDiopters) },
                            value = manual.focusDistanceDiopters,
                            valueRange = 0f..minFocusDistance,
                            onValueChange = { onFocusChange(false, it) }
                        )
                    }
                }
                ProControlTab.WB -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WhiteBalancePreset.entries.forEach { preset ->
                            val selected = manual.whiteBalance == preset
                            FilterChip(
                                selected = selected,
                                onClick = { onWhiteBalanceChange(preset) },
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberGold.copy(alpha = 0.25f),
                                    selectedLabelColor = AmberGold
                                )
                            )
                        }
                    }
                }
                ProControlTab.FORMAT -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CaptureFormat.entries.forEach { fmt ->
                            val supported = when (fmt) {
                                CaptureFormat.JPEG -> true
                                CaptureFormat.RAW -> activeCap?.formatSupport?.rawDngSupported == true
                                CaptureFormat.HEIF -> activeCap?.formatSupport?.heifEncodeSupported == true
                            }
                            val selected = manual.captureFormat == fmt
                            FilterChip(
                                selected = selected,
                                enabled = true,
                                onClick = { onFormatChange(fmt) },
                                label = {
                                    Text(
                                        text = if (supported) fmt.label else "${fmt.label} (N/A)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (supported) {
                                            if (selected) AmberGold else OpticalWhite
                                        } else {
                                            TechnicalSlate
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AmberGold.copy(alpha = 0.22f)
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualSliderRow(
    label: String,
    valueLabel: String,
    isAuto: Boolean,
    onToggleAuto: () -> Unit,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = if (isAuto) AmberGold.copy(alpha = 0.2f) else HairlineBorder.copy(alpha = 0.5f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .clickable(onClick = onToggleAuto)
                .padding(2.dp)
        ) {
            Text(
                text = if (isAuto) "A" else label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isAuto) AmberGold else OpticalWhite,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            valueRange = valueRange,
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(
                thumbColor = AmberGold,
                activeTrackColor = AmberGold,
                inactiveTrackColor = HairlineBorder
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelSmall,
            color = AmberGold,
            modifier = Modifier.width(56.dp)
        )
    }
}

@Composable
private fun UnsupportedRow(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = TechnicalSlate,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    )
}
