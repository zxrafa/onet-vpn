package com.onet.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onet.vpn.model.VpnState
import com.onet.vpn.ui.theme.LocalONetPalette

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    elevated: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalONetPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val surfaceColor = if (elevated) palette.glassSurfaceElevated else palette.glassSurface

    Surface(
        modifier = modifier
            .shadow(
                elevation = if (palette.isDark) 4.dp else 10.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.3f else 0.05f),
                spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.35f else 0.06f)
            )
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = surfaceColor,
        border = BorderStroke(1.dp, palette.glassBorder)
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val palette = LocalONetPalette.current
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(palette.pillNeutralBg.copy(alpha = 0.85f))
            .border(1.dp, palette.glassBorder, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = dotColor,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = palette.textPrimary
        )
    }
}

@Composable
fun PowerOrbButton(
    vpnState: VpnState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalONetPalette.current

    val primaryTone by animateColorAsState(
        targetValue = when (vpnState) {
            is VpnState.Connected -> palette.connected
            is VpnState.Connecting, is VpnState.Reconnecting -> palette.connecting
            is VpnState.Error -> palette.error
            is VpnState.Disconnected -> palette.accent
        },
        animationSpec = tween(350),
        label = "orbTone"
    )

    val isTransitioning = vpnState is VpnState.Connecting || vpnState is VpnState.Reconnecting
    val isConnected = vpnState is VpnState.Connected

    val infinite = rememberInfiniteTransition(label = "orbPulse")
    val pulseScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (isConnected || isTransitioning) 1.07f else 1.015f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isTransitioning) 900 else 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val buttonLabel = when (vpnState) {
        is VpnState.Connected -> "Conectado"
        is VpnState.Connecting -> "Conectando"
        is VpnState.Reconnecting -> "Reconectando"
        is VpnState.Error -> "Tentar novamente"
        is VpnState.Disconnected -> "Conectar"
    }

    Box(
        modifier = modifier.size(220.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer subtle glass halo ring
        Box(
            modifier = Modifier
                .size(204.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(primaryTone.copy(alpha = if (palette.isDark) 0.12f else 0.08f))
                .border(
                    width = 1.dp,
                    color = primaryTone.copy(alpha = 0.22f),
                    shape = CircleShape
                )
        )

        // Middle frosted ring
        Box(
            modifier = Modifier
                .size(168.dp)
                .clip(CircleShape)
                .background(palette.glassSurfaceElevated)
                .border(1.dp, palette.glassBorder, CircleShape)
        )

        // Main interactive circular orb
        Box(
            modifier = Modifier
                .size(144.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    ambientColor = primaryTone.copy(alpha = 0.25f),
                    spotColor = primaryTone.copy(alpha = 0.30f)
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            primaryTone,
                            primaryTone.copy(alpha = 0.86f)
                        )
                    )
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isTransitioning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(38.dp),
                        color = Color.White,
                        strokeWidth = 3.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = buttonLabel,
                        tint = Color.White,
                        modifier = Modifier.size(42.dp)
                    )
                }
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
    }
}
