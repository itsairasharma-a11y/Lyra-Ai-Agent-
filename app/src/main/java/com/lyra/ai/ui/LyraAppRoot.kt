package com.lyra.ai.ui

import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lyra.ai.AppContainer
import com.lyra.ai.core.browser.BrowserController
import com.lyra.ai.core.tools.impl.PlayMusicTool
import com.lyra.ai.core.voice.LiveVoiceState
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.core.config.FeatureFlags
import com.lyra.ai.core.update.UpdateConfig
import com.lyra.ai.core.update.UpdateUiState
import com.lyra.ai.ui.components.HomeUpdateBanner
import com.lyra.ai.ui.components.LyraBackground
import com.lyra.ai.ui.components.LyraBottomBar
import com.lyra.ai.ui.components.LyraDrawerContent
import com.lyra.ai.ui.components.LyraRoute
import com.lyra.ai.ui.components.RainbowGlowBorderOverlay
import com.lyra.ai.ui.components.SafetyApprovalBanner
import com.lyra.ai.ui.components.SettingsAppUpdatesSection
import com.lyra.ai.ui.components.ThemeCustomizationStudio
import com.lyra.ai.ui.components.UpdateBottomSheet
import com.lyra.ai.ui.components.UpdateSourceConfigDialog
import com.lyra.ai.ui.screens.SplashScreen
import com.lyra.ai.ui.screens.accessibility.AccessibilitySetupScreen
import com.lyra.ai.ui.screens.agentic.AgenticModeScreen
import com.lyra.ai.ui.screens.browser.BrowserScreen
import com.lyra.ai.ui.screens.calling.CallingScreen
import com.lyra.ai.ui.screens.chat.ChatScreen
import com.lyra.ai.ui.screens.chat.ChatViewModel
import com.lyra.ai.ui.screens.coding.CodingScreen
import com.lyra.ai.ui.screens.home.HomeScreen
import com.lyra.ai.ui.screens.home.HomeViewModel
import com.lyra.ai.ui.screens.journal.JournalScreen
import com.lyra.ai.ui.screens.notifications.NotificationsScreen
import com.lyra.ai.ui.screens.onboarding.OnboardingScreen
import com.lyra.ai.ui.screens.onboarding.OnboardingViewModel
import com.lyra.ai.ui.screens.scan.ScanScreen
import com.lyra.ai.ui.screens.settings.ActionLogScreen
import com.lyra.ai.ui.screens.settings.AdvancedSettingsScreen
import com.lyra.ai.ui.screens.settings.AppearanceSettingsScreen
import com.lyra.ai.ui.screens.settings.AssistantSettingsScreen
import com.lyra.ai.ui.screens.settings.DataBackupSettingsScreen
import com.lyra.ai.ui.screens.settings.ExternalAiSkillsScreen
import com.lyra.ai.ui.screens.settings.PersonalSettingsScreen
import com.lyra.ai.ui.screens.settings.SettingsScreen
import com.lyra.ai.ui.screens.settings.SettingsViewModel
import com.lyra.ai.ui.screens.settings.SkillsSettingsScreen
import com.lyra.ai.ui.screens.settings.TypingSettingsScreen
import com.lyra.ai.ui.screens.settings.UpdatesSettingsScreen
import com.lyra.ai.ui.screens.settings.VoiceEngineScreen
import com.lyra.ai.ui.screens.skills.SkillCenterScreen
import com.lyra.ai.ui.screens.skills.SkillCenterViewModel
import com.lyra.ai.ui.screens.studio.ProviderStudioScreen
import com.lyra.ai.ui.screens.studio.StudioViewModel
import com.lyra.ai.ui.screens.terminal.TerminalScreen
import com.lyra.ai.ui.screens.terminal.TerminalViewModel
import com.lyra.ai.ui.screens.touchguard.TouchGuardScreen
import com.lyra.ai.ui.screens.yaadein.YaadeinScreen
import com.lyra.ai.ui.screens.yaadein.YaadeinViewModel
import com.lyra.ai.ui.theme.LyraAccentTheme
import com.lyra.ai.ui.theme.LyraBackgroundStyle
import com.lyra.ai.ui.theme.LyraCornerStyle
import com.lyra.ai.ui.theme.LyraTheme
import com.lyra.ai.ui.theme.LyraThemeTokens
import com.lyra.ai.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyraAppRoot(
    container: AppContainer,
    openUpdateSheetTrigger: Int = 0
) {
    val prefs by container.prefsRepo.prefsFlow.collectAsStateWithLifecycle(initialValue = null)
    val safetyRequest by container.safetyGate.pendingRequest.collectAsStateWithLifecycle()
    val liveSnapshot by LyraLiveService.snapshot.collectAsStateWithLifecycle()
    val updateState by container.appUpdateManager.state.collectAsStateWithLifecycle()
    val updateConfig by container.prefsRepo.updateConfigFlow.collectAsStateWithLifecycle(initialValue = UpdateConfig())
    val codingState by container.codingAssistant.state.collectAsStateWithLifecycle()
    val keyVersion by container.apiKeyStore.keyVersion.collectAsStateWithLifecycle()
    val themeMode = prefs?.themeMode ?: ThemeMode.DARK
    val accentTheme = prefs?.accentTheme ?: LyraAccentTheme.AURORA
    val backgroundStyle = prefs?.backgroundStyle ?: LyraBackgroundStyle.AURORA_GLOW
    val cardCornerStyle = prefs?.cardCornerStyle ?: LyraCornerStyle.ROUNDED
    val vividGlowEnabled = prefs?.vividGlowEnabled ?: true
    val isLiveActive = liveSnapshot.state in setOf(
        LiveVoiceState.CONNECTING,
        LiveVoiceState.LISTENING,
        LiveVoiceState.THINKING,
        LiveVoiceState.SPEAKING
    )
    val isBusyLiveOrBuild = isLiveActive || codingState.running
    var showUpdateSheet by remember { mutableStateOf(false) }
    var showUpdateSourceDialog by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var openSheetAfterManualCheck by remember { mutableStateOf(false) }
    val maskedUpdateToken = remember(keyVersion) {
        container.apiKeyStore.getMaskedGithubUpdateToken()
    }
    LaunchedEffect(openUpdateSheetTrigger) {
        if (openUpdateSheetTrigger > 0 && FeatureFlags.ENABLE_IN_APP_UPDATES) {
            showUpdateSheet = true
        }
    }

    val factory = remember(container) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return when {
                    modelClass.isAssignableFrom(OnboardingViewModel::class.java) ->
                        OnboardingViewModel(
                            container.prefsRepo,
                            container.apiKeyStore,
                            container.llmProvider,
                            container.shizukuBridge,
                            container.termuxBridge
                        ) as T
                    modelClass.isAssignableFrom(HomeViewModel::class.java) ->
                        HomeViewModel(
                            container.prefsRepo,
                            container.memoryStore,
                            container.apiKeyStore,
                            container.taskDispatcher
                        ) as T
                    modelClass.isAssignableFrom(ChatViewModel::class.java) ->
                        ChatViewModel(
                            container.chatRepo,
                            container.memoryStore,
                            container.prefsRepo,
                            container.apiKeyStore,
                            container.llmRouter,
                            container.taskDispatcher,
                            container.codingAssistant,
                            container.devJobManager,
                            container.termuxBridge,
                            container.shizukuBridge,
                            container.unifiedMemory,
                            container.unifiedBrain,
                            container.appUpdateManager
                        ) as T
                    modelClass.isAssignableFrom(YaadeinViewModel::class.java) ->
                        YaadeinViewModel(
                            container.memoryStore,
                            container.routineStore,
                            container.prefsRepo,
                            container.taskDispatcher,
                            container.unifiedMemory,
                            container.chatRepo
                        ) as T
                    modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                        SettingsViewModel(
                            container.prefsRepo,
                            container.apiKeyStore,
                            container.chatRepo,
                            container.llmRouter,
                            container.unifiedBrain,
                            onLiveConfigChanged = { resetSession ->
                                LyraLiveService.notifyConfigChanged(container.appContext, resetSession)
                            },
                            onLanguageChanged = { instruction ->
                                LyraLiveService.sendLanguageUpdate(container.appContext, instruction)
                            }
                        ) as T
                    modelClass.isAssignableFrom(TerminalViewModel::class.java) ->
                        TerminalViewModel(container.termuxBridge, container.database.lyraDao(), container.safetyGate) as T
                    modelClass.isAssignableFrom(SkillCenterViewModel::class.java) ->
                        SkillCenterViewModel(container.skillEngineCoordinator) as T
                    modelClass.isAssignableFrom(StudioViewModel::class.java) ->
                        StudioViewModel(container.customProviderRepository, container.universalCustomApiEngine) as T
                    else -> error("Unknown ViewModel class: ${modelClass.name}")
                }
            }
        }
    }

    val onboardingVm: OnboardingViewModel = viewModel(factory = factory)
    val homeVm: HomeViewModel = viewModel(factory = factory)
    val chatVm: ChatViewModel = viewModel(factory = factory)
    val yaadeinVm: YaadeinViewModel = viewModel(factory = factory)
    val settingsVm: SettingsViewModel = viewModel(factory = factory)
    val terminalVm: TerminalViewModel = viewModel(factory = factory)
    val skillCenterVm: SkillCenterViewModel = viewModel(factory = factory)
    val studioVm: StudioViewModel = viewModel(factory = factory)
    val chatUiState by chatVm.uiState.collectAsStateWithLifecycle()

    LyraTheme(
        themeMode = themeMode,
        accentTheme = accentTheme,
        backgroundStyle = backgroundStyle,
        cornerStyle = cardCornerStyle,
        vividGlowEnabled = vividGlowEnabled
    ) {
        val navController = rememberNavController()
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route

        LaunchedEffect(Unit) {
            container.prefsRepo.ensureNewSkillCategoriesSeeded()
            BrowserController.openBrowserEvents.collect {
                navController.navigate(LyraRoute.BROWSER.route) { launchSingleTop = true }
            }
        }

        LaunchedEffect(Unit) {
            if (FeatureFlags.ENABLE_IN_APP_UPDATES) {
                container.appUpdateManager.cleanupStaleCache()
                container.appUpdateManager.checkForUpdate(
                    manual = false,
                    isBusyLiveOrBuild = isBusyLiveOrBuild
                )
            }
        }

        LaunchedEffect(updateState) {
            when (updateState) {
                is UpdateUiState.ReadyToInstall,
                is UpdateUiState.NeedsInstallPermission -> {
                    openSheetAfterManualCheck = false
                    if (!isBusyLiveOrBuild) {
                        showUpdateSheet = true
                    }
                }
                is UpdateUiState.Available,
                is UpdateUiState.Error,
                is UpdateUiState.UpToDate -> {
                    if (openSheetAfterManualCheck) {
                        openSheetAfterManualCheck = false
                        showUpdateSheet = true
                    }
                }
                else -> Unit
            }
        }

        val showMainChrome = currentRoute in setOf(
            LyraRoute.HOME.route,
            LyraRoute.SCAN.route,
            LyraRoute.YAADEIN.route,
            LyraRoute.CHAT.route
        )

        val density = LocalDensity.current
        val isKeyboardOpen = WindowInsets.ime.getBottom(density) > 0

        BackHandler(enabled = drawerState.isOpen) {
            scope.launch { drawerState.close() }
        }

        val navigateTopLevel: (LyraRoute) -> Unit = { target ->
            navController.navigate(target.route) {
                popUpTo(LyraRoute.HOME.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = showMainChrome || currentRoute == LyraRoute.TERMINAL.route || currentRoute == LyraRoute.CODING.route,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = Color.Transparent) {
                    LyraDrawerContent(
                        userName = prefs?.userName.orEmpty(),
                        currentRoute = currentRoute,
                        sessions = chatUiState.sessions,
                        activeSessionId = chatUiState.activeSessionId,
                        onNewChat = chatVm::startNewSession,
                        onSelectSession = chatVm::selectSession,
                        onDeleteSession = chatVm::deleteSession,
                        onRenameSession = chatVm::renameSession,
                        onBranchSession = chatVm::branchSession,
                        onNavigate = { route ->
                            if (route in setOf(
                                    LyraRoute.VOICE_ENGINE,
                                    LyraRoute.ACTION_LOG,
                                    LyraRoute.TERMINAL,
                                    LyraRoute.CALLING,
                                    LyraRoute.JOURNAL,
                                    LyraRoute.BROWSER,
                                    LyraRoute.NOTIFICATIONS,
                                    LyraRoute.TOUCH_GUARD,
                                    LyraRoute.ACCESSIBILITY_SETUP,
                                    LyraRoute.TYPING_SETTINGS,
                                    LyraRoute.AGENTIC_MODE,
                                    LyraRoute.CODING,
                                    LyraRoute.PROVIDER_STUDIO,
                                    LyraRoute.SETTINGS,
                                    LyraRoute.SETTINGS_PERSONAL,
                                    LyraRoute.SETTINGS_ASSISTANT,
                                    LyraRoute.SETTINGS_SKILLS,
                                    LyraRoute.SETTINGS_EXTERNAL_AI,
                                    LyraRoute.SETTINGS_DATA,
                                    LyraRoute.SETTINGS_ADVANCED,
                                    LyraRoute.SETTINGS_APPEARANCE,
                                    LyraRoute.SETTINGS_UPDATES
                                )
                            ) {
                                navController.navigate(route.route) { launchSingleTop = true }
                            } else {
                                navigateTopLevel(route)
                            }
                        },
                        onClose = { scope.launch { drawerState.close() } }
                    )
                }
            }
        ) {
            LyraBackground {
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            if (showMainChrome && !isKeyboardOpen) {
                                LyraBottomBar(
                                    currentRoute = currentRoute,
                                    isLiveVoiceActive = isLiveActive,
                                    onNavigate = navigateTopLevel,
                                    onCenterOrbClick = {
                                        if (isLiveActive) {
                                            LyraLiveService.sendAction(context, LyraLiveService.ACTION_STOP)
                                        } else {
                                            navController.navigate(LyraRoute.CALLING.route) { launchSingleTop = true }
                                        }
                                    }
                                )
                            }
                        }
                    ) { innerPadding ->
                        val mainTabOrder = remember {
                            listOf(
                                LyraRoute.HOME,
                                LyraRoute.SCAN,
                                LyraRoute.YAADEIN,
                                LyraRoute.CHAT
                            )
                        }
                        val edgeIgnorePx = with(density) { 56.dp.toPx() }
                        val swipeThresholdPx = with(density) { 72.dp.toPx() }
                        val swipeModifier = if (showMainChrome && !isKeyboardOpen) {
                            Modifier.pointerInput(currentRoute, edgeIgnorePx, swipeThresholdPx) {
                                var totalDragX = 0f
                                var ignoreForDrawer = false
                                detectHorizontalDragGestures(
                                    onDragStart = { startOffset ->
                                        totalDragX = 0f
                                        ignoreForDrawer = startOffset.x < edgeIgnorePx && currentRoute == LyraRoute.HOME.route
                                    },
                                    onDragEnd = {
                                        if (!ignoreForDrawer) {
                                            val idx = mainTabOrder.indexOfFirst { it.route == currentRoute }
                                            if (idx >= 0) {
                                                if (totalDragX < -swipeThresholdPx && idx < mainTabOrder.lastIndex) {
                                                    navigateTopLevel(mainTabOrder[idx + 1])
                                                } else if (totalDragX > swipeThresholdPx && idx > 0) {
                                                    navigateTopLevel(mainTabOrder[idx - 1])
                                                }
                                            }
                                        }
                                        totalDragX = 0f
                                        ignoreForDrawer = false
                                    },
                                    onDragCancel = {
                                        totalDragX = 0f
                                        ignoreForDrawer = false
                                    },
                                    onHorizontalDrag = { _, dragAmount ->
                                        if (!ignoreForDrawer) totalDragX += dragAmount
                                    }
                                )
                            }
                        } else Modifier

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .then(
                                    if (currentRoute != LyraRoute.SPLASH.route && currentRoute != LyraRoute.ONBOARDING.route) {
                                        Modifier.windowInsetsPadding(WindowInsets.statusBars)
                                    } else Modifier
                                )
                                .then(swipeModifier)
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = LyraRoute.SPLASH.route,
                                enterTransition = {
                                    val fromIdx = mainTabOrder.indexOfFirst { it.route == initialState.destination.route }
                                    val toIdx = mainTabOrder.indexOfFirst { it.route == targetState.destination.route }
                                    val dir = if (fromIdx >= 0 && toIdx >= 0 && toIdx < fromIdx) {
                                        AnimatedContentTransitionScope.SlideDirection.Right
                                    } else {
                                        AnimatedContentTransitionScope.SlideDirection.Left
                                    }
                                    fadeIn(animationSpec = tween(200)) +
                                        slideIntoContainer(dir, animationSpec = tween(240)) { it / 6 }
                                },
                                exitTransition = {
                                    val fromIdx = mainTabOrder.indexOfFirst { it.route == initialState.destination.route }
                                    val toIdx = mainTabOrder.indexOfFirst { it.route == targetState.destination.route }
                                    val dir = if (fromIdx >= 0 && toIdx >= 0 && toIdx < fromIdx) {
                                        AnimatedContentTransitionScope.SlideDirection.Right
                                    } else {
                                        AnimatedContentTransitionScope.SlideDirection.Left
                                    }
                                    fadeOut(animationSpec = tween(160)) +
                                        slideOutOfContainer(dir, animationSpec = tween(200)) { it / 10 }
                                },
                                popEnterTransition = {
                                    fadeIn(animationSpec = tween(200)) +
                                        slideIntoContainer(
                                            AnimatedContentTransitionScope.SlideDirection.Right,
                                            animationSpec = tween(240)
                                        ) { it / 6 }
                                },
                                popExitTransition = {
                                    fadeOut(animationSpec = tween(160)) +
                                        slideOutOfContainer(
                                            AnimatedContentTransitionScope.SlideDirection.Right,
                                            animationSpec = tween(200)
                                        ) { it / 6 }
                                }
                            ) {
                                composable(LyraRoute.SPLASH.route) {
                                    SplashScreen(
                                        onFinish = {
                                            scope.launch {
                                                val snapshot = prefs ?: container.prefsRepo.getSnapshot()
                                                val next = if (snapshot.onboardingCompleted) {
                                                    LyraRoute.HOME.route
                                                } else {
                                                    LyraRoute.ONBOARDING.route
                                                }
                                                navController.navigate(next) {
                                                    popUpTo(LyraRoute.SPLASH.route) { inclusive = true }
                                                }
                                            }
                                        }
                                    )
                                }

                                composable(LyraRoute.ONBOARDING.route) {
                                    OnboardingScreen(
                                        viewModel = onboardingVm,
                                        onFinished = {
                                            navController.navigate(LyraRoute.HOME.route) {
                                                popUpTo(LyraRoute.ONBOARDING.route) { inclusive = true }
                                            }
                                        }
                                    )
                                }

                                composable(LyraRoute.HOME.route) {
                                    HomeScreen(
                                        viewModel = homeVm,
                                        onOpenMenu = { scope.launch { drawerState.open() } },
                                        onOpenChatWithPrompt = { prompt ->
                                            navigateTopLevel(LyraRoute.CHAT)
                                            if (prompt.isNotBlank()) chatVm.sendPrompt(prompt)
                                        },
                                        onOpenChatWithAttachment = { uri ->
                                            chatVm.attachUri(context, uri)
                                            navigateTopLevel(LyraRoute.CHAT)
                                        },
                                        onOpenVoiceEngine = {
                                            navController.navigate(LyraRoute.VOICE_ENGINE.route) { launchSingleTop = true }
                                        },
                                        onOpenCalling = {
                                            navController.navigate(LyraRoute.CALLING.route) { launchSingleTop = true }
                                        },
                                        onOpenJournal = {
                                            navController.navigate(LyraRoute.JOURNAL.route) { launchSingleTop = true }
                                        },
                                        onOpenNotifications = {
                                            navController.navigate(LyraRoute.NOTIFICATIONS.route) { launchSingleTop = true }
                                        },
                                        onPlayMusic = { query ->
                                            scope.launch {
                                                PlayMusicTool(container.prefsRepo).execute(context, mapOf("query" to query))
                                            }
                                        },
                                        onOpenThemePicker = { showThemeSheet = true },
                                        updateBanner = if (FeatureFlags.ENABLE_IN_APP_UPDATES) {
                                            {
                                                HomeUpdateBanner(
                                                    updateState = updateState,
                                                    updateConfig = updateConfig,
                                                    isSuppressed = isBusyLiveOrBuild,
                                                    onOpenSheet = { showUpdateSheet = true },
                                                    onSnooze = { container.appUpdateManager.snoozeUpdate() }
                                                )
                                            }
                                        } else null
                                    )
                                }

                                composable(LyraRoute.SCAN.route) {
                                    ScanScreen(
                                        geminiClient = container.llmRouter.geminiClient,
                                        apiKeyStore = container.apiKeyStore,
                                        prefsRepo = container.prefsRepo,
                                        onOpenMenu = { scope.launch { drawerState.open() } }
                                    )
                                }

                                composable(LyraRoute.CALLING.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        CallingScreen(
                                            settingsViewModel = settingsVm,
                                            onBack = { navController.popBackStack() },
                                            onOpenVoiceEngine = {
                                                navController.navigate(LyraRoute.VOICE_ENGINE.route) { launchSingleTop = true }
                                            }
                                        )
                                    }
                                }

                                composable(LyraRoute.YAADEIN.route) {
                                    YaadeinScreen(
                                        viewModel = yaadeinVm,
                                        onOpenMenu = { scope.launch { drawerState.open() } },
                                        onOpenNotifications = {
                                            navController.navigate(LyraRoute.NOTIFICATIONS.route) { launchSingleTop = true }
                                        },
                                        onRoutineDispatched = {
                                            navigateTopLevel(LyraRoute.HOME)
                                        }
                                    )
                                }

                                composable(LyraRoute.CHAT.route) {
                                    ChatScreen(
                                        viewModel = chatVm,
                                        onOpenMenu = { scope.launch { drawerState.open() } },
                                        onOpenVoiceEngine = {
                                            navController.navigate(LyraRoute.VOICE_ENGINE.route) { launchSingleTop = true }
                                        }
                                    )
                                }

                                composable(LyraRoute.JOURNAL.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        JournalScreen(
                                            journalStore = container.journalStore,
                                            prefsRepo = container.prefsRepo,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.BROWSER.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        BrowserScreen(
                                            onOpenMenu = { scope.launch { drawerState.open() } },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.NOTIFICATIONS.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        NotificationsScreen(
                                            notificationsStore = container.notificationsStore,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.TOUCH_GUARD.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        TouchGuardScreen(
                                            dao = container.database.lyraDao(),
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.TERMINAL.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        TerminalScreen(
                                            viewModel = terminalVm,
                                            onOpenMenu = { scope.launch { drawerState.open() } }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        SettingsScreen(
                                            viewModel = settingsVm,
                                            onOpenMenu = { scope.launch { drawerState.open() } },
                                            onOpenPersonal = {
                                                navController.navigate(LyraRoute.SETTINGS_PERSONAL.route) { launchSingleTop = true }
                                            },
                                            onOpenAssistant = {
                                                navController.navigate(LyraRoute.SETTINGS_ASSISTANT.route) { launchSingleTop = true }
                                            },
                                            onOpenVoiceEngine = {
                                                navController.navigate(LyraRoute.VOICE_ENGINE.route) { launchSingleTop = true }
                                            },
                                            onOpenProviderStudio = {
                                                navController.navigate(LyraRoute.PROVIDER_STUDIO.route) { launchSingleTop = true }
                                            },
                                            onOpenExternalAi = {
                                                navController.navigate(LyraRoute.SETTINGS_EXTERNAL_AI.route) { launchSingleTop = true }
                                            },
                                            onOpenLiveVoice = {
                                                navController.navigate(LyraRoute.CALLING.route) { launchSingleTop = true }
                                            },
                                            onOpenTyping = {
                                                navController.navigate(LyraRoute.TYPING_SETTINGS.route) { launchSingleTop = true }
                                            },
                                            onOpenAgenticMode = {
                                                navController.navigate(LyraRoute.AGENTIC_MODE.route) { launchSingleTop = true }
                                            },
                                            onOpenCoding = {
                                                navController.navigate(LyraRoute.CODING.route) { launchSingleTop = true }
                                            },
                                            onOpenBrowser = {
                                                navController.navigate(LyraRoute.BROWSER.route) { launchSingleTop = true }
                                            },
                                            onOpenJournal = {
                                                navController.navigate(LyraRoute.JOURNAL.route) { launchSingleTop = true }
                                            },
                                            onOpenTerminal = {
                                                navController.navigate(LyraRoute.TERMINAL.route) { launchSingleTop = true }
                                            },
                                            onOpenNotifications = {
                                                navController.navigate(LyraRoute.NOTIFICATIONS.route) { launchSingleTop = true }
                                            },
                                            onOpenSkills = {
                                                navController.navigate(LyraRoute.SETTINGS_SKILLS.route) { launchSingleTop = true }
                                            },
                                            onOpenSkillCenter = {
                                                navController.navigate(LyraRoute.SKILL_CENTER.route) { launchSingleTop = true }
                                            },
                                            onOpenTouchGuard = {
                                                navController.navigate(LyraRoute.TOUCH_GUARD.route) { launchSingleTop = true }
                                            },
                                            onOpenDataBackup = {
                                                navController.navigate(LyraRoute.SETTINGS_DATA.route) { launchSingleTop = true }
                                            },
                                            onOpenActionLog = {
                                                navController.navigate(LyraRoute.ACTION_LOG.route) { launchSingleTop = true }
                                            },
                                            onOpenAdvanced = {
                                                navController.navigate(LyraRoute.SETTINGS_ADVANCED.route) { launchSingleTop = true }
                                            },
                                            onOpenAppearance = {
                                                navController.navigate(LyraRoute.SETTINGS_APPEARANCE.route) { launchSingleTop = true }
                                            },
                                            onOpenUpdates = {
                                                navController.navigate(LyraRoute.SETTINGS_UPDATES.route) { launchSingleTop = true }
                                            },
                                            onReopenOnboarding = {
                                                navController.navigate(LyraRoute.ONBOARDING.route) {
                                                    popUpTo(LyraRoute.HOME.route) { inclusive = true }
                                                }
                                            },
                                            hasUpdatesSection = FeatureFlags.ENABLE_IN_APP_UPDATES
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_PERSONAL.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        PersonalSettingsScreen(
                                            viewModel = settingsVm,
                                            onOpenVoiceEngine = {
                                                navController.navigate(LyraRoute.VOICE_ENGINE.route) { launchSingleTop = true }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_ASSISTANT.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        AssistantSettingsScreen(
                                            viewModel = settingsVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_SKILLS.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        SkillsSettingsScreen(
                                            viewModel = settingsVm,
                                            onOpenSkillEngine = {
                                                navController.navigate(LyraRoute.SKILL_CENTER.route) { launchSingleTop = true }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_EXTERNAL_AI.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        ExternalAiSkillsScreen(
                                            onOpenSkills = {
                                                navController.navigate(LyraRoute.SETTINGS_SKILLS.route) { launchSingleTop = true }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_DATA.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        DataBackupSettingsScreen(
                                            viewModel = settingsVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_ADVANCED.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        AdvancedSettingsScreen(
                                            viewModel = settingsVm,
                                            onOpenAccessibilitySetup = {
                                                navController.navigate(LyraRoute.ACCESSIBILITY_SETUP.route) { launchSingleTop = true }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_APPEARANCE.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        AppearanceSettingsScreen(
                                            viewModel = settingsVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.SETTINGS_UPDATES.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        UpdatesSettingsScreen(
                                            onBack = { navController.popBackStack() }
                                        ) {
                                            if (FeatureFlags.ENABLE_IN_APP_UPDATES) {
                                                SettingsAppUpdatesSection(
                                                    installedVersionName = container.appUpdateManager.installedVersionName,
                                                    installedVersionCode = container.appUpdateManager.installedVersionCode,
                                                    installedCertShort = container.appUpdateManager.installedCertShort,
                                                    installedCertFull = container.appUpdateManager.installedCertSha256,
                                                    config = updateConfig,
                                                    updateState = updateState,
                                                    maskedToken = maskedUpdateToken,
                                                    onCheckNow = {
                                                        openSheetAfterManualCheck = true
                                                        container.appUpdateManager.checkForUpdate(manual = true)
                                                    },
                                                    onOpenSheet = { showUpdateSheet = true },
                                                    onOpenSourceConfig = { showUpdateSourceDialog = true },
                                                    onToggleAutoCheck = { scope.launch { container.prefsRepo.setUpdateAutoCheck(it) } },
                                                    onToggleWifiOnly = { scope.launch { container.prefsRepo.setUpdateWifiOnly(it) } }
                                                )
                                            }
                                        }
                                    }
                                }

                                composable(LyraRoute.VOICE_ENGINE.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        VoiceEngineScreen(
                                            viewModel = settingsVm,
                                            onBack = { navController.popBackStack() },
                                            onOpenAgenticMode = {
                                                navController.navigate(LyraRoute.AGENTIC_MODE.route) { launchSingleTop = true }
                                            },
                                            onOpenProviderStudio = {
                                                navController.navigate(LyraRoute.PROVIDER_STUDIO.route) { launchSingleTop = true }
                                            }
                                        )
                                    }
                                }

                                composable(LyraRoute.ACTION_LOG.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        ActionLogScreen(
                                            safetyGate = container.safetyGate,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.ACCESSIBILITY_SETUP.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        AccessibilitySetupScreen(
                                            router = container.screenControllerRouter,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.TYPING_SETTINGS.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        TypingSettingsScreen(
                                            viewModel = settingsVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.AGENTIC_MODE.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        AgenticModeScreen(
                                            agenticRunner = container.agenticRunner,
                                            onOpenAccessibilitySetup = {
                                                navController.navigate(LyraRoute.ACCESSIBILITY_SETUP.route) { launchSingleTop = true }
                                            },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.CODING.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        CodingScreen(
                                            codingAssistant = container.codingAssistant,
                                            termuxBridge = container.termuxBridge,
                                            prefsRepo = container.prefsRepo,
                                            onOpenMenu = { scope.launch { drawerState.open() } },
                                                onOpenTerminal = {
                                                    navController.navigate(LyraRoute.TERMINAL.route) { launchSingleTop = true }
                                                }
                                        )
                                    }
                                }

                                composable(LyraRoute.SKILL_CENTER.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        SkillCenterScreen(
                                            viewModel = skillCenterVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }

                                composable(LyraRoute.PROVIDER_STUDIO.route) {
                                    Box(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                                        ProviderStudioScreen(
                                            viewModel = studioVm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // In-app Compose rainbow glow fallback when overlay permission is missing
                    var canOverlay by remember {
                        mutableStateOf(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                Settings.canDrawOverlays(context)
                            } else true
                        )
                    }
                    LifecycleResumeEffect(Unit) {
                        canOverlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            Settings.canDrawOverlays(context)
                        } else true
                        container.appUpdateManager.onAppResumed()
                        onPauseOrDispose {}
                    }
                    if (!canOverlay) {
                        RainbowGlowBorderOverlay(
                            state = liveSnapshot.state,
                            amplitude = liveSnapshot.amplitude,
                            muted = liveSnapshot.muted
                        )
                    }

                    // Global SafetyGate Approve / Cancel banner overlay
                    val pending = safetyRequest
                    if (pending != null) {
                        SafetyApprovalBanner(
                            request = pending,
                            onApprove = { container.safetyGate.approveCurrent() },
                            onCancel = { container.safetyGate.cancelCurrent() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(bottom = if (showMainChrome) 76.dp else 12.dp)
                        )
                    }

                    if (FeatureFlags.ENABLE_IN_APP_UPDATES && showUpdateSheet) {
                        UpdateBottomSheet(
                            installedVersionName = container.appUpdateManager.installedVersionName,
                            installedVersionCode = container.appUpdateManager.installedVersionCode,
                            state = updateState,
                            onDismiss = { showUpdateSheet = false },
                            onStartDownload = { manifest ->
                                container.appUpdateManager.startOrResumeDownload(manifest)
                            },
                            onPauseDownload = { container.appUpdateManager.pauseDownload() },
                            onCancelDownload = { manifest -> container.appUpdateManager.cancelDownload(manifest) },
                            onOpenPermissionSettings = { container.appUpdateManager.openInstallPermissionSettings() },
                            onInstallNow = { apkFile ->
                                container.appUpdateManager.launchInstall(apkFile)
                                    .onFailure { err ->
                                        android.widget.Toast.makeText(
                                            context,
                                            err.message ?: "Installer launch fail hua.",
                                            android.widget.Toast.LENGTH_LONG
                                        ).show()
                                    }
                            },
                            onSkipVersion = { code -> container.appUpdateManager.skipVersion(code) },
                            onSnooze = { container.appUpdateManager.snoozeUpdate() },
                            onRetryCheck = {
                                openSheetAfterManualCheck = true
                                container.appUpdateManager.checkForUpdate(manual = true)
                            },
                            onOpenSourceConfig = { showUpdateSourceDialog = true },
                            onDismissError = { container.appUpdateManager.dismissError() },
                            onDownloadOnMobileData = { manifest ->
                                container.appUpdateManager.startOrResumeDownload(manifest, bypassWifiOnly = true)
                            },
                            onOpenInBrowser = { url ->
                                container.appUpdateManager.openInBrowser(url)
                                    .onFailure { err ->
                                        android.widget.Toast.makeText(
                                            context,
                                            err.message ?: "Browser open nahi ho paaya.",
                                            android.widget.Toast.LENGTH_LONG
                                        ).show()
                                    }
                            }
                        )
                    }

                    if (FeatureFlags.ENABLE_IN_APP_UPDATES && showUpdateSourceDialog) {
                        UpdateSourceConfigDialog(
                            config = updateConfig,
                            maskedToken = maskedUpdateToken,
                            onDismiss = { showUpdateSourceDialog = false },
                            onSave = { mode, repo, url, token ->
                                openSheetAfterManualCheck = true
                                container.appUpdateManager.saveSourceSettings(mode, repo, url, token)
                            },
                            onClearToken = { container.appUpdateManager.clearGithubToken() }
                        )
                    }

                    if (showThemeSheet) {
                        val sheetPalette = LyraThemeTokens.palette
                        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        ModalBottomSheet(
                            onDismissRequest = { showThemeSheet = false },
                            sheetState = sheetState,
                            containerColor = sheetPalette.bgMid,
                            contentColor = sheetPalette.textPrimary
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp)
                                    .navigationBarsPadding()
                            ) {
                                ThemeCustomizationStudio(
                                    themeMode = themeMode,
                                    accentTheme = accentTheme,
                                    backgroundStyle = backgroundStyle,
                                    cornerStyle = cardCornerStyle,
                                    vividGlowEnabled = vividGlowEnabled,
                                    onThemeModeChange = settingsVm::setThemeMode,
                                    onAccentThemeChange = settingsVm::setAccentTheme,
                                    onBackgroundStyleChange = settingsVm::setBackgroundStyle,
                                    onCornerStyleChange = settingsVm::setCardCornerStyle,
                                    onVividGlowChange = settingsVm::setVividGlowEnabled,
                                    onResetDefaults = settingsVm::resetAppearance
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
