package com.lyra.ai

import android.app.Application
import com.lyra.ai.core.accessibility.ScreenControllerRouter
import com.lyra.ai.core.agentic.AgenticRunner
import com.lyra.ai.core.brain.LyraUnifiedBrain
import com.lyra.ai.core.coding.CodingAssistant
import com.lyra.ai.core.coding.DevJobManager
import com.lyra.ai.core.customproviders.engine.UniversalCustomApiEngine
import com.lyra.ai.core.customproviders.integration.CommonModelInvoker
import com.lyra.ai.core.customproviders.security.CustomProviderSecretVault
import com.lyra.ai.core.customproviders.storage.CustomProviderRepository
import com.lyra.ai.core.customproviders.storage.StudioPreferencesStore
import com.lyra.ai.core.data.ChatRepository
import java.io.File
import com.lyra.ai.core.data.JournalStore
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.NotificationsStore
import com.lyra.ai.core.data.PersonalProductivityStore
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.RoutineStore
import com.lyra.ai.core.data.db.LyraDatabase
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmProvider
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.AgentOrchestrator
import com.lyra.ai.core.update.AppUpdateManager
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.TaskDispatcher
import com.lyra.ai.core.tools.TaskPlanner
import com.lyra.ai.core.tools.ToolRegistry
import com.lyra.ai.core.tools.impl.AgenticTaskTool
import com.lyra.ai.core.tools.impl.CallPhoneTool
import com.lyra.ai.core.tools.impl.CodingAssistantTool
import com.lyra.ai.core.tools.impl.DraftEmailTool
import com.lyra.ai.core.tools.impl.DraftSmsTool
import com.lyra.ai.core.tools.impl.ForgetFactTool
import com.lyra.ai.core.tools.impl.GetDeviceStatusTool
import com.lyra.ai.core.tools.impl.JournalAddTool
import com.lyra.ai.core.tools.impl.JournalReadTool
import com.lyra.ai.core.tools.impl.ListMemoriesTool
import com.lyra.ai.core.tools.impl.MediaControlTool
import com.lyra.ai.core.tools.impl.OpenAppTool
import com.lyra.ai.core.tools.impl.OpenUrlTool
import com.lyra.ai.core.tools.impl.PlayMusicTool
import com.lyra.ai.core.tools.impl.PressKeyTool
import com.lyra.ai.core.tools.impl.ReadPageTool
import com.lyra.ai.core.tools.impl.ReadScreenTool
import com.lyra.ai.core.tools.impl.RememberFactTool
import com.lyra.ai.core.tools.impl.RunTermuxCommandTool
import com.lyra.ai.core.tools.impl.ScrollScreenTool
import com.lyra.ai.core.tools.impl.SearchContactsTool
import com.lyra.ai.core.tools.impl.SearchWebTool
import com.lyra.ai.core.tools.impl.SetAlarmTool
import com.lyra.ai.core.tools.impl.ShizukuShellTool
import com.lyra.ai.core.tools.impl.SwipeScreenTool
import com.lyra.ai.core.tools.impl.TapScreenTool
import com.lyra.ai.core.tools.impl.TouchGuardTool
import com.lyra.ai.core.tools.impl.TypeTextTool
import com.lyra.ai.core.tools.impl.AddCalendarEventTool
import com.lyra.ai.core.tools.impl.AddTodoTool
import com.lyra.ai.core.tools.impl.AskChatGptTool
import com.lyra.ai.core.tools.impl.AskGeminiAppTool
import com.lyra.ai.core.tools.impl.CheckExternalAiAppsTool
import com.lyra.ai.core.tools.impl.ClipboardReadTool
import com.lyra.ai.core.tools.impl.ClipboardWriteTool
import com.lyra.ai.core.tools.impl.CompleteTodoTool
import com.lyra.ai.core.tools.impl.CraftFlowPromptTool
import com.lyra.ai.core.tools.impl.ExpenseSummaryTool
import com.lyra.ai.core.tools.impl.HabitCheckInTool
import com.lyra.ai.core.tools.impl.HabitSummaryTool
import com.lyra.ai.core.tools.impl.ListTodosTool
import com.lyra.ai.core.tools.impl.LogExpenseTool
import com.lyra.ai.core.tools.impl.OpenFlowAiTool
import com.lyra.ai.core.tools.impl.OpenMapsNavigationTool
import com.lyra.ai.core.tools.impl.OpenSystemPanelTool
import com.lyra.ai.core.tools.impl.RunRoutineMacroTool
import com.lyra.ai.core.tools.impl.SetVolumeTool
import com.lyra.ai.core.tools.impl.SummarizeNotesQuizTool
import com.lyra.ai.core.tools.impl.ToggleFlashlightTool
import com.lyra.ai.core.tools.impl.TranslateRewriteTool
import com.lyra.ai.core.tools.impl.WeatherTool
import com.lyra.ai.core.tools.impl.buildTermuxApiTools

