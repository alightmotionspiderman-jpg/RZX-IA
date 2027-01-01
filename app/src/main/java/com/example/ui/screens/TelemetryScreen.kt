package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.LatencyMetricEntity
import com.example.data.preferences.SpeedProfile
import com.example.ui.RzxUiState
import com.example.ui.components.StatusDot
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRzxColors
import kotlin.math.max

@Composable
fun TelemetryScreen(
    uiState: RzxUiState,
    onSelectSpeedProfile: (SpeedProfile) -> Unit,
    onChangeContextWindow: (Int) -> Unit,
    onChangeCacheTtl: (Int) -> Unit,
    onChangeMcpTimeout: (Long) -> Unit,
    onToggleParallelMcp: (Boolean) -> Unit,
    onToggleCompactPrompt: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onClearTelemetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rzxColors = LocalRzxColors.current
    val stats = uiState.telemetry
    val settings = uiState.settings

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.telemetry_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Métricas reais medidas neste dispositivo",
                    style = MaterialTheme.typography.labelSmall,
                    color = rzxColors.textMuted,
                )
            }
            if (stats.aiCount > 0 || stats.mcpSyncCount > 0) {
                IconButton(
                    onClick = onClearTelemetry,
                    modifier = Modifier.testTag("clear_telemetry_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "Limpar histórico de latência",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = rzxColors.subtleBorder)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // KPI Grid (2x2)
            item(key = "kpis") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KpiCard(
                            label = "TTFT Médio",
                            value = if (stats.aiCount > 0) formatDurationMs(stats.avgTtftMs) else "—",
                            caption = "${stats.aiCount} respostas IA",
                            accent = rzxColors.fast,
                            modifier = Modifier.weight(1f),
                        )
                        KpiCard(
                            label = "Tempo Total",
                            value = if (stats.aiCount > 0) formatDurationMs(stats.avgTotalMs) else "—",
                            caption = "${stats.fallbackCount} failovers",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KpiCard(
                            label = "MCP RTT Médio",
                            value = if (stats.mcpSyncCount > 0) formatDurationMs(stats.avgMcpRttMs) else "—",
                            caption = "${stats.mcpSyncCount} chamadas MCP",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        KpiCard(
                            label = "Cache Hit MCP",
                            value = if (stats.mcpSyncCount > 0) "${stats.mcpCacheHitRate}%" else "—",
                            caption = "TTL ${settings.mcpCacheTtlMinutes}m",
                            accent = rzxColors.warn,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Real Latency Trend Chart
            item(key = "chart") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, rzxColors.subtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Curva de Latência IA",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LegendItem(color = rzxColors.fast, label = "TTFT")
                                LegendItem(color = MaterialTheme.colorScheme.primary, label = "Total")
                            }
                        }

                        if (stats.recentAiMetrics.size < 2) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Speed,
                                        contentDescription = null,
                                        tint = rzxColors.textMuted,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Text(
                                        text = "Envie 2+ mensagens no Chat para ver o gráfico real.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = rzxColors.textMuted,
                                    )
                                }
                            }
                        } else {
                            LatencyLineChart(
                                metrics = stats.recentAiMetrics,
                                ttftColor = rzxColors.fast,
                                totalColor = MaterialTheme.colorScheme.primary,
                                gridColor = rzxColors.subtleBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                            )
                        }
                    }
                }
            }

            // Speed Profile Selector
            item(key = "speed_profiles") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, rzxColors.subtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text("Perfil de Velocidade IA", style = MaterialTheme.typography.titleMedium)
                        }

                        SpeedProfile.entries.forEach { profile ->
                            val selected = settings.speedProfile == profile
                            Surface(
                                onClick = { onSelectSpeedProfile(profile) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else rzxColors.subtleBorder,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = profile.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = rzxColors.textMuted,
                                        )
                                    }
                                    if (selected) {
                                        StatusDot(color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // MCP & Context Optimization Tuning
            item(key = "tuning") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, rzxColors.subtleBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Hub,
                                contentDescription = null,
                                tint = rzxColors.fast,
                                modifier = Modifier.size(20.dp),
                            )
                            Text("Otimização de Contexto & MCP", style = MaterialTheme.typography.titleMedium)
                        }

                        // Context Window Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Janela de contexto", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${settings.maxContextMessages} msgs",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = settings.maxContextMessages.toFloat(),
                                onValueChange = { onChangeContextWindow(it.toInt().coerceIn(4, 24)) },
                                valueRange = 4f..24f,
                                steps = 9,
                            )
                            Text(
                                text = "Menos mensagens = prefill mais rápido e menor uso de tokens.",
                                style = MaterialTheme.typography.bodySmall,
                                color = rzxColors.textMuted,
                            )
                        }

                        HorizontalDivider(color = rzxColors.subtleBorder)

                        // Cache TTL chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Cache TTL de ferramentas MCP", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5, 15, 60).forEach { minutes ->
                                    FilterChip(
                                        selected = settings.mcpCacheTtlMinutes == minutes,
                                        onClick = { onChangeCacheTtl(minutes) },
                                        label = { Text("${minutes}m") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    )
                                }
                            }
                        }

                        // Default Timeout chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Timeout padrão MCP", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(5_000L, 8_000L, 15_000L).forEach { timeout ->
                                    FilterChip(
                                        selected = settings.defaultMcpTimeoutMs == timeout,
                                        onClick = { onChangeMcpTimeout(timeout) },
                                        label = { Text("${timeout / 1000}s") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = rzxColors.subtleBorder)

                        SettingSwitchRow(
                            title = "Sincronização MCP paralela",
                            subtitle = "Executa múltiplos servidores simultaneamente (async/awaitAll).",
                            checked = settings.parallelMcpSync,
                            onCheckedChange = onToggleParallelMcp,
                        )
                        SettingSwitchRow(
                            title = "Prompt de sistema compacto",
                            subtitle = "Reduz overhead inicial para respostas mais rápidas.",
                            checked = settings.compactSystemPrompt,
                            onCheckedChange = onToggleCompactPrompt,
                        )
                        SettingSwitchRow(
                            title = "Tema escuro Obsidian",
                            subtitle = "Alto contraste para leitura de métricas e payloads JSON.",
                            checked = settings.darkTheme,
                            onCheckedChange = onToggleDarkTheme,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    label: String,
    value: String,
    caption: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val rzxColors = LocalRzxColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, rzxColors.subtleBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = rzxColors.textMuted,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
                maxLines = 1,
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = rzxColors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        StatusDot(color = color)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LatencyLineChart(
    metrics: List<LatencyMetricEntity>,
    ttftColor: Color,
    totalColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val padH = 8.dp.toPx()
        val padV = 12.dp.toPx()
        val plotW = w - padH * 2
        val plotH = h - padV * 2

        val maxMs = max(
            1_000L,
            metrics.maxOf { max(it.totalMs, it.ttftMs) }
        ).toFloat()

        // Horizontal subtle grid lines
        for (step in 0..3) {
            val y = padV + (plotH * step / 3f)
            drawLine(
                color = gridColor,
                start = Offset(padH, y),
                end = Offset(w - padH, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val count = metrics.size
        fun xAt(index: Int): Float = if (count <= 1) w / 2f else padH + (plotW * index / (count - 1))
        fun yAt(ms: Long): Float = padV + plotH * (1f - (ms.toFloat() / maxMs).coerceIn(0f, 1f))

        val totalPath = Path()
        val ttftPath = Path()
        metrics.forEachIndexed { index, m ->
            val x = xAt(index)
            val yTot = yAt(m.totalMs)
            val yTtft = yAt(m.ttftMs)
            if (index == 0) {
                totalPath.moveTo(x, yTot)
                ttftPath.moveTo(x, yTtft)
            } else {
                totalPath.lineTo(x, yTot)
                ttftPath.lineTo(x, yTtft)
            }
        }

        drawPath(
            path = totalPath,
            color = totalColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )
        drawPath(
            path = ttftPath,
            color = ttftColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )

        metrics.forEachIndexed { index, m ->
            val x = xAt(index)
            drawCircle(color = totalColor, radius = 3.5.dp.toPx(), center = Offset(x, yAt(m.totalMs)))
            drawCircle(color = ttftColor, radius = 3.5.dp.toPx(), center = Offset(x, yAt(m.ttftMs)))
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val rzxColors = LocalRzxColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = rzxColors.textMuted)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
