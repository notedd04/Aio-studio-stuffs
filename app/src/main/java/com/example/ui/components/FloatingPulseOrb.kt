package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.network.NetworkType
import com.example.ui.theme.AccentPrimary
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun FloatingPulseOrb(
    xFraction: Float,
    yFraction: Float,
    networkType: NetworkType,
    isAiRunning: Boolean,
    frozenCount: Int,
    activeDownloadCount: Int,
    budgetExceeded: Boolean,
    isPageFrozen: Boolean = false,
    onPositionCommitted: (Float, Float) -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val orbSizeDp = 48.dp
    val orbSizePx = with(density) { orbSizeDp.toPx() }
    val edgeMarginPx = with(density) { 12.dp.toPx() }

    val borderColor = if (isPageFrozen || frozenCount > 0 || isAiRunning || budgetExceeded) {
        AccentPrimary.copy(alpha = 0.55f)
    } else {
        GlassBorder
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val usableW = (maxW - orbSizePx - edgeMarginPx * 2f).coerceAtLeast(1f)
        val usableH = (maxH - orbSizePx - edgeMarginPx * 2f).coerceAtLeast(1f)

        var targetX by remember { mutableFloatStateOf(xFraction) }
        var targetY by remember { mutableFloatStateOf(yFraction) }
        var isDragging by remember { mutableStateOf(false) }

        LaunchedEffect(xFraction, yFraction) {
            if (!isDragging) {
                targetX = xFraction
                targetY = yFraction
            }
        }

        val animatedX by animateFloatAsState(
            targetValue = targetX,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "handle_x"
        )
        val animatedY by animateFloatAsState(
            targetValue = targetY,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "handle_y"
        )

        val currentX = if (isDragging) targetX else animatedX
        val currentY = if (isDragging) targetY else animatedY

        val pxX = (edgeMarginPx + currentX.coerceIn(0f, 1f) * usableW).roundToInt()
        val pxY = (edgeMarginPx + currentY.coerceIn(0.06f, 0.92f) * usableH).roundToInt()

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset(pxX, pxY) }
                .size(orbSizeDp)
                .minimumInteractiveComponentSize()
                .testTag("floating_pulse_orb")
                .semantics { contentDescription = "Open browser controls (${networkType.label})" }
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(CarbonSurface.copy(alpha = 0.94f))
                .border(1.dp, borderColor, CircleShape)
                .pointerInput(usableW, usableH) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = {
                            isDragging = false
                            val snappedX = if (targetX < 0.5f) 0f else 1f
                            val clampedY = targetY.coerceIn(0.08f, 0.90f)
                            targetX = snappedX
                            targetY = clampedY
                            onPositionCommitted(snappedX, clampedY)
                        },
                        onDragCancel = {
                            isDragging = false
                            val snappedX = if (targetX < 0.5f) 0f else 1f
                            targetX = snappedX
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            targetX = (targetX + dragAmount.x / usableW).coerceIn(0f, 1f)
                            targetY = (targetY + dragAmount.y / usableH).coerceIn(0.06f, 0.92f)
                        }
                    )
                }
                .clickable(onClick = onOpenSheet)
        ) {
            // Minimalist utility handle lines (pause bars when frozen, clean menu lines when live)
            Canvas(modifier = Modifier.size(18.dp)) {
                val stroke = 2.dp.toPx()
                if (isPageFrozen) {
                    val leftX = size.width * 0.34f
                    val rightX = size.width * 0.66f
                    drawLine(
                        color = AccentPrimary,
                        start = Offset(leftX, size.height * 0.22f),
                        end = Offset(leftX, size.height * 0.78f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = AccentPrimary,
                        start = Offset(rightX, size.height * 0.22f),
                        end = Offset(rightX, size.height * 0.78f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                } else {
                    val ys = listOf(0.28f, 0.50f, 0.72f)
                    val widths = listOf(0.84f, 0.62f, 0.84f)
                    ys.forEachIndexed { idx, yFrac ->
                        val startX = size.width * (1f - widths[idx]) / 2f
                        val endX = size.width - startX
                        drawLine(
                            color = if (idx == 1) TextSecondary else AccentPrimary,
                            start = Offset(startX, size.height * yFrac),
                            end = Offset(endX, size.height * yFrac),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            if (activeDownloadCount > 0 || isAiRunning || frozenCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-8).dp, y = 8.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(AccentPrimary)
                )
            }
        }
    }
}
