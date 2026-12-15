package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.CornerAnchor
import com.example.network.NetworkType
import com.example.ui.theme.AmberGuard
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedCarbon
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MintVerified
import com.example.ui.theme.PulseViolet
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.TextPrimary

@Composable
fun CornerPulseHandle(
    anchor: CornerAnchor,
    networkType: NetworkType,
    isAiRunning: Boolean,
    queuedCount: Int,
    budgetExceeded: Boolean,
    cellularMbUsed: Float,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse_ring")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val accentColor by animateColorAsState(
        targetValue = when {
            budgetExceeded -> SignalCoral
            isAiRunning -> PulseViolet
            queuedCount > 0 -> AmberGuard
            networkType == NetworkType.CELLULAR_METERED -> ElectricCyan
            else -> MintVerified
        },
        label = "handle_accent"
    )

    val cornerShape = when (anchor) {
        CornerAnchor.BOTTOM_RIGHT, CornerAnchor.TOP_RIGHT ->
            RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 10.dp, bottomEnd = 10.dp)
        CornerAnchor.BOTTOM_LEFT ->
            RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp, topStart = 10.dp, bottomStart = 10.dp)
    }

    val borderAlpha = if (isAiRunning || queuedCount > 0) pulseAlpha else 0.65f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .testTag("corner_pulse_handle")
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 48.dp)
            .shadow(12.dp, cornerShape, ambientColor = accentColor.copy(alpha = 0.35f))
            .clip(cornerShape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        CarbonSurface.copy(alpha = 0.94f),
                        ElevatedCarbon.copy(alpha = 0.94f)
                    )
                )
            )
            .border(
                width = 1.25.dp,
                color = accentColor.copy(alpha = borderAlpha),
                shape = cornerShape
            )
            .pointerInput(anchor) {
                var dragAccumulated = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulated = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        dragAccumulated += dragAmount
                        val swipedInward = when (anchor) {
                            CornerAnchor.BOTTOM_RIGHT, CornerAnchor.TOP_RIGHT -> dragAccumulated < -36f
                            CornerAnchor.BOTTOM_LEFT -> dragAccumulated > 36f
                        }
                        if (swipedInward) {
                            dragAccumulated = 0f
                            onOpenDrawer()
                        }
                    }
                )
            }
            .clickable(
                onClickLabel = stringResource(R.string.cd_corner_handle),
                onClick = onOpenDrawer
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.18f))
                .border(1.dp, accentColor.copy(alpha = 0.7f), CircleShape)
        ) {
            Icon(
                imageVector = when {
                    isAiRunning -> Icons.Rounded.Bolt
                    networkType == NetworkType.CELLULAR_METERED -> Icons.Rounded.CellTower
                    networkType == NetworkType.WIFI_UNMETERED -> Icons.Rounded.Wifi
                    else -> Icons.Rounded.Shield
                },
                contentDescription = stringResource(R.string.cd_corner_handle),
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
        }

        val statusLabel = when {
            isAiRunning -> "RUN"
            queuedCount > 0 -> "Q:$queuedCount"
            budgetExceeded -> "CAP"
            else -> String.format("%.1fM", cellularMbUsed)
        }

        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary
        )
    }
}
