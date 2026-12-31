package com.lyra.ai.ui.screens.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.ModelTraining
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.core.customproviders.model.StudioScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderStudioScreen(
    viewModel: StudioViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = remember(state.studioPrefs.useStudioDarkMidnightTheme) {
        StudioPaletteTokens.resolve(state.studioPrefs.useStudioDarkMidnightTheme)
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawerState.isOpen || state.rightInspectorOpenSheet || state.fullscreenPlayground || state.screenHistory.isNotEmpty()) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            state.rightInspectorOpenSheet -> viewModel.setRightInspectorSheet(false)
            !viewModel.navigateBackInternal() -> onBack()
        }
    }

    val hasVaultKey: (String) -> Boolean = remember(state.vaultVersion) {
        { id -> viewModel.repository.vault.hasSecret(id) }
    }
    val maskedVaultKey: (String) -> String? = remember(state.vaultVersion) {
        { id -> viewModel.repository.vault.getMaskedSecret(id) }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(palette.bgDeep, palette.surface.copy(alpha = 0.72f), palette.bgDeep)
                )
            )
    ) {
        val density = LocalDensity.current
        val isExpandedDesktop = maxWidth >= 840.dp && !state.fullscreenPlayground
        val isMediumTablet = maxWidth in 600.dp..839.dp && !state.fullscreenPlayground
        val isCompactPhone = maxWidth < 600.dp

        var leftWidthDp by remember { mutableFloatStateOf(216f) }
        var rightWidthDp by remember { mutableFloatStateOf(276f) }

        val workspaceBody: @Composable (Boolean) -> Unit = { showInspectorButton ->
            Column(modifier = Modifier.fillMaxSize()) {
                if (!state.fullscreenPlayground) {
                    StudioTopHeaderBar(
                        currentScreen = state.currentScreen,
                        palette = palette,
                        showDrawerButton = isCompactPhone,
                        showInspectorButton = showInspectorButton,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenInspector = { viewModel.setRightInspectorSheet(true) },
                        onNavigate = viewModel::navigateTo,
                        onBack = {
                            if (!viewModel.navigateBackInternal()) onBack()
                        }
                    )
                }

                if (state.statusBanner != null || state.errorBanner != null) {
                    StudioBannerStrip(
                        status = state.statusBanner,
                        error = state.errorBanner,
                        palette = palette,
                        onDismiss = viewModel::dismissBanners
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (isExpandedDesktop) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            StudioLeftNavPanel(
                                currentScreen = state.currentScreen,
                                providerCount = state.providers.size,
                                modelCount = state.models.size,
                                errorCount = state.consoleLogs.count { it.status == "ERROR" },
                                palette = palette,
                                onSelectScreen = viewModel::navigateTo,
                                modifier = Modifier
                                    .width(leftWidthDp.dp)
                                    .fillMaxHeight()
                            )

                            VerticalResizableDivider(
                                palette = palette,
                                onDeltaPx = { dx ->
                                    val deltaDp = with(density) { dx.toDp().value }
                                    leftWidthDp = (leftWidthDp + deltaDp).coerceIn(170f, 290f)
                                }
                            )

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                StudioScreenContentRouter(
                                    state = state,
                                    palette = palette,
                                    showInspectorButton = false,
                                    hasVaultKey = hasVaultKey,
                                    maskedVaultKey = maskedVaultKey,
                                    viewModel = viewModel
                                )
                            }

                            VerticalResizableDivider(
                                palette = palette,
                                onDeltaPx = { dx ->
                                    val deltaDp = with(density) { dx.toDp().value }
                                    rightWidthDp = (rightWidthDp - deltaDp).coerceIn(220f, 360f)
                                }
                            )

                            StudioRightInspectorPanel(
                                state = state,
                                palette = palette,
                                hasVaultKey = hasVaultKey,
                                onUpdateParams = viewModel::updatePlaygroundParams,
                                onEditProvider = viewModel::editProvider,
                                onToggleLyraRoute = viewModel::setLyraRouting,
                                onOpenConsole = { viewModel.navigateTo(StudioScreen.CONSOLE) },
                                modifier = Modifier
                                    .width(rightWidthDp.dp)
                                    .fillMaxHeight()
                            )
                        }
                    } else if (isMediumTablet) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            StudioLeftNavPanel(
                                currentScreen = state.currentScreen,
                                providerCount = state.providers.size,
                                modelCount = state.models.size,
                                errorCount = state.consoleLogs.count { it.status == "ERROR" },
                                palette = palette,
                                onSelectScreen = viewModel::navigateTo,
                                modifier = Modifier
                                    .width(204.dp)
                                    .fillMaxHeight()
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                StudioScreenContentRouter(
                                    state = state,
                                    palette = palette,
                                    showInspectorButton = true,
                                    hasVaultKey = hasVaultKey,
                                    maskedVaultKey = maskedVaultKey,
                                    viewModel = viewModel
                                )
                            }
                        }
                    } else {
                        StudioScreenContentRouter(
                            state = state,
                            palette = palette,
                            showInspectorButton = !state.fullscreenPlayground,
                            hasVaultKey = hasVaultKey,
                            maskedVaultKey = maskedVaultKey,
                            viewModel = viewModel
                        )
                    }
                }

                if (!state.fullscreenPlayground) {
                    StudioBottomExecutionBar(
                        state = state,
                        palette = palette,
                        onToggleExpand = viewModel::toggleBottomConsole,
                        onStopActiveRun = viewModel::stopPlaygroundRun,
                        onOpenFullConsole = {
                            viewModel.toggleBottomConsole()
                            viewModel.navigateTo(StudioScreen.CONSOLE)
                        }
                    )
                }
            }
        }

        if (isCompactPhone && !state.fullscreenPlayground) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = palette.surface) {
                        StudioLeftNavPanel(
                            currentScreen = state.currentScreen,
                            providerCount = state.providers.size,
                            modelCount = state.models.size,
                            errorCount = state.consoleLogs.count { it.status == "ERROR" },
                            palette = palette,
                            onSelectScreen = { sc ->
                                viewModel.navigateTo(sc)
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier
                                .width(272.dp)
                                .fillMaxHeight()
                        )
                    }
                }
            ) {
                workspaceBody(true)
            }
        } else {
            workspaceBody(!isExpandedDesktop)
        }
    }

    if (state.rightInspectorOpenSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setRightInspectorSheet(false) },
            sheetState = sheetState,
            containerColor = palette.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .navigationBarsPadding()
            ) {
                StudioRightInspectorPanel(
                    state = state,
                    palette = palette,
                    hasVaultKey = hasVaultKey,
                    onUpdateParams = viewModel::updatePlaygroundParams,
                    onEditProvider = {
                        viewModel.setRightInspectorSheet(false)
                        viewModel.editProvider(it)
                    },
                    onToggleLyraRoute = viewModel::setLyraRouting,
                    onOpenConsole = {
                        viewModel.setRightInspectorSheet(false)
                        viewModel.navigateTo(StudioScreen.CONSOLE)
                    }
                )
            }
        }
    }

    val trustTarget = state.pendingTrustProvider
    if (trustTarget != null) {
        EndpointTrustConfirmationDialog(
            provider = trustTarget,
            actionLabel = state.trustActionLabel,
            palette = palette,
            onConfirm = viewModel::confirmPendingEndpointTrust,
            onDismiss = viewModel::dismissTrustDialog
        )
    }
}

