package com.example.feature.ai

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.AiPhotoAnalysis
import com.example.domain.model.AiSuggestedSettings
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.StatusSupported
import com.example.ui.theme.TechnicalSlate

@Composable
fun AiPhotographerScreen(
    uiState: AiPhotographerUiState,
    viewModel: AiPhotographerViewModel,
    onApplySuggestedSettings: (AiSuggestedSettings) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.setTargetPhoto(uri.toString(), uri.lastPathSegment ?: "Picked Photo")
        }
    }

    val proxyConfigured = uiState.settings.groqProxyBaseUrl.isNotBlank()
    val consentSatisfied = !uiState.settings.aiUploadConsentRequired || uiState.consentGrantedForUpload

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
                IconButton(onClick = onBack, modifier = Modifier.testTag("ai_back_button")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = OpticalWhite)
                }
                Column {
                    Text(stringResource(R.string.ai_coach_title), style = MaterialTheme.typography.headlineSmall, color = OpticalWhite)
                    Text(
                        text = uiState.settings.primaryVisionTextModelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("ai_open_settings_button")) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.cd_settings), tint = OpticalWhite)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Proxy status notice (honest — never fakes AI)
            if (!proxyConfigured) {
                Surface(
                    color = CharcoalSurface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = AmberGold, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.ai_proxy_needed_title), style = MaterialTheme.typography.titleSmall, color = AmberGold)
                        }
                        Text(
                            text = stringResource(R.string.ai_proxy_needed_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = TechnicalSlate
                        )
                        OutlinedButton(
                            onClick = onOpenSettings,
                            border = BorderStroke(1.dp, AmberGold),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("ai_configure_proxy_button")
                        ) {
                            Text(stringResource(R.string.ai_configure_proxy_cta), color = AmberGold, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Target Photo Preview Card
            Surface(
                color = CharcoalElevated,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(OledBlack),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!uiState.selectedPhotoUri.isNullOrBlank()) {
                            AsyncImage(
                                model = Uri.parse(uiState.selectedPhotoUri),
                                contentDescription = uiState.selectedPhotoLabel,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = TechnicalSlate, modifier = Modifier.size(44.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(stringResource(R.string.ai_no_photo_hint), style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (uiState.selectedPhotoUri.isNullOrBlank()) "No photo selected" else uiState.selectedPhotoLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = OpticalWhite,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("ai_pick_photo_button")
                        ) {
                            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = AmberGold, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.ai_choose_photo), style = MaterialTheme.typography.labelSmall, color = AmberGold)
                        }
                    }
                }
            }

            // Optional user coaching focus prompt
            OutlinedTextField(
                value = uiState.focusPrompt,
                onValueChange = viewModel::onFocusPromptChange,
                label = { Text(stringResource(R.string.ai_goal_label)) },
                placeholder = { Text(stringResource(R.string.ai_goal_hint)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AmberGold,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = OpticalWhite,
                    unfocusedTextColor = OpticalWhite,
                    focusedLabelColor = AmberGold,
                    unfocusedLabelColor = TechnicalSlate
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_focus_prompt_input")
            )

            // Explicit EXIF-strip privacy consent gate
            if (uiState.settings.aiUploadConsentRequired) {
                Surface(
                    color = CharcoalSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = uiState.consentGrantedForUpload,
                            onCheckedChange = viewModel::onConsentChanged,
                            colors = CheckboxDefaults.colors(checkedColor = AmberGold, checkmarkColor = OledBlack),
                            modifier = Modifier.testTag("ai_consent_checkbox")
                        )
                        Text(
                            text = stringResource(R.string.ai_consent_copy),
                            style = MaterialTheme.typography.bodySmall,
                            color = TechnicalSlate
                        )
                    }
                }
            }

            // Analyze Button
            Button(
                onClick = { viewModel.analyzeSelectedPhoto(context) },
                enabled = uiState.status !is AiCoachStatus.Analyzing &&
                    !uiState.selectedPhotoUri.isNullOrBlank() &&
                    consentSatisfied,
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_run_analysis_button")
            ) {
                if (uiState.status is AiCoachStatus.Analyzing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = OledBlack)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.ai_analyzing_label), style = MaterialTheme.typography.labelLarge)
                } else {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.ai_analyze_cta), style = MaterialTheme.typography.labelLarge)
                }
            }

            // Status / Results Area
            when (val status = uiState.status) {
                is AiCoachStatus.Error -> {
                    Surface(
                        color = CharcoalSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StatusAlert.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = StatusAlert, modifier = Modifier.size(20.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Analysis unavailable (${status.code})", style = MaterialTheme.typography.labelMedium, color = StatusAlert)
                                Text(status.message, style = MaterialTheme.typography.bodySmall, color = OpticalWhite)
                            }
                        }
                    }
                }
                is AiCoachStatus.Ready -> {
                    AiAnalysisCards(
                        analysis = status.analysis,
                        appliedMessage = uiState.appliedSettingsMessage,
                        onApply = {
                            onApplySuggestedSettings(status.analysis.suggestedSettings)
                            viewModel.markSettingsApplied("Suggested settings applied to Pro controls.")
                        }
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun AiAnalysisCards(
    analysis: AiPhotoAnalysis,
    appliedMessage: String?,
    onApply: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = CharcoalSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI Scene Analysis · ${analysis.modelUsed}", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                CoachingRow("Scene", analysis.scene)
                CoachingRow("Subject", analysis.subject)
                CoachingRow("Lighting", analysis.lighting)
                CoachingRow("Composition", analysis.composition)
            }
        }

        if (analysis.issues.isNotEmpty() || analysis.recommendations.isNotEmpty()) {
            Surface(
                color = CharcoalSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (analysis.issues.isNotEmpty()) {
                        Text("Detected Issues", style = MaterialTheme.typography.labelMedium, color = StatusAlert)
                        analysis.issues.forEach { issue ->
                            Text("• $issue", style = MaterialTheme.typography.bodySmall, color = OpticalWhite)
                        }
                    }
                    if (analysis.recommendations.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Recommendations", style = MaterialTheme.typography.labelMedium, color = StatusSupported)
                        analysis.recommendations.forEach { rec ->
                            Text("• $rec", style = MaterialTheme.typography.bodySmall, color = OpticalWhite)
                        }
                    }
                }
            }
        }

        val s = analysis.suggestedSettings
        val chips = buildList {
            s.iso?.let { add("ISO $it") }
            s.shutterSpeedDenom?.let { add("1/${it}s") }
            s.exposureCompensationEv?.let { add(String.format(java.util.Locale.US, "EV %+.1f", it)) }
            s.whiteBalanceHint?.let { add("WB $it") }
        }
        if (chips.isNotEmpty() || !s.focusHint.isNullOrBlank()) {
            Surface(
                color = CharcoalSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Suggested Pro Settings", style = MaterialTheme.typography.titleSmall, color = OpticalWhite)
                    if (chips.isNotEmpty()) {
                        Text(chips.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = AmberGold)
                    }
                    s.focusHint?.let {
                        Text("Focus hint: $it", style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)
                    }
                    appliedMessage?.let { msg ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StatusSupported, modifier = Modifier.size(16.dp))
                            Text(msg, style = MaterialTheme.typography.labelSmall, color = StatusSupported)
                        }
                    }
                    Button(
                        onClick = onApply,
                        colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("ai_apply_settings_button")
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.ai_apply_settings_cta), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun CoachingRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TechnicalSlate)
        Text(value, style = MaterialTheme.typography.bodySmall, color = OpticalWhite)
    }
}
