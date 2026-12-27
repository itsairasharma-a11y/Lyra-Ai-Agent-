package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.accessibility.ScreenControllerRouter
import com.lyra.ai.core.agentic.AgenticRunner
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class ReadScreenTool(
    private val router: ScreenControllerRouter,
    private val geminiClient: GeminiClient,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository
) : LyraTool {
    override val name = "read_screen"
    override val description = "Read the active screen's text node tree first; falls back to screenshot vision when text is sparse. Never reads password fields."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val ctrl = router.activeController()
            ?: return ToolResult(false, "Accessibility ya Shizuku me se koi bhi screen backend active nahi hai.")
        val snap = ctrl.readScreen()
        if (snap.textSummary.length >= 25) {
            val out = buildString {
                appendLine("Backend: ${snap.backendUsed}")
                if (snap.packageName.isNotBlank()) appendLine("App: ${snap.packageName}")
                if (snap.note.isNotBlank()) appendLine(snap.note)
                append(snap.textSummary.take(4000))
            }
            return ToolResult(true, "Screen read via ${snap.backendUsed} (${snap.packageName.ifBlank { "active app" }})", out)
        }
        // Fallback: screenshot -> Gemini vision (respects FLAG_SECURE returning null)
        val shot = ctrl.takeScreenshotJpeg()
            ?: return ToolResult(
                false,
                "Screen text nahi mila aur screenshot bhi available nahi hai (ya secure FLAG_SECURE screen ho sakti hai)."
            )
        val key = apiKeyStore.getGeminiKey().orEmpty()
        if (key.isBlank()) {
            return ToolResult(false, "Screenshot fallback ke liye Gemini API key missing hai.")
        }
        val prefs = prefsRepo.getSnapshot()
        return geminiClient.generateWithImage(
            apiKey = key,
            modelId = prefs.selectedModelId,
            jpegBytes = shot,
            prompt = "Describe concisely what is currently shown on this Android screen and list visible buttons or inputs. Do not guess hidden passwords."
        ).fold(
            onSuccess = { text -> ToolResult(true, "Screen vision (${ctrl.backendName}): ${text.take(140)}", text) },
            onFailure = { err -> ToolResult(false, err.message ?: "Screenshot vision fail hua.") }
        )
    }
}

class TapScreenTool(private val router: ScreenControllerRouter) : LyraTool {
    override val name = "tap_screen"
    override val description = "Tap coordinates (x, y) on the screen via Accessibility or Shizuku."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("x", "Horizontal coordinate in pixels"),
        ToolParameter("y", "Vertical coordinate in pixels")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val x = args["x"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'x' missing.")
        val y = args["y"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'y' missing.")
        val ctrl = router.activeController() ?: return ToolResult(false, "Koi screen backend active nahi hai.")
        val (ok, msg) = ctrl.tap(x, y)
        return ToolResult(ok, msg)
    }
}

class SwipeScreenTool(private val router: ScreenControllerRouter) : LyraTool {
    override val name = "swipe_screen"
    override val description = "Swipe from (x1, y1) to (x2, y2) on the screen."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("x1", "Start X"),
        ToolParameter("y1", "Start Y"),
        ToolParameter("x2", "End X"),
        ToolParameter("y2", "End Y")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val x1 = args["x1"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'x1' missing.")
        val y1 = args["y1"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'y1' missing.")
        val x2 = args["x2"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'x2' missing.")
        val y2 = args["y2"]?.toFloatOrNull() ?: return ToolResult(false, "Valid 'y2' missing.")
        val ctrl = router.activeController() ?: return ToolResult(false, "Koi screen backend active nahi hai.")
        val (ok, msg) = ctrl.swipe(x1, y1, x2, y2)
        return ToolResult(ok, msg)
    }
}

class ScrollScreenTool(private val router: ScreenControllerRouter) : LyraTool {
    override val name = "scroll_screen"
    override val description = "Scroll the current screen: up, down, left, or right."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("direction", "One of: up, down, left, right")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val dir = args["direction"]?.trim().orEmpty().ifBlank { "down" }
        val ctrl = router.activeController() ?: return ToolResult(false, "Koi screen backend active nahi hai.")
        val (ok, msg) = ctrl.scroll(dir)
        return ToolResult(ok, msg)
    }
}

class TypeTextTool(
    private val router: ScreenControllerRouter,
    private val prefsRepo: PreferencesRepository
) : LyraTool {
    override val name = "type_text"
    override val description = "Type text into the focused editable field (realistic char-by-char typing in allowlisted editor/coding apps; instant elsewhere)."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("text", "Text to type")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val text = args["text"].orEmpty()
        if (text.isEmpty()) return ToolResult(false, "Text khaali hai.")
        val ctrl = router.activeController() ?: return ToolResult(false, "Koi screen backend active nahi hai.")
        val prefs = prefsRepo.getSnapshot()
        val pkg = ctrl.currentPackage()
        val inAllowlist = pkg.isNotBlank() && prefs.typingPackageSet().contains(pkg)
        val isCodingApp = pkg in setOf("com.termux", "com.foxdebug.acode")
        val useRealistic = prefs.realisticTypingEnabled && inAllowlist && (!isCodingApp || prefs.realisticTypingForCoding)
        val (ok, msg) = ctrl.typeText(text, realistic = useRealistic, speed = prefs.typingSpeed)
        if (ok && pkg.isNotBlank()) {
            prefsRepo.approveTypingForPackage(pkg)
        }
        return ToolResult(ok, msg)
    }
}

class PressKeyTool(private val router: ScreenControllerRouter) : LyraTool {
    override val name = "press_key"
    override val description = "Press a navigation/system key: back, home, recents, notifications, enter."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("key", "One of: back, home, recents, notifications, enter")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val key = args["key"]?.trim().orEmpty()
        if (key.isEmpty()) return ToolResult(false, "Key name missing.")
        val ctrl = router.activeController() ?: return ToolResult(false, "Koi screen backend active nahi hai.")
        val (ok, msg) = ctrl.pressKey(key)
        return ToolResult(ok, msg)
    }
}

class AgenticTaskTool(
    private val agenticRunner: AgenticRunner
) : LyraTool {
    override val name = "run_agentic_task"
    override val description = "Run a multi-app screen automation task step by step with SafetyGate approval and floating STOP overlay."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("goal", "Multi-app task goal")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val goal = args["goal"]?.trim().orEmpty()
        if (goal.isEmpty()) return ToolResult(false, "Goal missing hai.")
        agenticRunner.start(goal)
        return ToolResult(true, "Agentic mode started for: $goal")
    }
}
