package com.example.feature.camera

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.camera.CameraCapabilitiesManager
import com.example.domain.model.CameraModuleCapability
import com.example.domain.model.DeviceCameraCapabilities
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.StatusUnsupported

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapabilitiesBottomSheet(
    capabilities: DeviceCameraCapabilities?,
    selectedCameraId: String?,
    onSelectCamera: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CharcoalSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("capabilities_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.caps_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = capabilities?.inspectionNote ?: stringResource(R.string.caps_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            val cameras = capabilities?.cameras.orEmpty()
            if (cameras.isEmpty()) {
                Surface(
                    color = CharcoalElevated,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.caps_not_supported),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StatusUnsupported,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    cameras.forEach { cam ->
                        val selected = cam.cameraId == (selectedCameraId ?: capabilities?.activeCameraId)
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectCamera(cam.cameraId) },
                            label = {
                                Text(
                                    text = "ID ${cam.cameraId} · ${cam.facing.name}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier.testTag("cap_camera_chip_${cam.cameraId}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                val cam = cameras.firstOrNull { it.cameraId == (selectedCameraId ?: capabilities?.activeCameraId) }
                    ?: cameras.first()
                CameraCapabilityDetailsCard(cam = cam, apiLevel = capabilities?.apiLevel ?: 0)
            }
        }
    }
}

@Composable
private fun CameraCapabilityDetailsCard(
    cam: CameraModuleCapability,
    apiLevel: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CapabilitySection("Optics & Zoom Taxonomy") {
            CapRow("Hardware Level", cam.hardwareLevelLabel, supported = true)
            CapRow(
                "Logical Multi-Cam",
                if (cam.isLogicalMultiCamera) "Yes (physical IDs: ${cam.physicalCameraIds.joinToString(", ")})" else "Single physical module",
                supported = cam.isLogicalMultiCamera
            )
            CapRow(
                "Focal Length(s)",
                if (cam.focalLengthsMm.isEmpty()) "Unavailable" else cam.focalLengthsMm.joinToString(", ") { "${CameraCapabilitiesManager.formatZoom(it)} mm" },
                supported = cam.focalLengthsMm.isNotEmpty()
            )
            CapRow(
                "Zoom Ratio Range",
                "${CameraCapabilitiesManager.formatZoom(cam.zoomRatioRange.first)}× – ${CameraCapabilitiesManager.formatZoom(cam.zoomRatioRange.second)}× (max digital ${CameraCapabilitiesManager.formatZoom(cam.maxDigitalZoomRatio)}×)",
                supported = true
            )
            CapRow(
                "Flash / Torch Unit",
                if (cam.hasFlashUnit) "Available (Phase 1: Off/Torch)" else "Not available on this lens",
                supported = cam.hasFlashUnit
            )
        }

        CapabilitySection("Sensor & Manual Readiness") {
            CapRow("Max JPEG Still", cam.maxJpegSize?.let { "${it.first}×${it.second}" } ?: "Not reported", cam.maxJpegSize != null)
            CapRow("ISO Range", cam.isoRange?.let { "${it.first} – ${it.second}" } ?: "Not supported", cam.isoRange != null)
            CapRow(
                "Exposure Time Range",
                cam.exposureTimeRangeNs?.let { "${formatExposureNs(it.first)} – ${formatExposureNs(it.second)}" } ?: "Not supported",
                cam.exposureTimeRangeNs != null
            )
            CapRow("Auto Focus / Manual Focus", "AF: ${yesNo(cam.supportsAutoFocus)} · MF: ${yesNo(cam.supportsManualFocus)}", cam.supportsAutoFocus)
            CapRow("Manual Exposure / EV Bias", "Manual: ${yesNo(cam.supportsManualExposure)} · EV: ${yesNo(cam.supportsAeCompensation)}", cam.supportsManualExposure || cam.supportsAeCompensation)
        }

        CapabilitySection("Formats (API + Independent Codec Checks)") {
            CapRow("JPEG (Universal Baseline)", yesNo(cam.formatSupport.jpegSupported), cam.formatSupport.jpegSupported)
            CapRow(
                "HEIF Decode (API 28+ & Codec)",
                if (cam.formatSupport.heifDecodeSupported) "Supported" else "Unavailable (API $apiLevel · codec=${yesNo(cam.formatSupport.heifDecodeCodecPresent)})",
                cam.formatSupport.heifDecodeSupported
            )
            CapRow(
                "HEIF Encode (API 29+ & Codec)",
                if (cam.formatSupport.heifEncodeSupported) "Supported" else "Unavailable (API $apiLevel · codec=${yesNo(cam.formatSupport.heifEncodeCodecPresent)})",
                cam.formatSupport.heifEncodeSupported
            )
            CapRow("RAW DNG Capture", yesNo(cam.formatSupport.rawDngSupported), cam.formatSupport.rawDngSupported)
        }

        CapabilitySection("Verified Video Resolution × FPS") {
            if (cam.verifiedVideoProfiles.isEmpty()) {
                CapRow("Standard Profiles", "No verified profiles reported", supported = false)
            } else {
                cam.verifiedVideoProfiles.forEach { p ->
                    CapRow("${p.width}×${p.height}", "Up to ${p.maxFps} fps", supported = true)
                }
            }
            if (cam.highSpeedVideoProfiles.isNotEmpty()) {
                CapRow(
                    "High-Speed (Constrained)",
                    cam.highSpeedVideoProfiles.take(3).joinToString(" · ") { "${it.height}p@${it.maxFps}" },
                    supported = true
                )
            }
        }

        CapabilitySection("Video Encoders (MediaCodecList)") {
            if (cam.videoEncoders.isEmpty()) {
                CapRow("Encoders", "None reported", supported = false)
            } else {
                cam.videoEncoders.forEach { enc ->
                    CapRow(
                        enc.displayName,
                        "Max ${enc.maxWidth}×${enc.maxHeight} · ${enc.maxFrameRate}fps (${if (enc.isHardwareAccelerated) "HW" else "SW"})",
                        supported = true
                    )
                }
            }
        }

        CapabilitySection("Stabilization & HDR") {
            CapRow("Optical Stabilization (OIS)", yesNo(cam.stabilization.opticalStabilizationSupported), cam.stabilization.opticalStabilizationSupported)
            CapRow("Electronic Video Stab (EIS)", yesNo(cam.stabilization.videoEisSupported), cam.stabilization.videoEisSupported)
            CapRow("Preview Stabilization (API 33+)", yesNo(cam.stabilization.previewStabilizationSupported), cam.stabilization.previewStabilizationSupported)
            CapRow(
                "10-bit Dynamic Range (API 33+)",
                if (cam.hdrInfo.tenBitDynamicRangeSupported) cam.hdrInfo.dynamicRangeProfileLabels.joinToString(", ").ifEmpty { "Supported" } else "Not supported",
                cam.hdrInfo.tenBitDynamicRangeSupported
            )
            CapRow("Camera2 HDR Scene Mode", yesNo(cam.hdrInfo.camera2HdrSceneModeSupported), cam.hdrInfo.camera2HdrSceneModeSupported)
            CapRow("CameraX Extensions", cam.hdrInfo.extensionsStatusNote, supported = false)
        }
    }
}

@Composable
private fun CapabilitySection(title: String, content: @Composable () -> Unit) {
    Surface(
        color = CharcoalElevated,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = AmberGold
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = HairlineBorder)
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun CapRow(label: String, value: String, supported: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.46f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = if (supported) StatusSupported else StatusUnsupported,
            modifier = Modifier
                .weight(0.54f)
                .padding(start = 8.dp)
        )
    }
}

private fun yesNo(flag: Boolean): String = if (flag) "Supported" else "Not supported"

private fun formatExposureNs(ns: Long): String {
    return if (ns >= 1_000_000_000L) {
        String.format(java.util.Locale.US, "%.1fs", ns / 1_000_000_000.0)
    } else if (ns > 0L) {
        val denom = (1_000_000_000.0 / ns).toLong().coerceAtLeast(1L)
        "1/${denom}s"
    } else {
        "N/A"
    }
}
