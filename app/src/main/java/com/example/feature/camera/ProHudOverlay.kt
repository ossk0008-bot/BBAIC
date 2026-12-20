package com.example.feature.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.camera.CameraCapabilitiesManager
import com.example.core.image.EditorPreset
import com.example.domain.model.ExposureInfo
import com.example.domain.model.ManualControlsState
import com.example.domain.model.ZoomStateInfo
import com.example.ui.theme.AmberGold
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.TechnicalSlate
import java.util.Locale

/**
 * Compact monospace OLED telemetry readout shown in PRO mode.
 * Displays live ISO, Shutter, WB, Zoom, EV bias, and active output format at a glance.
 */
@Composable
fun ProTelemetryStrip(
    manual: ManualControlsState,
    exposureInfo: ExposureInfo,
    zoomState: ZoomStateInfo,
    activeLut: EditorPreset,
    modifier: Modifier = Modifier
) {
    val isoLabel = if (manual.isoAuto) "ISO A" else "ISO ${manual.isoValue}"
    val shutterLabel = if (manual.shutterAuto) {
        "S A"
    } else {
        val denom = (1_000_000_000.0 / manual.shutterTimeNs.coerceAtLeast(1L)).toInt().coerceAtLeast(1)
        if (denom >= 2) "1/${denom}s" else String.format(Locale.US, "%.1fs", manual.shutterTimeNs / 1_000_000_000f)
    }
    val wbLabel = manual.whiteBalance.label.uppercase(Locale.US).take(5)
    val zoomLabel = "${CameraCapabilitiesManager.formatZoom(zoomState.currentRatio)}×"
    val evLabel = String.format(Locale.US, "EV %+.1f", exposureInfo.currentEv)
    val fmtLabel = manual.captureFormat.label

    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f)),
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .testTag("pro_telemetry_strip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TelemetryDatum(isoLabel, highlighted = !manual.isoAuto)
            TelemetryDivider()
            TelemetryDatum(shutterLabel, highlighted = !manual.shutterAuto)
            TelemetryDivider()
            TelemetryDatum(wbLabel, highlighted = manual.whiteBalance.name != "AUTO")
            TelemetryDivider()
            TelemetryDatum(zoomLabel, highlighted = false)
            if (exposureInfo.isSupported) {
                TelemetryDivider()
                TelemetryDatum(evLabel, highlighted = exposureInfo.index != 0)
            }
            TelemetryDivider()
            TelemetryDatum(fmtLabel, highlighted = fmtLabel != "JPEG")
            if (activeLut != EditorPreset.ORIGINAL) {
                TelemetryDivider()
                TelemetryDatum(activeLut.label.uppercase(Locale.US), highlighted = true)
            }
        }
    }
}

@Composable
private fun TelemetryDatum(label: String, highlighted: Boolean) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = FontFamily.Monospace,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
        ),
        color = if (highlighted) AmberGold else OpticalWhite
    )
}

@Composable
private fun TelemetryDivider() {
    Box(
        modifier = Modifier
            .size(width = 1.dp, height = 10.dp)
            .background(HairlineBorder)
    )
}

/**
 * Horizontal live LUT preset strip reusing [EditorPreset] from PhotoEditorEngine so
 * preview styling and final baked output stay consistent.
 */
@Composable
fun LutFilterStrip(
    selectedPreset: EditorPreset,
    onSelectPreset: (EditorPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("pro_lut_filter_strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.pro_lut_header),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = TechnicalSlate,
            modifier = Modifier.padding(end = 2.dp)
        )
        EditorPreset.entries.forEach { preset ->
            val selected = preset == selectedPreset
            Surface(
                color = if (selected) AmberGold.copy(alpha = 0.22f) else HudScrim,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (selected) AmberGold else HairlineBorder),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { onSelectPreset(preset) }
                    .testTag("lut_chip_${preset.name.lowercase(Locale.US)}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(lutSwatchColor(preset))
                    )
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) AmberGold else OpticalWhite,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * Non-blocking translucent atmospheric wash over PreviewView (SurfaceView PERFORMANCE mode
 * cannot accept Compose ColorFilter directly). Actual saved pixels are rendered accurately
 * through PhotoEditorEngine.saveEditedCopy(...) when capturing in PRO mode with a LUT active.
 */
@Composable
fun LutPreviewTintOverlay(
    preset: EditorPreset,
    modifier: Modifier = Modifier
) {
    if (preset == EditorPreset.ORIGINAL) return

    val tint = when (preset) {
        EditorPreset.ORIGINAL -> Color.Transparent
        EditorPreset.GOLDEN -> Color(0x28FFB74D)
        EditorPreset.NOIR -> Color(0x38121212)
        EditorPreset.VIVID -> Color(0x14FF7043)
        EditorPreset.MATTE -> Color(0x24ECEFF1)
        EditorPreset.CINE -> Color(0x241E88E5)
    }

    val vignetteAlpha = (preset.vignette * 0.65f).coerceIn(0f, 0.45f)

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tint)
        )
        if (vignetteAlpha > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color.Transparent, Color.Transparent, OledBlack.copy(alpha = vignetteAlpha)),
                            radius = 900f
                        )
                    )
            )
        }
    }
}

private fun lutSwatchColor(preset: EditorPreset): Color = when (preset) {
    EditorPreset.ORIGINAL -> OpticalWhite
    EditorPreset.GOLDEN -> AmberGold
    EditorPreset.NOIR -> Color(0xFF424242)
    EditorPreset.VIVID -> Color(0xFFFF7043)
    EditorPreset.MATTE -> Color(0xFFB0BEC5)
    EditorPreset.CINE -> Color(0xFF42A5F5)
}
