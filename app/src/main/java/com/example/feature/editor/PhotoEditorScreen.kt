package com.example.feature.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.image.EditorPreset
import com.example.core.image.PhotoEditorEngine
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.TechnicalSlate
import java.util.Locale

private enum class EditorTool(val label: String) {
    PRESETS("Presets"),
    LIGHT("Light"),
    COLOR("Color"),
    STRAIGHTEN("Rotate")
}

@Composable
fun PhotoEditorScreen(
    uiState: PhotoEditorUiState,
    viewModel: PhotoEditorViewModel,
    onSavedCopy: (Long) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val item = uiState.sourceItem
    if (item == null) {
        onBack()
        return
    }

    var activeTool by remember { mutableStateOf(EditorTool.PRESETS) }
    var showOriginal by remember { mutableStateOf(false) }
    var selectedToolIndex by remember { mutableIntStateOf(0) }
    val p = uiState.params

    val previewFilter = remember(p, showOriginal) {
        if (showOriginal) null
        else ColorFilter.colorMatrix(ColorMatrix(PhotoEditorEngine.buildColorMatrixValues(p)))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = OpticalWhite)
                }
                Column {
                    Text(stringResource(R.string.editor_title), style = MaterialTheme.typography.headlineSmall, color = OpticalWhite)
                    Text(
                        text = if (showOriginal) "BEFORE (ORIGINAL)" else stringResource(R.string.editor_non_destructive_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                }
            }
            Row {
                IconButton(onClick = { viewModel.rotate90() }, modifier = Modifier.testTag("editor_rotate90_button")) {
                    Icon(Icons.Outlined.Rotate90DegreesCw, contentDescription = "Rotate 90 degrees", tint = OpticalWhite)
                }
                IconButton(onClick = { viewModel.reset() }, modifier = Modifier.testTag("editor_reset_button")) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset edits", tint = OpticalWhite)
                }
            }
        }

        // Live preview canvas (press-and-hold for Before / After comparison)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(OledBlack)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            showOriginal = true
                            tryAwaitRelease()
                            showOriginal = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = Uri.parse(item.uriString),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                colorFilter = previewFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (!showOriginal) {
                            rotationZ = (p.quarterTurns % 4) * 90f + p.straightenDegrees
                        }
                    }
            )
            Surface(
                color = HudScrim,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
            ) {
                Text(
                    text = if (showOriginal) "Showing Original" else "Hold image to compare Original",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showOriginal) AmberGold else OpticalWhite,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Controls deck
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                uiState.statusMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = StatusSupported)
                }

                // Tool Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EditorTool.entries.forEachIndexed { idx, tool ->
                        FilterChip(
                            selected = activeTool == tool,
                            onClick = {
                                activeTool = tool
                                selectedToolIndex = idx
                            },
                            label = { Text(tool.label, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.22f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier.testTag("editor_tab_${tool.name.lowercase()}")
                        )
                    }
                }

                when (activeTool) {
                    EditorTool.PRESETS -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EditorPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = p.preset == preset,
                                    onClick = { viewModel.applyPreset(preset) },
                                    label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AmberGold,
                                        selectedLabelColor = OledBlack
                                    ),
                                    modifier = Modifier.testTag("editor_preset_${preset.name.lowercase()}")
                                )
                            }
                        }
                    }
                    EditorTool.LIGHT -> {
                        EditorSlider("Brightness", p.brightness, -0.4f..0.4f, String.format(Locale.US, "%+.2f", p.brightness), viewModel::updateBrightness)
                        EditorSlider("Contrast", p.contrast, 0.6f..1.6f, String.format(Locale.US, "%.2fx", p.contrast), viewModel::updateContrast)
                        EditorSlider("Vignette", p.vignette, 0f..1f, "${(p.vignette * 100).toInt()}%", viewModel::updateVignette)
                    }
                    EditorTool.COLOR -> {
                        EditorSlider("Saturation", p.saturation, 0f..2f, "${(p.saturation * 100).toInt()}%", viewModel::updateSaturation)
                        EditorSlider("Warmth", p.warmth, -0.5f..0.5f, String.format(Locale.US, "%+.2f", p.warmth), viewModel::updateWarmth)
                    }
                    EditorTool.STRAIGHTEN -> {
                        EditorSlider(
                            "Horizon Angle",
                            p.straightenDegrees,
                            -15f..15f,
                            String.format(Locale.US, "%+.1f°", p.straightenDegrees),
                            viewModel::updateStraighten
                        )
                    }
                }

                Button(
                    onClick = { viewModel.saveEditedCopy(context, onSavedCopy) },
                    enabled = !uiState.isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("editor_save_copy_button")
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = OledBlack)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Saving…", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.editor_save_copy_cta), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    formattedValue: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = OpticalWhite)
            Text(formattedValue, style = MaterialTheme.typography.labelSmall, color = AmberGold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = AmberGold,
                activeTrackColor = AmberGold,
                inactiveTrackColor = HairlineBorder
            )
        )
    }
}
