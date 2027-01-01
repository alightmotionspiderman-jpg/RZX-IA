package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.McpServerEntity
import com.example.data.mcp.LocalMcpTools
import com.example.data.mcp.McpBatchSyncSummary
import com.example.data.mcp.McpToolCallResult
import com.example.data.mcp.McpToolInfo
import com.example.ui.RzxUiState
import com.example.ui.ToolRunnerState
import com.example.ui.components.MetricPill
import com.example.ui.components.StatusDot
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRzxColors

@Composable
fun McpScreen(
    uiState: RzxUiState,
    onSyncAll: (Boolean) -> Unit,
    onSyncServer: (McpServerEntity) -> Unit,
    onSaveServer: (Long?, String, String, String, Long) -> Unit,
    onToggleServer: (McpServerEntity, Boolean) -> Unit,
    onDeleteServer: (McpServerEntity) -> Unit,
    onClearCache: () -> Unit,
    onOpenToolRunner: (McpToolInfo) -> Unit,
    onUpdateRunnerArgs: (String) -> Unit,
    onExecuteRunner: () -> Unit,
    onSendToolResultToChat: (McpToolInfo, McpToolCallResult) -> Unit,
    onCloseToolRunner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rzxColors = LocalRzxColors.current
    var showServerDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<McpServerEntity?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.mcp_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "HTTP/2 Pool • Cache TTL ${uiState.settings.mcpCacheTtlMinutes}m • " +
                            if (uiState.settings.parallelMcpSync) "Paralelo" else "Sequencial",
                        style = MaterialTheme.typography.labelSmall,
                        color = rzxColors.textMuted,
                    )
                }

                IconButton(
                    onClick = onClearCache,
                    modifier = Modifier.testTag("clear_mcp_cache_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cached,
                        contentDescription = "Limpar cache MCP",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Button(
                    onClick = { onSyncAll(false) },
                    enabled = !uiState.isSyncingMcp,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("mcp_sync_all_button"),
                ) {
                    if (uiState.isSyncingMcp) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Sync")
                }
            }
            HorizontalDivider(color = rzxColors.subtleBorder)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                uiState.lastSyncSummary?.let { summary ->
                    item(key = "sync_summary") {
                        SyncSummaryBanner(summary = summary, onForceRefresh = { onSyncAll(true) })
                    }
                }

                // Built-in Zero-Latency Local MCP Tools
                item(key = "local_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = rzxColors.fast,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Motor Local RZX (<1ms)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                items(LocalMcpTools.tools, key = { "local_${it.name}" }) { tool ->
                    ToolCard(tool = tool, onRun = { onOpenToolRunner(tool) })
                }

                // External Remote MCP Servers Section
                item(key = "remote_header") {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Hub,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Servidores MCP Externos (${uiState.mcpServers.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }

                if (uiState.mcpServers.isEmpty()) {
                    item(key = "empty_servers") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, rzxColors.subtleBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Hub,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "Conecte seus servidores MCP",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Adicione endpoints Streamable HTTP / SSE com reutilização de sessão, cache TTL e sincronização paralela.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                OutlinedButton(
                                    onClick = {
                                        editingServer = null
                                        showServerDialog = true
                                    },
                                    modifier = Modifier.testTag("add_first_server_button"),
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.mcp_add_server))
                                }
                            }
                        }
                    }
                } else {
                    items(uiState.mcpServers, key = { "srv_${it.id}" }) { server ->
                        McpServerCard(
                            server = server,
                            onToggle = { onToggleServer(server, it) },
                            onSync = { onSyncServer(server) },
                            onEdit = {
                                editingServer = server
                                showServerDialog = true
                            },
                            onDelete = { onDeleteServer(server) },
                        )
                    }
                }

                if (uiState.cachedRemoteTools.isNotEmpty()) {
                    item(key = "remote_tools_header") {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Ferramentas Remotas em Cache (${uiState.cachedRemoteTools.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(uiState.cachedRemoteTools, key = { "rt_${it.serverId}_${it.name}" }) { tool ->
                        ToolCard(tool = tool, onRun = { onOpenToolRunner(tool) })
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingServer = null
                showServerDialog = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_mcp_server_fab"),
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.mcp_add_server),
            )
        }
    }

    if (showServerDialog) {
        McpServerDialog(
            initial = editingServer,
            defaultTimeoutMs = uiState.settings.defaultMcpTimeoutMs,
            onDismiss = { showServerDialog = false },
            onSave = { name, url, token, timeout ->
                onSaveServer(editingServer?.id, name, url, token, timeout)
                showServerDialog = false
            },
        )
    }

    if (uiState.toolRunner.tool != null) {
        ToolRunnerBottomSheet(
            state = uiState.toolRunner,
            onArgsChange = onUpdateRunnerArgs,
            onRun = onExecuteRunner,
            onSendToChat = onSendToolResultToChat,
            onDismiss = onCloseToolRunner,
        )
    }
}

