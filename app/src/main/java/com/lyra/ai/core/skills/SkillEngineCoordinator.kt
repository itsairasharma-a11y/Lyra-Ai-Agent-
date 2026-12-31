package com.lyra.ai.core.skills

import android.content.Context
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.skills.brain.DiscoverOrRecommendSkillTool
import com.lyra.ai.core.skills.brain.InvokeDynamicSkillTool
import com.lyra.ai.core.skills.brain.SkillBrainAdvisor
import com.lyra.ai.core.skills.brain.SkillMemoryManager
import com.lyra.ai.core.skills.engine.CompatibilityAnalyzer
import com.lyra.ai.core.skills.engine.DependencyResolver
import com.lyra.ai.core.skills.engine.RollbackManager
import com.lyra.ai.core.skills.engine.SkillInstaller
import com.lyra.ai.core.skills.engine.SkillPermissionManager
import com.lyra.ai.core.skills.engine.SkillUpdateManager
import com.lyra.ai.core.skills.network.GitHubConnector
import com.lyra.ai.core.skills.network.SkillDiscoveryEngine
import com.lyra.ai.core.skills.network.SkillRepositoryManager
import com.lyra.ai.core.skills.runtime.ExecutionController
import com.lyra.ai.core.skills.runtime.SkillRuntimeManager
import com.lyra.ai.core.skills.security.SkillPackageParser
import com.lyra.ai.core.skills.security.SkillSecurityScanner
import com.lyra.ai.core.skills.storage.SkillDiagnostics
import com.lyra.ai.core.skills.storage.SkillRegistry
import com.lyra.ai.core.skills.storage.SkillSettingsStore
import com.lyra.ai.core.skills.storage.SkillStorageLayout
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.ToolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Unified coordinator wiring all 16 LYRA Skill Engine components cleanly as a standalone module
 * integrated into AppContainer without duplicating existing agents, bridges, or storage.
 */
class SkillEngineCoordinator(
    private val context: Context,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository,
    private val llmRouter: LlmRouter,
    private val termuxBridge: TermuxBridge,
    private val shizukuBridge: ShizukuBridge,
    private val safetyGate: SafetyGate,
    private val toolRegistry: ToolRegistry,
    private val memoryStore: MemoryStore,
    private val unifiedMemory: UnifiedMemoryEngine,
    rootDir: File = File(context.filesDir, "lyra_skill_engine")
) {
    // Storage & Diagnostics (#14, #16)
    val storage = SkillStorageLayout(rootDir)
    val settingsStore = SkillSettingsStore(storage.settingsFile)
    val diagnostics = SkillDiagnostics(storage.logsFile)
    val registry = SkillRegistry(storage)

    // Network & Sources (#1, #2, #3)
    val gitHubConnector = GitHubConnector(apiKeyStore = apiKeyStore)
    val discoveryEngine = SkillDiscoveryEngine(gitHubConnector)
    val packageParser = SkillPackageParser()
    val repositoryManager = SkillRepositoryManager(storage.stagingRoot, gitHubConnector, packageParser)

    // Security, Compatibility & Permissions (#5, #6, #7, #8)
    val securityScanner = SkillSecurityScanner()
    val compatibilityAnalyzer = CompatibilityAnalyzer(termuxBridge, shizukuBridge)
    val dependencyResolver = DependencyResolver(compatibilityAnalyzer, toolRegistry)
    val permissionManager = SkillPermissionManager(registry, diagnostics)

    // Lifecycle & Rollback (#9, #12, #13)
    val rollbackManager = RollbackManager(storage, registry, packageParser, securityScanner, settingsStore, diagnostics)
    val installer = SkillInstaller(
        storage = storage,
        registry = registry,
        securityScanner = securityScanner,
        compatibilityAnalyzer = compatibilityAnalyzer,
        dependencyResolver = dependencyResolver,
        rollbackManager = rollbackManager,
        settingsStore = settingsStore,
        diagnostics = diagnostics
    )
    val updateManager = SkillUpdateManager(registry, gitHubConnector, repositoryManager, installer, diagnostics)

    // Memory & Runtime (#10, #11, #15)
    val memoryManager = SkillMemoryManager(unifiedMemory, memoryStore, settingsStore, diagnostics)
    val runtimeManager = SkillRuntimeManager(
        context = context,
        llmRouter = llmRouter,
        prefsRepo = prefsRepo,
        apiKeyStore = apiKeyStore,
        termuxBridge = termuxBridge,
        compatibilityAnalyzer = compatibilityAnalyzer,
        toolRegistry = toolRegistry
    )
    val executionController = ExecutionController(
        context = context,
        storage = storage,
        registry = registry,
        permissionManager = permissionManager,
        runtimeManager = runtimeManager,
        settingsStore = settingsStore,
        memoryManager = memoryManager,
        safetyGate = safetyGate,
        diagnostics = diagnostics
    )

    // AI Intelligence (Section 7)
    val brainAdvisor = SkillBrainAdvisor(
        llmRouter = llmRouter,
        prefsRepo = prefsRepo,
        apiKeyStore = apiKeyStore,
        registry = registry,
        discoveryEngine = discoveryEngine,
        executionController = executionController,
        memoryManager = memoryManager
    )

    init {
        installer.recoverInterruptedTransactions()
    }

    fun registerGeminiTools() {
        toolRegistry.register(DiscoverOrRecommendSkillTool(brainAdvisor))
        toolRegistry.register(InvokeDynamicSkillTool(executionController, registry))
    }

    suspend fun exportSkillZip(skillId: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rec = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
            val srcDir = File(rec.installDirPath)
            require(srcDir.exists() && srcDir.isDirectory) { "Skill files missing hain." }
            val exportDir = File(storage.rootDir, "exports").apply { mkdirs() }
            val zipFile = File(exportDir, "${SkillStorageLayout.sanitizeSegment(skillId)}_v${rec.manifest.version}.zip")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                srcDir.walkTopDown().filter { it.isFile }.forEach { f ->
                    val rel = f.relativeTo(srcDir).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(rel))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            zipFile
        }
    }
}
