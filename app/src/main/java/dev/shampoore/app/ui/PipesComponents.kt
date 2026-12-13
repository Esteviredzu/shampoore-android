package dev.shampoore.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.shampoore.app.stats.PipeInfo
import dev.shampoore.app.stats.PipeState
import dev.shampoore.app.stats.SubflowStats
import dev.shampoore.app.stats.TransportNames
import dev.shampoore.app.stats.formatBytes
import dev.shampoore.app.stats.formatPercent
import dev.shampoore.app.stats.formatRate
import dev.shampoore.app.ui.theme.ShampooreAmberDark
import dev.shampoore.app.ui.theme.ShampooreAmberLight
import dev.shampoore.app.ui.theme.ShampooreSuccessDark
import dev.shampoore.app.ui.theme.ShampooreSuccessLight
import dev.shampoore.app.ui.theme.ShampooreWarningDark
import dev.shampoore.app.ui.theme.ShampooreWarningLight

@Composable
internal fun transportStateColor(state: PipeState): Color {
    val dark = isSystemInDarkTheme()
    return when (state) {
        PipeState.READY -> if (dark) ShampooreSuccessDark else ShampooreSuccessLight
        PipeState.CONNECTING -> if (dark) ShampooreAmberDark else ShampooreAmberLight
        PipeState.PENDING -> MaterialTheme.colorScheme.outline
        PipeState.DEGRADED -> if (dark) ShampooreWarningDark else ShampooreWarningLight
        PipeState.DEAD -> MaterialTheme.colorScheme.error
        PipeState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

internal fun transportStateLabel(state: PipeState): String = when (state) {
    PipeState.READY -> "Ready"
    PipeState.CONNECTING -> "Connecting\u2026"
    PipeState.PENDING -> "Pending"
    PipeState.DEGRADED -> "Degraded"
    PipeState.DEAD -> "Dead"
    PipeState.UNKNOWN -> "Unknown"
}

@Composable
internal fun TransportIndicator(state: PipeState, size: Dp = 8.dp) {
    val color = transportStateColor(state)
    when (state) {
        PipeState.CONNECTING -> {
            val transition = rememberInfiniteTransition(label = "transportPulse")
            val alpha by transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(900, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "transportPulseAlpha"
            )
            Box(
                modifier = Modifier
                    .size(size)
                    .alpha(alpha)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        PipeState.PENDING -> {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.55f))
            )
        }
        else -> {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransportChips(
    transports: List<PipeInfo>,
    names: TransportNames,
    onOpenStats: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpenStats
            ),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Multipipe",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (transports.size == 1) "1 transport" else "${transports.size} transports",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Open statistics",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                transports.forEachIndexed { index, transport ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        TransportIndicator(transport.state)
                        Text(
                            text = names.label(transport.name, index).ifBlank { transport.displayName },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransportStateBadge(state: PipeState) {
    val color = transportStateColor(state)
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.16f),
        contentColor = color
    ) {
        Text(
            text = transportStateLabel(state),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TransportMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun TransportCard(pipe: PipeInfo, stats: SubflowStats?, label: String) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TransportIndicator(pipe.state, size = 10.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (pipe.name.isNotBlank() && !pipe.name.equals(label, ignoreCase = true)) {
                        Text(
                            text = pipe.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                TransportStateBadge(pipe.state)
            }

            if (pipe.lastError.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = pipe.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = transportStateColor(pipe.state)
                )
            }

            if (stats != null) {
                Spacer(Modifier.height(16.dp))
                ProgressSection(
                    label = "Efficiency",
                    fraction = stats.efficiency,
                    valueText = formatPercent(stats.efficiency),
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))
                ProgressSection(
                    label = "Share",
                    fraction = stats.share,
                    valueText = formatPercent(stats.share),
                    color = MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.height(18.dp))
            } else {
                Spacer(Modifier.height(16.dp))
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)
            )
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                TransportMetric(
                    label = "Ping",
                    value = if (pipe.rttMs > 0L) "${pipe.rttMs} ms" else "\u2014",
                    modifier = Modifier.weight(1f)
                )
                TransportMetric(
                    label = "Download",
                    value = "\u2193 ${formatRate(pipe.rxBps)}",
                    modifier = Modifier.weight(1f)
                )
                TransportMetric(
                    label = "Upload",
                    value = "\u2191 ${formatRate(pipe.txBps)}",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                TransportMetric(
                    label = "Received",
                    value = formatBytes(pipe.rxBytes.toDouble()),
                    modifier = Modifier.weight(1f)
                )
                TransportMetric(
                    label = "Sent",
                    value = formatBytes(pipe.txBytes.toDouble()),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

