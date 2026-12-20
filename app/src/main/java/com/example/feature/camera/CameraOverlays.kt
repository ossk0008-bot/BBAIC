package com.example.feature.camera

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.example.domain.model.FocusReticleState
import com.example.domain.model.FocusStatus
import com.example.domain.model.GridMode
import com.example.domain.model.HorizonReading
import com.example.ui.theme.AmberGold
import com.example.ui.theme.HudScrim
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.StatusAlert
import kotlin.math.abs

@Composable
fun ViewfinderGridOverlay(
    gridMode: GridMode,
    modifier: Modifier = Modifier
) {
    if (gridMode == GridMode.OFF) return
    val lineColor = OpticalWhite.copy(alpha = 0.28f)

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val stroke = 1.dp.toPx()

        when (gridMode) {
            GridMode.RULE_OF_THIRDS -> {
                for (i in 1..2) {
                    val x = w * i / 3f
                    val y = h * i / 3f
                    drawLine(lineColor, Offset(x, 0f), Offset(x, h), stroke)
                    drawLine(lineColor, Offset(0f, y), Offset(w, y), stroke)
                }
            }
            GridMode.GOLDEN_RATIO -> {
                val r1 = 0.382f
                val r2 = 0.618f
                drawLine(lineColor, Offset(w * r1, 0f), Offset(w * r1, h), stroke)
                drawLine(lineColor, Offset(w * r2, 0f), Offset(w * r2, h), stroke)
                drawLine(lineColor, Offset(0f, h * r1), Offset(w, h * r1), stroke)
                drawLine(lineColor, Offset(0f, h * r2), Offset(w, h * r2), stroke)
            }
            GridMode.CROSSHAIR -> {
                val cx = w / 2f
                val cy = h / 2f
                val arm = 24.dp.toPx()
                drawLine(AmberGold.copy(alpha = 0.65f), Offset(cx - arm, cy), Offset(cx + arm, cy), stroke * 1.4f)
                drawLine(AmberGold.copy(alpha = 0.65f), Offset(cx, cy - arm), Offset(cx, cy + arm), stroke * 1.4f)
                drawCircle(OpticalWhite.copy(alpha = 0.22f), radius = 32.dp.toPx(), center = Offset(cx, cy), style = Stroke(stroke))
            }
            GridMode.OFF -> Unit
        }
    }
}

@Composable
fun HorizonLevelOverlay(
    reading: HorizonReading,
    modifier: Modifier = Modifier
) {
    if (!reading.isAvailable) return

    val animatedRoll by animateFloatAsState(
        targetValue = reading.rollDegrees,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "horizon_roll"
    )
    val accentColor = if (reading.isLevel) AmberGold else OpticalWhite.copy(alpha = 0.68f)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(width = 210.dp, height = 44.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val stroke = if (reading.isLevel) 2.2.dp.toPx() else 1.4.dp.toPx()

            // Fixed outer reference ticks
            drawLine(OpticalWhite.copy(alpha = 0.42f), Offset(cx - 88.dp.toPx(), cy), Offset(cx - 64.dp.toPx(), cy), 1.5.dp.toPx(), StrokeCap.Round)
            drawLine(OpticalWhite.copy(alpha = 0.42f), Offset(cx + 64.dp.toPx(), cy), Offset(cx + 88.dp.toPx(), cy), 1.5.dp.toPx(), StrokeCap.Round)

            // Rotating artificial horizon bar
            rotate(degrees = -animatedRoll, pivot = Offset(cx, cy)) {
                drawLine(
                    color = accentColor,
                    start = Offset(cx - 56.dp.toPx(), cy),
                    end = Offset(cx - 12.dp.toPx(), cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = accentColor,
                    start = Offset(cx + 12.dp.toPx(), cy),
                    end = Offset(cx + 56.dp.toPx(), cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }
        }

        Surface(
            color = HudScrim,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(top = 34.dp)
        ) {
            val deg = abs(reading.rollDegrees)
            Text(
                text = String.format(java.util.Locale.US, "%s%.1f°", if (reading.isLevel) "LVL " else "", deg),
                style = MaterialTheme.typography.labelSmall,
                color = if (reading.isLevel) AmberGold else OpticalWhite,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun FocusReticleOverlay(
    reticle: FocusReticleState,
    containerWidthPx: Float,
    containerHeightPx: Float,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = when (reticle.status) {
            FocusStatus.FOCUSING -> 1.2f
            FocusStatus.LOCKED -> 0.92f
            FocusStatus.FAILED -> 1.0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioLowBouncy),
        label = "focus_reticle_scale"
    )
    val color: Color = when (reticle.status) {
        FocusStatus.FOCUSING -> OpticalWhite
        FocusStatus.LOCKED -> AmberGold
        FocusStatus.FAILED -> StatusAlert
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = reticle.normalizedX * containerWidthPx
        val cy = reticle.normalizedY * containerHeightPx
        val boxSize = 68.dp.toPx() * scale
        val half = boxSize / 2f
        val stroke = 1.6.dp.toPx()
        val corner = 12.dp.toPx()

        // Outer precision corner brackets
        drawRect(
            color = color.copy(alpha = 0.25f),
            topLeft = Offset(cx - half, cy - half),
            size = Size(boxSize, boxSize),
            style = Stroke(width = 1.dp.toPx())
        )
        // Top-left
        drawLine(color, Offset(cx - half, cy - half), Offset(cx - half + corner, cy - half), stroke)
        drawLine(color, Offset(cx - half, cy - half), Offset(cx - half, cy - half + corner), stroke)
        // Top-right
        drawLine(color, Offset(cx + half, cy - half), Offset(cx + half - corner, cy - half), stroke)
        drawLine(color, Offset(cx + half, cy - half), Offset(cx + half, cy - half + corner), stroke)
        // Bottom-left
        drawLine(color, Offset(cx - half, cy + half), Offset(cx - half + corner, cy + half), stroke)
        drawLine(color, Offset(cx - half, cy + half), Offset(cx - half, cy + half - corner), stroke)
        // Bottom-right
        drawLine(color, Offset(cx + half, cy + half), Offset(cx + half - corner, cy + half), stroke)
        drawLine(color, Offset(cx + half, cy + half), Offset(cx + half, cy + half - corner), stroke)

        drawCircle(color, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
    }
}
