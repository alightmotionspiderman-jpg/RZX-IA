package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRzxColors

fun formatDurationMs(ms: Long): String = when {
    ms < 1L -> "<1ms"
    ms < 1_000L -> "${ms}ms"
    else -> "%.2fs".format(ms / 1000.0)
}

@Composable
fun StatusDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun MetricPill(
    label: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    leadingIcon: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            leadingIcon?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Medium,
                ),
                color = accentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun MessageTelemetryRow(
    ttftMs: Long?,
    totalMs: Long?,
    modelUsed: String?,
    usedFallback: Boolean,
    mcpLatencyMs: Long?,
    mcpToolUsed: String?,
    modifier: Modifier = Modifier,
) {
    val rzxColors = LocalRzxColors.current
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ttftMs != null) {
            val ttftColor = when {
                ttftMs < 1_000L -> rzxColors.fast
                ttftMs < 2_800L -> rzxColors.warn
                else -> MaterialTheme.colorScheme.error
            }
            MetricPill(
                label = "TTFT ${formatDurationMs(ttftMs)}",
                accentColor = ttftColor,
                containerColor = ttftColor.copy(alpha = 0.12f),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = ttftColor,
                        modifier = Modifier.size(11.dp),
                    )
                },
            )
        }
        if (totalMs != null) {
            MetricPill(
                label = formatDurationMs(totalMs),
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
        if (mcpToolUsed != null && mcpLatencyMs != null) {
            MetricPill(
                label = "MCP ${formatDurationMs(mcpLatencyMs)}",
                accentColor = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(11.dp),
                    )
                },
            )
        }
        if (usedFallback) {
            MetricPill(
                label = "failover",
                accentColor = rzxColors.warn,
                containerColor = rzxColors.warnContainer.copy(alpha = 0.7f),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = null,
                        tint = rzxColors.warn,
                        modifier = Modifier.size(11.dp),
                    )
                },
            )
        } else if (!modelUsed.isNullOrBlank()) {
            val shortName = modelUsed
                .removePrefix("gemini-")
                .replace("-flash-lite", " lite")
                .replace("-hydrogen", " H2")
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = shortName,
                style = MaterialTheme.typography.labelSmall,
                color = rzxColors.textMuted,
                maxLines = 1,
            )
        }
    }
}