@Composable
private fun SyncSummaryBanner(
    summary: McpBatchSyncSummary,
    onForceRefresh: () -> Unit,
) {
    val rzxColors = LocalRzxColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = rzxColors.fastContainer.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, rzxColors.fast.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${summary.onlineCount}/${summary.serverCount} servidores em ${formatDurationMs(summary.totalWallMs)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = rzxColors.fast,
                )
                val savedText = if (summary.savedMs > 0) {
                    " • -${formatDurationMs(summary.savedMs)} vs sequencial"
                } else {
                    ""
                }
                Text(
                    text = "${summary.totalTools} ferramentas • ${summary.cacheHits} cache hit(s)$savedText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onForceRefresh) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Forçar atualização ignorando cache",
                    tint = rzxColors.fast,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun McpServerCard(
    server: McpServerEntity,
    onToggle: (Boolean) -> Unit,
    onSync: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val rzxColors = LocalRzxColors.current
    val statusColor = when (server.lastStatus) {
        "ONLINE" -> rzxColors.fast
        "SLOW" -> rzxColors.warn
        "ERROR" -> MaterialTheme.colorScheme.error
        else -> rzxColors.textMuted
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, rzxColors.subtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusDot(color = statusColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = server.url,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = rzxColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = server.enabled,
                    onCheckedChange = onToggle,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetricPill(
                    label = server.lastPingMs?.let { formatDurationMs(it) } ?: "—",
                    accentColor = statusColor,
                    containerColor = statusColor.copy(alpha = 0.12f),
                )
                MetricPill(
                    label = "${server.cachedToolCount} tools",
                    accentColor = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                )
                MetricPill(
                    label = "timeout ${server.timeoutMs / 1000}s",
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                )
            }

            if (!server.lastError.isNullOrBlank() && server.lastStatus == "ERROR") {
                Text(
                    text = server.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSync) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Testar e sincronizar servidor",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Editar servidor",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Remover servidor",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolCard(
    tool: McpToolInfo,
    onRun: () -> Unit,
) {
    val rzxColors = LocalRzxColors.current
    Surface(
        onClick = onRun,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, rzxColors.subtleBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (tool.isLocal) rzxColors.fastContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (tool.isLocal) Icons.Filled.Bolt else Icons.Filled.Hub,
                    contentDescription = null,
                    tint = if (tool.isLocal) rzxColors.fast else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tool.description.ifBlank { tool.serverName },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = "Executar ferramenta",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun McpServerDialog(
    initial: McpServerEntity?,
    defaultTimeoutMs: Long,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Long) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url.orEmpty()) }
    var token by remember { mutableStateOf(initial?.authToken.orEmpty()) }
    var timeoutMs by remember { mutableLongStateOf(initial?.timeoutMs ?: defaultTimeoutMs) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "Novo Servidor MCP" else "Editar Servidor MCP",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome") },
                    placeholder = { Text("Ex: API Produção") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL HTTP/SSE") },
                    placeholder = { Text("https://seu-servidor/mcp") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Bearer Token (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column {
                    Text(
                        text = "Timeout rápido: ${timeoutMs / 1000}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = (timeoutMs / 1000f),
                        onValueChange = { timeoutMs = (it.toInt().coerceIn(3, 25)) * 1000L },
                        valueRange = 3f..25f,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, url, token, timeoutMs) },
                enabled = name.isNotBlank() && url.isNotBlank(),
            ) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolRunnerBottomSheet(
    state: ToolRunnerState,
    onArgsChange: (String) -> Unit,
    onRun: () -> Unit,
    onSendToChat: (McpToolInfo, McpToolCallResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val tool = state.tool ?: return
    val rzxColors = LocalRzxColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MetricPill(
                    label = if (tool.isLocal) "LOCAL" else "REMOTO",
                    accentColor = if (tool.isLocal) rzxColors.fast else MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = tool.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = state.argsJson,
                onValueChange = onArgsChange,
                label = { Text("Argumentos JSON") },
                textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = onRun,
                enabled = !state.isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("run_mcp_tool_button"),
            ) {
                if (state.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Executando...")
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Executar e Medir Latência")
                }
            }

            state.result?.let { res ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (res.success) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (res.success) rzxColors.fast.copy(alpha = 0.4f) else MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (res.success) "Resposta" else "Erro",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (res.success) rzxColors.fast else MaterialTheme.colorScheme.error,
                            )
                            MetricPill(
                                label = formatDurationMs(res.latencyMs),
                                accentColor = if (res.success) rzxColors.fast else MaterialTheme.colorScheme.error,
                            )
                        }
                        Text(
                            text = if (res.success) res.output else res.error.orEmpty(),
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (res.success) {
                            OutlinedButton(
                                onClick = { onSendToChat(tool, res) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Enviar resultado para o Chat IA")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
