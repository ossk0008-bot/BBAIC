package com.example.feature.camera

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ai.LiveEnhanceSnapshot
import com.example.domain.model.AiSuggestedSettings
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OledBlack
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import com.example.ui.theme.TechnicalSlate
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Floating unobtrusive Live Groq AI Camera Enhance HUD card shown when AI LIVE is active.
 */
@Composable
fun LiveEnhanceHudCard(
    snapshot: LiveEnhanceSnapshot,
    onApplySuggested: (AiSuggestedSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudScrim,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .testTag("live_enhance_hud_card")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (snapshot.isRequestInFlight) {
                CircularProgressIndicator(color = AmberGold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            } else {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = AmberGold, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                val title = snapshot.latestAnalysis?.scene ?: "AI LIVE ENHANCE"
                Text(title, style = MaterialTheme.typography.labelSmall, color = AmberGold, maxLines = 1)
                val detail = snapshot.headlineTip ?: snapshot.statusNote ?: "Listening to live scene…"
                val detailColor = if (snapshot.headlineTip == null && snapshot.statusNote != null && snapshot.latestAnalysis == null) {
                    StatusAlert
                } else OpticalWhite
                Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor, maxLines = 2)
            }
            snapshot.latestAnalysis?.suggestedSettings?.let { suggested ->
                if (suggested.iso != null || suggested.shutterSpeedDenom != null || suggested.exposureCompensationEv != null || suggested.whiteBalanceHint != null) {
                    Surface(
                        onClick = { onApplySuggested(suggested) },
                        color = AmberGold,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("live_enhance_apply_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, tint = OledBlack, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.size(3.dp))
                            Text("Apply", style = MaterialTheme.typography.labelSmall, color = OledBlack)
                        }
                    }
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.testTag("live_enhance_close_button")) {
                Icon(Icons.Outlined.Close, contentDescription = "Stop AI Live Enhance", tint = TechnicalSlate, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun LiveEnhanceConsentDialog(
    modelId: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CharcoalSurface,
        titleContentColor = OpticalWhite,
        textContentColor = TechnicalSlate,
        title = { Text(stringResource(R.string.ai_live_consent_title)) },
        text = { Text(stringResource(R.string.ai_live_consent_body, modelId)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = AmberGold, contentColor = OledBlack),
                modifier = Modifier.testTag("ai_live_consent_confirm")
            ) {
                Text(stringResource(R.string.ai_live_consent_enable))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.gallery_cancel), color = OpticalWhite)
            }
        }
    )
}

/**
 * Grabs a downscaled live frame bitmap smoothly from a PreviewView running in PERFORMANCE
 * (SurfaceView) mode using Android's PixelCopy API (API 24+), falling back to previewView.bitmap.
 */
suspend fun captureSmoothPreviewBitmap(previewView: PreviewView): Bitmap? {
    // Try direct TextureView bitmap first if available
    previewView.bitmap?.let { return it }
    val surfaceView = findSurfaceView(previewView) ?: return null
    if (surfaceView.width <= 0 || surfaceView.height <= 0 || !surfaceView.holder.surface.isValid) return null

    // Downscale aggressively right inside PixelCopy so GPU readback takes <5 ms
    val targetW = (surfaceView.width / 2).coerceIn(240, 640)
    val targetH = ((targetW.toFloat() / surfaceView.width.toFloat()) * surfaceView.height.toFloat()).toInt().coerceIn(240, 640)
    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)

    return suspendCancellableCoroutine { cont ->
        runCatching {
            PixelCopy.request(
                surfaceView,
                bmp,
                { result ->
                    if (result == PixelCopy.SUCCESS) {
                        cont.resume(bmp)
                    } else {
                        bmp.recycle()
                        cont.resume(null)
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }.onFailure {
            bmp.recycle()
            cont.resume(null)
        }
    }
}

private fun findSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            findSurfaceView(view.getChildAt(i))?.let { return it }
        }
    }
    return null
}
