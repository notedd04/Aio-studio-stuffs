package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.network.NetworkType
import com.example.ui.theme.AmberGuard
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedCarbon
import com.example.ui.theme.MintVerified
import com.example.ui.theme.PulseViolet
import com.example.ui.theme.SignalCoral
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
    val orbSizeDp = 50.dp
    val orbSizePx = with(density) { orbSizeDp.toPx() }
    val edgeMarginPx = with(density) { 12.dp.toPx() }

    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_alpha"
    )

    val ringColor by animateColorAsState(
        targetValue = when {
            budgetExceeded -> SignalCoral
            isAiRunning -> PulseViolet
            frozenCount > 0 -> AmberGuard
            isPageFrozen -> ElectricCyan
            networkType == NetworkType.CELLULAR_METERED -> ElectricCyan
            else -> MintVerified
        },
        label = "orb_ring_color"
    )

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
            label = "orb_x"
        )
        val animatedY by animateFloatAsState(
            targetValue = targetY,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "orb_y"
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
                .semantics { contentDescription = "Open StudioPulse controls" }
                .shadow(14.dp, CircleShape, ambientColor = ringColor.copy(alpha = 0.45f))
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(ElevatedCarbon.copy(alpha = 0.96f), CarbonSurface.copy(alpha = 0.96f))
                    )
                )
                .border(
                    width = 1.6.dp,
                    color = ringColor.copy(alpha = if (isAiRunning || frozenCount > 0) pulseAlpha else 0.78f),
                    shape = CircleShape
                )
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
            // Crisp minimalist 4-point neural spark icon drawn in Canvas
            Canvas(modifier = Modifier.size(26.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.44f
                val innerR = size.minDimension * 0.14f

                drawCircle(
                    color = ringColor.copy(alpha = 0.28f),
                    radius = size.minDimension * 0.48f,
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                )

                val spark = Path().apply {
                    moveTo(cx, cy - outerR)
                    lineTo(cx + innerR, cy - innerR)
                    lineTo(cx + outerR, cy)
                    lineTo(cx + innerR, cy + innerR)
                    lineTo(cx, cy + outerR)
                    lineTo(cx - innerR, cy + innerR)
                    lineTo(cx - outerR, cy)
                    lineTo(cx - innerR, cy - innerR)
                    close()
                }
                drawPath(
                    path = spark,
                    brush = Brush.linearGradient(
                        colors = listOf(ElectricCyan, PulseViolet),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height)
                    )
                )
            }

            if (frozenCount > 0 || activeDownloadCount > 0 || isAiRunning || isPageFrozen) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-7).dp, y = 7.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isAiRunning -> PulseViolet
                                frozenCount > 0 -> AmberGuard
                                isPageFrozen -> ElectricCyan
                                else -> MintVerified
                            }
                        )
                        .border(1.dp, CarbonSurface, CircleShape)
                )
            }
        }
    }
}
