package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.network.NetworkType
import com.example.ui.theme.AccentMuted
import com.example.ui.theme.AccentPrimary
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElevatedCarbon
import com.example.ui.theme.GlassBorder
import kotlinx.coroutines.delay
import kotlin.math.abs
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
    isStillwaterActive: Boolean = false,
    savedBytesRatio: Float = 0.25f,
    hushPulseSeq: Int = 0,
    isSheetOpen: Boolean = false,
    onPositionCommitted: (Float, Float) -> Unit,
    onOpenSheet: (Offset) -> Unit,
    onFlickPrevTab: () -> Unit = {},
    onFlickNextTab: () -> Unit = {},
    onFlickNewTab: () -> Unit = {},
    onQuickBack: () -> Unit = {},
    onQuickReload: () -> Unit = {},
    onQuickToggleFreeze: () -> Unit = {},
    onQuickCutStreams: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val orbSizeDp = 52.dp
    val orbSizePx = with(density) { orbSizeDp.toPx() }
    val edgeMarginPx = with(density) { 14.dp.toPx() }

    val stillwaterLit = isStillwaterActive || isPageFrozen || frozenCount > 0

    // Breathing scale pulse while idle
    val infiniteTransition = rememberInfiniteTransition(label = "halo_breathe")
    val breatheScale by infiniteTransition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    // 3s idle dim to 35% opacity
    var lastActivityMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isDimmed by remember { mutableStateOf(false) }
    var showQuickWheel by remember { mutableStateOf(false) }
    var isSquishing by remember { mutableStateOf(false) }
    var hushPulseActive by remember { mutableStateOf(false) }

    LaunchedEffect(lastActivityMs, stillwaterLit, isAiRunning, showQuickWheel, isSheetOpen) {
        if (stillwaterLit || isAiRunning || showQuickWheel || isSheetOpen) {
            isDimmed = false
            return@LaunchedEffect
        }
        isDimmed = false
        delay(3_000L)
        isDimmed = true
    }

    LaunchedEffect(hushPulseSeq) {
        if (hushPulseSeq > 0) {
            isDimmed = false
            lastActivityMs = System.currentTimeMillis()
            hushPulseActive = true
            delay(520L)
            hushPulseActive = false
        }
    }

    LaunchedEffect(isSquishing) {
        if (isSquishing) {
            delay(160L)
            isSquishing = false
        }
    }

    val targetAlpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.35f else 1f,
        animationSpec = tween(420),
        label = "orb_dim"
    )

    val squishX by animateFloatAsState(
        targetValue = if (isSquishing) 0.84f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "squish_x"
    )
    val squishY by animateFloatAsState(
        targetValue = if (isSquishing) 1.14f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "squish_y"
    )

    val hushRingScale by animateFloatAsState(
        targetValue = if (hushPulseActive) 1.24f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        label = "hush_pulse"
    )

    val morphProgress by animateFloatAsState(
        targetValue = if (isSheetOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "morph_lines"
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
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "halo_x"
        )
        val animatedY by animateFloatAsState(
            targetValue = targetY,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "halo_y"
        )

        val currentX = if (isDragging) targetX else animatedX
        val currentY = if (isDragging) targetY else animatedY

        val pxX = (edgeMarginPx + currentX.coerceIn(0f, 1f) * usableW).roundToInt()
        val pxY = (edgeMarginPx + currentY.coerceIn(0.06f, 0.90f) * usableH).roundToInt()
        val orbCenter = Offset(pxX + orbSizePx / 2f, pxY + orbSizePx / 2f)

        // Long-press Radial Action Wheel positioned cleanly beside the orb
        val isOnRightHalf = currentX >= 0.5f
        AnimatedVisibility(
            visible = showQuickWheel && !isSheetOpen,
            enter = scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)) + fadeIn(),
            exit = scaleOut(tween(150)) + fadeOut(),
            modifier = Modifier
                .offset {
                    val wheelOffsetX = if (isOnRightHalf) (pxX - with(density) { 216.dp.roundToPx() }).coerceAtLeast(12)
                    else (pxX + with(density) { 64.dp.roundToPx() })
                    IntOffset(wheelOffsetX, (pxY - with(density) { 4.dp.roundToPx() }).coerceAtLeast(16))
                }
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(CarbonSurface.copy(alpha = 0.95f))
                    .border(1.dp, GlassBorder, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                IconButton(onClick = {
                    showQuickWheel = false
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onQuickBack()
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AccentPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = {
                    showQuickWheel = false
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onQuickReload()
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = AccentPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = {
                    showQuickWheel = false
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onQuickToggleFreeze()
                }) {
                    Icon(
                        Icons.Rounded.AcUnit,
                        contentDescription = "Toggle Stillwater Freeze",
                        tint = if (stillwaterLit) AccentPrimary else AccentMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = {
                    showQuickWheel = false
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onQuickCutStreams()
                }) {
                    Icon(Icons.Rounded.StopCircle, contentDescription = "Hush cut streams", tint = AccentPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // The 52dp Living Halo Glass Orb
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset(pxX, pxY) }
                .size(orbSizeDp)
                .minimumInteractiveComponentSize()
                .graphicsLayer {
                    val base = if (isDragging) 1.08f else breatheScale
                    scaleX = base * squishX * hushRingScale
                    scaleY = base * squishY * hushRingScale
                }
                .alpha(targetAlpha)
                .testTag("floating_pulse_orb")
                .semantics { contentDescription = "HALO orb controls (${networkType.label})" }
                .shadow(14.dp, CircleShape)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            ElevatedCarbon.copy(alpha = 0.94f),
                            CarbonSurface.copy(alpha = 0.92f)
                        )
                    )
                )
                .pointerInput(usableW, usableH) {
                    detectTapGestures(
                        onTap = {
                            lastActivityMs = System.currentTimeMillis()
                            if (showQuickWheel) {
                                showQuickWheel = false
                            } else {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenSheet(orbCenter)
                            }
                        },
                        onLongPress = {
                            lastActivityMs = System.currentTimeMillis()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showQuickWheel = !showQuickWheel
                        }
                    )
                }
                .pointerInput(usableW, usableH) {
                    var totalDx = 0f
                    var totalDy = 0f
                    detectDragGestures(
                        onDragStart = {
                            lastActivityMs = System.currentTimeMillis()
                            showQuickWheel = false
                            isDragging = true
                            totalDx = 0f
                            totalDy = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            // Fast flick gestures: up -> new tab, horizontal swipe -> switch tabs
                            val movedSmallDistance = abs(totalDx) < usableW * 0.35f && abs(totalDy) < usableH * 0.25f
                            if (movedSmallDistance && totalDy < -60f && abs(totalDy) > abs(totalDx) * 1.4f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isSquishing = true
                                targetX = xFraction
                                targetY = yFraction
                                onFlickNewTab()
                            } else if (movedSmallDistance && abs(totalDx) > 65f && abs(totalDx) > abs(totalDy) * 1.6f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isSquishing = true
                                targetX = xFraction
                                targetY = yFraction
                                if (totalDx < 0f) onFlickNextTab() else onFlickPrevTab()
                            } else {
                                val snappedX = if (targetX < 0.5f) 0f else 1f
                                val clampedY = targetY.coerceIn(0.08f, 0.90f)
                                targetX = snappedX
                                targetY = clampedY
                                isSquishing = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPositionCommitted(snappedX, clampedY)
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            targetX = if (targetX < 0.5f) 0f else 1f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDx += dragAmount.x
                            totalDy += dragAmount.y
                            targetX = (targetX + dragAmount.x / usableW).coerceIn(0f, 1f)
                            targetY = (targetY + dragAmount.y / usableH).coerceIn(0.06f, 0.90f)
                        }
                    )
                }
        ) {
            // Live Data Telemetry Ring + Four Vector Lines (morphing to close glyph when sheet is open)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeRing = 2.dp.toPx()
                val inset = strokeRing + 1.5.dp.toPx()
                val arcSize = size.width - inset * 2f

                // Track ring
                drawCircle(
                    color = GlassBorder.copy(alpha = 0.7f),
                    radius = arcSize / 2f,
                    style = Stroke(width = strokeRing)
                )

                // Saved data / Stillwater state arc
                val ringColor = when {
                    stillwaterLit || hushPulseActive -> Color.White
                    budgetExceeded -> AccentMuted
                    else -> AccentPrimary.copy(alpha = 0.85f)
                }
                val sweep = if (stillwaterLit) 360f else (savedBytesRatio.coerceIn(0.12f, 1f) * 360f)
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(arcSize, arcSize),
                    style = Stroke(width = strokeRing, cap = StrokeCap.Round)
                )

                // 4 vector strokes inward toward center, morphing smoothly into X when sheet opens
                val cx = size.width / 2f
                val cy = size.height / 2f
                val lineStroke = 1.9.dp.toPx()
                val span = size.width * 0.17f

                if (stillwaterLit && !isSheetOpen) {
                    // Clean Stillwater hold bars
                    drawLine(
                        color = Color.White,
                        start = Offset(cx - span * 0.48f, cy - span * 0.7f),
                        end = Offset(cx - span * 0.48f, cy + span * 0.7f),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(cx + span * 0.48f, cy - span * 0.7f),
                        end = Offset(cx + span * 0.48f, cy + span * 0.7f),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round
                    )
                } else {
                    // 4 inward strokes (N/S/E/W -> rotating 45deg to X on tap)
                    val angleRot = morphProgress * 45f
                    val innerR = span * (1f - morphProgress * 0.9f)
                    val outerR = span * 1.15f
                    for (i in 0 until 4) {
                        val deg = i * 90f + angleRot
                        val rad = Math.toRadians(deg.toDouble())
                        val cosA = kotlin.math.cos(rad).toFloat()
                        val sinA = kotlin.math.sin(rad).toFloat()
                        drawLine(
                            color = if (i % 2 == 0) AccentPrimary else AccentMuted,
                            start = Offset(cx + cosA * outerR, cy + sinA * outerR),
                            end = Offset(cx + cosA * innerR, cy + sinA * innerR),
                            strokeWidth = lineStroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            if (activeDownloadCount > 0 || isAiRunning) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-9).dp, y = 9.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(AccentPrimary)
                )
            }
        }
    }
}