class AppContainer(application: Application) {
    val appContext = application
    val apiKeyStore = ApiKeyStore(application)
    val prefsRepo = PreferencesRepository(application)
    val database = LyraDatabase.getInstance(application)
    val memoryStore = MemoryStore(database.lyraDao(), apiKeyStore)
    val routineStore = RoutineStore(database.lyraDao(), apiKeyStore)
    val journalStore = JournalStore(database.lyraDao(), apiKeyStore)
    val notificationsStore = NotificationsStore(database.lyraDao())
    val chatRepo = ChatRepository(database.lyraDao(), memoryStore, routineStore, journalStore)
    val llmRouter = LlmRouter(GeminiClient())
    val llmProvider: LlmProvider = llmRouter.geminiClient

    // Universal Custom AI Provider Studio (isolated vault, repository, HTTP engine & common invoker)
    val customProviderVault = CustomProviderSecretVault(application)
    val studioPrefsStore = StudioPreferencesStore(application)
    val customProviderRepository = CustomProviderRepository(
        dao = database.lyraDao(),
        vault = customProviderVault,
        prefsStore = studioPrefsStore
    )
    val universalCustomApiEngine = UniversalCustomApiEngine(customProviderRepository)
    val commonModelInvoker = CommonModelInvoker(
        repository = customProviderRepository,
        engine = universalCustomApiEngine,
        geminiClient = llmRouter.geminiClient,
        apiKeyStore = apiKeyStore,
        prefsRepo = prefsRepo
    )

    // Phase 1B bridges
    val termuxBridge = TermuxBridge(application, database.lyraDao())
    val shizukuBridge = ShizukuBridge(application)

    // Phase 1B & Phase 3 tool engine
    val safetyGate = SafetyGate(database.lyraDao())

    // Phase 4 screen control & agentic mode
    val screenControllerRouter = ScreenControllerRouter(prefsRepo, shizukuBridge)
    val agenticRunner = AgenticRunner(
        context = application,
        router = screenControllerRouter,
        safetyGate = safetyGate,
        geminiClient = llmRouter.geminiClient,
        llmRouter = llmRouter,
        apiKeyStore = apiKeyStore,
        prefsRepo = prefsRepo,
        notificationsStore = notificationsStore
    )

    // Persistent background dev job manager
    val devJobManager = DevJobManager(File(application.filesDir, "lyra_dev_jobs.json"))

    // Local atomic JSON store for Todos, Expenses, and Habit streaks
    val productivityStore = PersonalProductivityStore(File(application.filesDir, "lyra_productivity.json"))

    // Unified 5-layer memory engine (wraps existing Room, MemoryStore, ChatRepository, DevJobManager)
    val unifiedMemory = UnifiedMemoryEngine(
        dao = database.lyraDao(),
        memoryStore = memoryStore,
        chatRepo = chatRepo,
        devJobManager = devJobManager,
        projectStorageFile = File(application.filesDir, "lyra_project_memory.tsv")
    )

    // Phase 5 coding assistant over Termux
    val codingAssistant = CodingAssistant(
        termuxBridge = termuxBridge,
        safetyGate = safetyGate,
        geminiClient = llmRouter.geminiClient,
        llmRouter = llmRouter,
        apiKeyStore = apiKeyStore,
        prefsRepo = prefsRepo,
        notificationsStore = notificationsStore,
        appContext = application,
        memoryStore = memoryStore,
        devJobManager = devJobManager
    )

