package com.example.feature.camera

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.example.core.camera.HorizonLockSurfaceProcessor
import com.example.ui.theme.AmberGold
import com.example.ui.theme.OpticalWhite
import kotlin.math.abs

/**
 * Samsung Super Steady-style visual Horizon Lock viewfinder guide.
 * - Fixed amber-gold corner brackets mark the stabilized level crop frame.
 * - A subtle center horizon reticle rotates smoothly with live device tilt so users
 *   get instant tactile visual confirmation that Horizontal Lock is actively leveling the shot.
 */
@Composable
fun HorizonLockGuideOverlay(
    rollDegrees: Float,
    modifier: Modifier = Modifier
) {
    val clampedRoll = rollDegrees.coerceIn(
        -HorizonLockSurfaceProcessor.MAX_LOCK_DEGREES,
        HorizonLockSurfaceProcessor.MAX_LOCK_DEGREES
    )
    val smoothRoll by animateFloatAsState(
        targetValue = clampedRoll,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "hlock_guide_roll"
    )
    val isLockedLevel = abs(smoothRoll) <= 1.2f

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val zoom = HorizonLockSurfaceProcessor.computeHorizonZoomFactor(
            abs(smoothRoll),
            aspectRatio = if (h > 0f) w / h else 9f / 16f
        )
        // Inner stabilized crop rectangle scales inward smoothly to show exact H-LOCK safe margin
        val padFrac = ((1f - (1f / zoom)) * 0.5f).coerceIn(0.05f, 0.22f)
        val left = w * padFrac
        val right = w * (1f - padFrac)
        val top = h * padFrac
        val bottom = h * (1f - padFrac)
        val cornerLen = 22.dp.toPx()
        val stroke = 2.dp.toPx()
        val frameColor = if (isLockedLevel) AmberGold else AmberGold.copy(alpha = 0.82f)

        // Four corner brackets (top-left, top-right, bottom-left, bottom-right)
        drawLine(frameColor, Offset(left, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        drawLine(frameColor, Offset(left, top), Offset(left, top + cornerLen), stroke, StrokeCap.Round)

        drawLine(frameColor, Offset(right, top), Offset(right - cornerLen, top), stroke, StrokeCap.Round)
        drawLine(frameColor, Offset(right, top), Offset(right, top + cornerLen), stroke, StrokeCap.Round)

        drawLine(frameColor, Offset(left, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        drawLine(frameColor, Offset(left, bottom), Offset(left, bottom - cornerLen), stroke, StrokeCap.Round)

        drawLine(frameColor, Offset(right, bottom), Offset(right - cornerLen, bottom), stroke, StrokeCap.Round)
        drawLine(frameColor, Offset(right, bottom), Offset(right, bottom - cornerLen), stroke, StrokeCap.Round)

        val cx = w / 2f
        val cy = h / 2f
        val halfSpan = 56.dp.toPx()
        val centerGap = 14.dp.toPx()

        // Fixed dead-level reference ticks (white)
        drawLine(OpticalWhite.copy(alpha = 0.55f), Offset(cx - halfSpan - 16.dp.toPx(), cy), Offset(cx - halfSpan - 4.dp.toPx(), cy), 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(OpticalWhite.copy(alpha = 0.55f), Offset(cx + halfSpan + 4.dp.toPx(), cy), Offset(cx + halfSpan + 16.dp.toPx(), cy), 1.5.dp.toPx(), StrokeCap.Round)

        // Counter-rotated active horizon bar locked level with gravity
        rotate(degrees = -smoothRoll, pivot = Offset(cx, cy)) {
            val lineColor = if (isLockedLevel) AmberGold else OpticalWhite
            drawLine(lineColor, Offset(cx - halfSpan, cy), Offset(cx - centerGap, cy), 2.dp.toPx(), StrokeCap.Round)
            drawLine(lineColor, Offset(cx + centerGap, cy), Offset(cx + halfSpan, cy), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}