@Composable
private fun StudioTopHeaderBar(
    currentScreen: StudioScreen,
    palette: StudioPalette,
    showDrawerButton: Boolean,
    showInspectorButton: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenInspector: () -> Unit,
    onNavigate: (StudioScreen) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface.copy(alpha = 0.94f))
            .border(0.8.dp, palette.border.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("studio_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                }
                if (showDrawerButton) {
                    IconButton(onClick = onOpenDrawer, modifier = Modifier.testTag("studio_drawer_button")) {
                        Icon(Icons.Outlined.Menu, contentDescription = "Open Studio menu", tint = palette.iceBlue)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentScreen.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "LYRA Custom AI Studio",
                        fontSize = 10.5.sp,
                        color = palette.violet,
                        maxLines = 1
                    )
                }
            }
            if (showInspectorButton) {
                IconButton(onClick = onOpenInspector, modifier = Modifier.testTag("studio_inspector_sheet_btn")) {
                    Icon(Icons.Outlined.Tune, contentDescription = "Open right inspector", tint = palette.iceBlue)
                }
            }
        }

        if (showDrawerButton) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioScreen.entries.forEach { screen ->
                    val selected = currentScreen == screen
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) palette.violet.copy(alpha = 0.25f) else palette.surfaceElevated
                            )
                            .border(
                                1.dp,
                                if (selected) palette.violet else palette.border.copy(alpha = 0.5f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onNavigate(screen) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = screen.shortLabel,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (selected) palette.iceBlue else palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioLeftNavPanel(
    currentScreen: StudioScreen,
    providerCount: Int,
    modelCount: Int,
    errorCount: Int,
    palette: StudioPalette,
    onSelectScreen: (StudioScreen) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(palette.surface.copy(alpha = 0.96f))
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "PROVIDER STUDIO",
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = palette.iceBlue,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
        StudioScreen.entries.forEach { screen ->
            val selected = currentScreen == screen
            val badge = when (screen) {
                StudioScreen.PROVIDERS -> if (providerCount > 0) "$providerCount" else null
                StudioScreen.MODELS -> if (modelCount > 0) "$modelCount" else null
                StudioScreen.CONSOLE -> if (errorCount > 0) "$errorCount!" else null
                else -> null
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (selected) Brush.horizontalGradient(listOf(palette.violet.copy(alpha = 0.28f), palette.iceBlue.copy(alpha = 0.14f)))
                        else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .border(
                        1.dp,
                        if (selected) palette.violet.copy(alpha = 0.65f) else Color.Transparent,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectScreen(screen) }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("studio_nav_${screen.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = iconForStudioScreen(screen),
                        contentDescription = screen.label,
                        tint = if (selected) palette.iceBlue else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = screen.label,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) palette.textPrimary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (badge != null) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (screen == StudioScreen.CONSOLE) palette.coralRed else palette.iceBlue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.bgDeep)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalResizableDivider(
    palette: StudioPalette,
    onDeltaPx: (Float) -> Unit
) {
    Box(
        modifier = Modifier
            .width(8.dp)
            .fillMaxHeight()
            .background(palette.bgDeep)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    onDeltaPx(dragAmount)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(50))
                .background(palette.border)
        )
    }
}

@Composable
private fun StudioBannerStrip(
    status: String?,
    error: String?,
    palette: StudioPalette,
    onDismiss: () -> Unit
) {
    val isErr = !error.isNullOrBlank()
    val color = if (isErr) palette.coralRed else palette.mint
    Surface(
        color = color.copy(alpha = 0.14f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onDismiss)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = error ?: status.orEmpty(),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun StudioScreenContentRouter(
    state: StudioUiState,
    palette: StudioPalette,
    showInspectorButton: Boolean,
    hasVaultKey: (String) -> Boolean,
    maskedVaultKey: (String) -> String?,
    viewModel: StudioViewModel
) {
    when (state.currentScreen) {
        StudioScreen.DASHBOARD -> StudioDashboardPanel(
            state = state,
            palette = palette,
            onNavigate = viewModel::navigateTo,
            onNewProvider = { viewModel.startNewProvider() },
            onOpenInPlayground = { pid -> viewModel.openInPlayground(pid) },
            onDiscoverModels = viewModel::discoverModels
        )
        StudioScreen.PROVIDERS -> StudioProviderExplorerPanel(
            state = state,
            palette = palette,
            hasVaultKey = hasVaultKey,
            onSearchChange = viewModel::setProviderSearch,
            onFilterChange = viewModel::setProviderFilter,
            onNewProvider = { viewModel.startNewProvider() },
            onEditProvider = viewModel::editProvider,
            onDuplicateProvider = viewModel::duplicateProvider,
            onToggleEnabled = viewModel::toggleProviderEnabled,
            onDeleteProvider = viewModel::deleteProvider,
            onSyncModels = viewModel::discoverModels,
            onOpenPlayground = { pid -> viewModel.openInPlayground(pid) }
        )
        StudioScreen.BUILDER -> StudioProviderBuilderPanel(
            draft = state.builderDraft,
            palette = palette,
            onUpdateDraft = viewModel::updateDraft,
            onApplyProtocolDefaults = viewModel::applyProtocolDefaultsToDraft,
            onSave = viewModel::saveDraftProvider
        )
        StudioScreen.ADAPTERS -> StudioProtocolAdaptersPanel(
            palette = palette,
            providers = state.providers,
            onCreateFromProtocol = { proto -> viewModel.startNewProvider(proto) }
        )
        StudioScreen.MODELS -> StudioModelExplorerPanel(
            state = state,
            palette = palette,
            onProviderFilterChange = viewModel::setModelProviderFilter,
            onSearchChange = viewModel::setModelSearch,
            onCapabilityFilterChange = viewModel::setModelCapabilityFilter,
            onSyncModels = viewModel::discoverModels,
            onOpenManualDialog = viewModel::setManualModelDialog,
            onSaveManualModel = viewModel::saveManualModel,
            onTestAvailability = viewModel::testModelAvailability,
            onDeleteModel = viewModel::deleteModel,
            onOpenInPlayground = viewModel::openInPlayground
        )
        StudioScreen.PLAYGROUND -> StudioApiPlaygroundPanel(
            state = state,
            palette = palette,
            showInspectorButton = showInspectorButton,
            onOpenInspector = { viewModel.setRightInspectorSheet(true) },
            onSelectProvider = viewModel::setPlaygroundProvider,
            onSelectModel = viewModel::setPlaygroundModel,
            onSystemPromptChange = viewModel::setPlaygroundSystemPrompt,
            onPromptChange = viewModel::setPlaygroundPrompt,
            onStopSequencesChange = viewModel::setPlaygroundStopInput,
            onUpdateParams = viewModel::updatePlaygroundParams,
            onSelectInspectorTab = viewModel::setPlaygroundInspectorTab,
            onToggleFullscreen = viewModel::toggleFullscreenPlayground,
            onRun = viewModel::runPlayground,
            onStop = viewModel::stopPlaygroundRun,
            onClearReset = viewModel::clearPlayground,
            onLoadHistoryItem = viewModel::loadPlaygroundHistoryItem
        )
        StudioScreen.CONSOLE -> StudioLiveConsolePanel(
            state = state,
            palette = palette,
            onFilterChange = viewModel::setConsoleFilter,
            onSelectLog = viewModel::selectConsoleLog,
            onRetryLog = viewModel::retryFromConsoleLog,
            onClearLogs = viewModel::clearConsoleLogs,
            onBuildExportDiagnostics = viewModel::buildRedactedDiagnosticsJson
        )
        StudioScreen.ANALYTICS -> StudioUsageAnalyticsPanel(
            state = state,
            palette = palette,
            onClearUsage = viewModel::clearUsageRecords
        )
        StudioScreen.SETTINGS -> StudioSettingsPanel(
            state = state,
            palette = palette,
            hasVaultKey = hasVaultKey,
            maskedVaultKey = maskedVaultKey,
            onSetDefaultProviderModel = viewModel::setDefaultProviderAndModel,
            onSetLyraRouting = viewModel::setLyraRouting,
            onSetFallbackToGemini = viewModel::setFallbackToGemini,
            onSetSecurityPolicies = viewModel::setSecurityPolicies,
            onSetUsageLimits = viewModel::setUsageLimits,
            onSetReducedMotion = viewModel::setReducedMotion,
            onSetMidnightTheme = viewModel::setMidnightTheme,
            onDeleteVaultSecret = viewModel::deleteVaultSecret,
            onBuildSafeExport = viewModel::buildSafeExportJson,
            onImportSafeJson = viewModel::importSafeBundleJson
        )
    }
}

private fun iconForStudioScreen(screen: StudioScreen): ImageVector = when (screen) {
    StudioScreen.DASHBOARD -> Icons.Outlined.Dashboard
    StudioScreen.PROVIDERS -> Icons.Outlined.CloudQueue
    StudioScreen.BUILDER -> Icons.Outlined.Build
    StudioScreen.ADAPTERS -> Icons.Outlined.Hub
    StudioScreen.MODELS -> Icons.Outlined.ModelTraining
    StudioScreen.PLAYGROUND -> Icons.Outlined.PlayArrow
    StudioScreen.CONSOLE -> Icons.Outlined.Terminal
    StudioScreen.ANALYTICS -> Icons.Outlined.Analytics
    StudioScreen.SETTINGS -> Icons.Outlined.Settings
}