    val toolRegistry = ToolRegistry(prefsRepo).apply {
        register(GetDeviceStatusTool())
        register(SetAlarmTool())
        register(SearchContactsTool())
        register(OpenAppTool())
        register(DraftSmsTool())
        register(CallPhoneTool())
        register(RememberFactTool(memoryStore))
        register(ForgetFactTool(memoryStore))
        register(ListMemoriesTool(memoryStore))
        register(RunTermuxCommandTool(termuxBridge, safetyGate))

        // Phase 3 daily-life, browser, email & Termux:API tools
        register(PlayMusicTool(prefsRepo))
        register(MediaControlTool())
        register(JournalAddTool(journalStore))
        register(JournalReadTool(journalStore))
        register(DraftEmailTool())
        register(TouchGuardTool())
        register(OpenUrlTool())
        register(SearchWebTool(llmRouter.geminiClient, apiKeyStore, prefsRepo))
        register(ReadPageTool())
        buildTermuxApiTools(termuxBridge).forEach { register(it) }

        // Phase 4 screen reading, touch control, typing & agentic tools
        register(ReadScreenTool(screenControllerRouter, llmRouter.geminiClient, apiKeyStore, prefsRepo))
        register(TapScreenTool(screenControllerRouter))
        register(SwipeScreenTool(screenControllerRouter))
        register(ScrollScreenTool(screenControllerRouter))
        register(TypeTextTool(screenControllerRouter, prefsRepo))
        register(PressKeyTool(screenControllerRouter))
        register(AgenticTaskTool(agenticRunner))

        // Phase 5 coding assistant tool
        register(CodingAssistantTool(codingAssistant))

        // Part 0 Shizuku free-form shell tool (off by default in Settings → Advanced)
        register(ShizukuShellTool(shizukuBridge, prefsRepo, safetyGate))

        // External AI Apps Skill Pack (ChatGPT, Gemini, Flow AI, Translator, Notes/Quiz)
        register(AskChatGptTool(screenControllerRouter))
        register(AskGeminiAppTool(screenControllerRouter))
        register(OpenFlowAiTool(screenControllerRouter))
        register(CraftFlowPromptTool())
        register(CheckExternalAiAppsTool())
        register(TranslateRewriteTool(llmRouter.geminiClient, apiKeyStore, prefsRepo))
        register(SummarizeNotesQuizTool(llmRouter.geminiClient, apiKeyStore, prefsRepo, journalStore))

        // Device Controls (Play-Policy compliant)
        register(ToggleFlashlightTool())
        register(SetVolumeTool())
        register(OpenSystemPanelTool())
        register(ClipboardReadTool())
        register(ClipboardWriteTool())
        register(OpenMapsNavigationTool())

        // Productivity, Weather & Daily Routine Macros
        register(AddCalendarEventTool())
        register(AddTodoTool(productivityStore))
        register(ListTodosTool(productivityStore))
        register(CompleteTodoTool(productivityStore))
        register(LogExpenseTool(productivityStore))
        register(ExpenseSummaryTool(productivityStore))
        register(HabitCheckInTool(productivityStore))
        register(HabitSummaryTool(productivityStore))
        register(WeatherTool())
        register(RunRoutineMacroTool(productivityStore))
    }

    val skillEngineCoordinator by lazy {
        com.lyra.ai.core.skills.SkillEngineCoordinator(
            context = application,
            apiKeyStore = apiKeyStore,
            prefsRepo = prefsRepo,
            llmRouter = llmRouter,
            termuxBridge = termuxBridge,
            shizukuBridge = shizukuBridge,
            safetyGate = safetyGate,
            toolRegistry = toolRegistry,
            memoryStore = memoryStore,
            unifiedMemory = unifiedMemory
        )
    }

    val taskPlanner = TaskPlanner(toolRegistry, llmRouter, prefsRepo, apiKeyStore)
    val orchestrator = AgentOrchestrator(
        context = application,
        toolRegistry = toolRegistry,
        safetyGate = safetyGate,
        llmRouter = llmRouter,
        prefsRepo = prefsRepo,
        apiKeyStore = apiKeyStore,
        memoryStore = memoryStore
    )
    val taskDispatcher = TaskDispatcher(
        taskPlanner = taskPlanner,
        orchestrator = orchestrator,
        safetyGate = safetyGate,
        onStopHook = {
            screenControllerRouter.cancelActiveAction()
            agenticRunner.stop()
            codingAssistant.stop()
            skillEngineCoordinator.executionController.emergencyStopAll()
            universalCustomApiEngine.emergencyStopAll()
        }
    )

    init {
        llmRouter.customStudioInvoker = commonModelInvoker
        skillEngineCoordinator.registerGeminiTools()
    }

    // Single central brain shared identically by BOTH Gemini Chat and Gemini Live Voice
    val unifiedBrain = LyraUnifiedBrain(
        chatRepo = chatRepo,
        memoryStore = memoryStore,
        unifiedMemory = unifiedMemory,
        codingAssistant = codingAssistant,
        taskDispatcher = taskDispatcher
    )

    // Unified in-app self-update manager (public GitHub, encrypted private PAT, or custom URL)
    val appUpdateManager = AppUpdateManager(
        context = application,
        prefsRepo = prefsRepo,
        apiKeyStore = apiKeyStore
    )
}

class LyraApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
