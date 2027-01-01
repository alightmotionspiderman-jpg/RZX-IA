package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.configureAppCheck
import com.example.ui.AppTab
import com.example.ui.RzxViewModel
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.McpScreen
import com.example.ui.screens.TelemetryScreen
import com.example.ui.theme.RzxIaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // CRITICAL: Initialize Firebase App Check with launch intent BEFORE setContent or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val viewModel: RzxViewModel = viewModel()
            val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()

            RzxIaTheme(darkTheme = settings.darkTheme) {
                RzxAppShell(viewModel = viewModel)
            }
        }
    }
}

private data class NavTabItem(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val NAV_ITEMS = listOf(
    NavTabItem(
        tab = AppTab.CHAT,
        labelRes = R.string.tab_chat,
        selectedIcon = Icons.Filled.Bolt,
        unselectedIcon = Icons.Outlined.Bolt,
        testTag = "nav_tab_chat",
    ),
    NavTabItem(
        tab = AppTab.MCP,
        labelRes = R.string.tab_mcp,
        selectedIcon = Icons.Filled.Hub,
        unselectedIcon = Icons.Outlined.Hub,
        testTag = "nav_tab_mcp",
    ),
    NavTabItem(
        tab = AppTab.TELEMETRY,
        labelRes = R.string.tab_telemetry,
        selectedIcon = Icons.Filled.Speed,
        unselectedIcon = Icons.Outlined.Speed,
        testTag = "nav_tab_telemetry",
    ),
)

@Composable
private fun RzxAppShell(viewModel: RzxViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    if (uiState.currentTab != AppTab.CHAT) {
        BackHandler { viewModel.selectTab(AppTab.CHAT) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = uiState.currentTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag(item.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = uiState.currentTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes),
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag(item.testTag),
                            )
                        }
                    }
                }

                when (uiState.currentTab) {
                    AppTab.CHAT -> ChatScreen(
                        uiState = uiState,
                        onSendMessage = viewModel::sendMessage,
                        onStopGeneration = viewModel::stopGeneration,
                        onSelectSpeedProfile = viewModel::setSpeedProfile,
                        onToggleMcpInChat = viewModel::setMcpEnabledInChat,
                        onNewSession = viewModel::createNewSession,
                        onSelectSession = viewModel::selectSession,
                        onDeleteSession = viewModel::deleteSession,
                        onClearChat = viewModel::clearCurrentChat,
                        onOpenMcpTab = { viewModel.selectTab(AppTab.MCP) },
                        onCopiedMessage = viewModel::showSnackbar,
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.MCP -> McpScreen(
                        uiState = uiState,
                        onSyncAll = viewModel::syncAllServers,
                        onSyncServer = { viewModel.syncSingleServer(it, forceRefresh = true) },
                        onSaveServer = viewModel::saveMcpServer,
                        onToggleServer = viewModel::toggleMcpServer,
                        onDeleteServer = viewModel::deleteMcpServer,
                        onClearCache = viewModel::clearMcpCache,
                        onOpenToolRunner = viewModel::openToolRunner,
                        onUpdateRunnerArgs = viewModel::updateToolRunnerArgs,
                        onExecuteRunner = viewModel::executeRunnerTool,
                        onSendToolResultToChat = viewModel::sendToolResultToChat,
                        onCloseToolRunner = viewModel::closeToolRunner,
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.TELEMETRY -> TelemetryScreen(
                        uiState = uiState,
                        onSelectSpeedProfile = viewModel::setSpeedProfile,
                        onChangeContextWindow = viewModel::setMaxContextMessages,
                        onChangeCacheTtl = viewModel::setMcpCacheTtlMinutes,
                        onChangeMcpTimeout = viewModel::setDefaultMcpTimeoutMs,
                        onToggleParallelMcp = viewModel::setParallelMcpSync,
                        onToggleCompactPrompt = viewModel::setCompactSystemPrompt,
                        onToggleDarkTheme = viewModel::setDarkTheme,
                        onClearTelemetry = viewModel::clearTelemetry,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
