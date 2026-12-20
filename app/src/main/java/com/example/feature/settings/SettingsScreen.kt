package com.example.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.GridMode
import com.example.domain.model.PerformanceProfile
import com.example.domain.model.ProxyHealthResult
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
fun SettingsScreen(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = OpticalWhite
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = OpticalWhite
                )
                Text(
                    text = "${stringResource(R.string.app_name)} · ${stringResource(R.string.app_subtitle)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 640.dp)
                .align(Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Performance Profile (Budget 4 GB RAM target)
            SettingsCard(title = stringResource(R.string.settings_profile_section)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PerformanceProfile.entries.forEach { profile ->
                        val selected = uiState.settings.performanceProfile == profile
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.setPerformanceProfile(profile) },
                            label = {
                                Text(
                                    text = profile.label,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("profile_chip_${profile.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (uiState.settings.performanceProfile == PerformanceProfile.STANDARD) {
                        stringResource(R.string.profile_standard_desc)
                    } else {
                        stringResource(R.string.profile_pro_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TechnicalSlate
                )
            }

            // Viewfinder Defaults
            SettingsCard(title = stringResource(R.string.settings_viewfinder_section)) {
                Text(
                    text = "Overlay Grid",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OpticalWhite
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GridMode.entries.forEach { mode ->
                        val selected = uiState.settings.gridMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.setGridMode(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberGold.copy(alpha = 0.2f),
                                selectedLabelColor = AmberGold
                            ),
                            modifier = Modifier.testTag("grid_chip_${mode.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                ToggleSettingRow(
                    title = "Horizon alignment guidance",
                    subtitle = "Function B — live sensor roll overlay (distinct from EIS & post-crop)",
                    checked = uiState.settings.showHorizonLevel,
                    onCheckedChange = { viewModel.setShowHorizonLevel(it) },
                    testTag = "switch_horizon_level"
                )

                Spacer(modifier = Modifier.height(10.dp))
                ToggleSettingRow(
                    title = "Screen / UI orientation lock",
                    subtitle = "Function A — locks viewfinder interface rotation only",
                    checked = uiState.settings.uiOrientationLocked,
                    onCheckedChange = { viewModel.setUiOrientationLocked(it) },
                    testTag = "switch_orientation_lock"
                )

                Spacer(modifier = Modifier.height(10.dp))
                ToggleSettingRow(
                    title = "Volume button shutter",
                    subtitle = "Use physical Volume Up/Down to capture photo or toggle video recording",
                    checked = uiState.settings.volumeShutterEnabled,
                    onCheckedChange = { viewModel.setVolumeShutterEnabled(it) },
                    testTag = "switch_volume_shutter"
                )
            }

            // Groq AI Proxy Config (Hardened Zero-Secret Architecture)
            SettingsCard(title = stringResource(R.string.settings_ai_proxy_section)) {
                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AmberGold,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = OpticalWhite,
                    unfocusedTextColor = OpticalWhite,
                    focusedLabelColor = AmberGold,
                    unfocusedLabelColor = TechnicalSlate,
                    cursorColor = AmberGold
                )

                OutlinedTextField(
                    value = uiState.draftProxyUrl,
                    onValueChange = { viewModel.onDraftProxyUrlChange(it) },
                    label = { Text(stringResource(R.string.settings_proxy_url_label)) },
                    placeholder = { Text(stringResource(R.string.settings_proxy_url_hint)) },
                    singleLine = true,
                    colors = fieldColors,
                    leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = AmberGold) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("proxy_url_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = uiState.draftPrimaryModel,
                    onValueChange = { viewModel.onDraftPrimaryModelChange(it) },
                    label = { Text(stringResource(R.string.settings_vision_model_label)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("primary_model_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = uiState.draftOptionalTextModel,
                    onValueChange = { viewModel.onDraftOptionalTextModelChange(it) },
                    label = { Text(stringResource(R.string.settings_text_model_label)) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("optional_text_model_input")
                )

                Spacer(modifier = Modifier.height(12.dp))

                ToggleSettingRow(
                    title = stringResource(R.string.settings_consent_label),
                    subtitle = stringResource(R.string.settings_consent_desc),
                    checked = uiState.draftConsentRequired,
                    onCheckedChange = { viewModel.onDraftConsentChange(it) },
                    testTag = "switch_upload_consent"
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.saveProxyConfig() },
                        colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_proxy_config_button")
                    ) {
                        Text(stringResource(R.string.settings_save_proxy), style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = { viewModel.testProxyConnection() },
                        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("test_proxy_connection_button")
                    ) {
                        Text(
                            text = stringResource(R.string.settings_test_proxy),
                            style = MaterialTheme.typography.labelLarge,
                            color = AmberGold
                        )
                    }
                }

                if (uiState.savedBannerVisible) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Configuration saved to DataStore.",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusSupported
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                ProxyHealthStatusBanner(health = uiState.proxyHealth)
            }

            // Security Disclosure
            Surface(
                color = CharcoalElevated,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = AmberGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_security_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = TechnicalSlate
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ProxyHealthStatusBanner(health: ProxyHealthResult) {
    if (health is ProxyHealthResult.Idle) return

    val (tint, text) = when (health) {
        ProxyHealthResult.Idle -> TechnicalSlate to ""
        ProxyHealthResult.Checking -> AmberGold to "Checking proxy endpoint & server-side model availability…"
        ProxyHealthResult.Unconfigured -> TechnicalSlate to "No proxy endpoint configured yet. Deploy backend/ over HTTPS first."
        is ProxyHealthResult.CleartextRejected -> StatusAlert to "Rejected: ${health.reason}"
        is ProxyHealthResult.Connected -> StatusSupported to "Connected · Primary: ${health.activePrimaryModel} · Fallback: ${health.activeFallbackModel ?: "none"} · Retention: ${health.retentionPolicy}"
        is ProxyHealthResult.Unauthorized -> StatusAlert to health.message
        is ProxyHealthResult.RateLimited -> StatusAlert to "Rate limited (HTTP 429)${health.retryAfterSeconds?.let { " · Retry in ${it}s" } ?: ""}"
        is ProxyHealthResult.ModelUnavailable -> AmberGold to "Requested '${health.requestedModel}' unavailable on server. Suggested fallback: ${health.suggestedFallback ?: "configure another model"}."
        is ProxyHealthResult.Failed -> StatusAlert to health.message
    }

    Surface(
        color = tint.copy(alpha = 0.1f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("proxy_health_status")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (health is ProxyHealthResult.Checking) {
                CircularProgressIndicator(
                    color = AmberGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = tint
            )
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        color = CharcoalSurface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = AmberGold
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = OpticalWhite)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TechnicalSlate)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OledBlack,
                checkedTrackColor = AmberGold,
                uncheckedTrackColor = CharcoalElevated
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
