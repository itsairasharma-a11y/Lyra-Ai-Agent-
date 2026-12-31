package com.lyra.ai.core.tools.impl

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lyra.ai.core.accessibility.ScreenControllerRouter
import com.lyra.ai.core.data.JournalStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.TypingSpeed
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

enum class ExternalAiApp(
    val id: String,
    val label: String,
    val tagline: String,
    val packages: List<String>,
    val webUrl: String
) {
    CHATGPT(
        id = "chatgpt",
        label = "ChatGPT",
        tagline = "OpenAI app ya chatgpt.com par prompt bhejo",
        packages = listOf("com.openai.chatgpt"),
        webUrl = "https://chatgpt.com/"
    ),
    GEMINI(
        id = "gemini",
        label = "Gemini",
        tagline = "Official Google Gemini app ya web par handoff",
        packages = listOf("com.google.android.apps.bard", "com.google.android.googlequicksearchbox"),
        webUrl = "https://gemini.google.com/"
    ),
    FLOW_AI(
        id = "flow_ai",
        label = "Flow AI",
        tagline = "Cinematic AI video prompt builder & Flow launch",
        packages = listOf("com.google.android.apps.labs.flow", "com.google.labs.flow"),
        webUrl = "https://labs.google/fx/tools/flow"
    )
}

data class ExternalAiLaunchOutcome(
    val ok: Boolean,
    val usedApp: Boolean,
    val usedWebFallback: Boolean,
    val copiedToClipboard: Boolean,
    val message: String
)

object ExternalAiLauncher {

    fun installedPackage(context: Context, app: ExternalAiApp): String? {
        val pm = context.packageManager
        for (pkg in app.packages) {
            val found = runCatching {
                pm.getLaunchIntentForPackage(pkg) != null
            }.getOrDefault(false)
            if (found) return pkg
        }
        return null
    }

    fun isInstalled(context: Context, app: ExternalAiApp): Boolean =
        installedPackage(context, app) != null

    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        if (text.isBlank()) return false
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    fun buildFlowPrompt(
        subject: String,
        style: String = "cinematic",
        camera: String = "smooth tracking shot",
        lighting: String = "golden hour volumetric lighting",
        aspectRatio: String = "16:9"
    ): String {
        val cleanSubject = subject.trim().ifBlank { "A futuristic neon city street in gentle rain" }
        val cleanStyle = style.trim().ifBlank { "cinematic" }
        val cleanCamera = camera.trim().ifBlank { "smooth tracking shot" }
        val cleanLight = lighting.trim().ifBlank { "golden hour volumetric lighting" }
        val cleanAspect = aspectRatio.trim().ifBlank { "16:9" }
        return buildString {
            append(cleanSubject)
            append(". Style: $cleanStyle, ultra-detailed, natural physics, fluid motion.")
            append(" Camera: $cleanCamera, shallow depth of field.")
            append(" Lighting: $cleanLight, rich contrast and color grading.")
            append(" Aspect ratio: $cleanAspect. No watermarks, no text overlays, no distortion.")
        }
    }

    fun launchWithPrompt(
        context: Context,
        app: ExternalAiApp,
        prompt: String
    ): ExternalAiLaunchOutcome {
        val cleanPrompt = prompt.trim()
        val copied = if (cleanPrompt.isNotBlank()) {
            copyToClipboard(context, "${app.label} Prompt", cleanPrompt)
        } else {
            false
        }

        val installedPkg = installedPackage(context, app)
        if (installedPkg != null) {
            // 1. Prefer targeted ACTION_SEND when prompt text is provided
            if (cleanPrompt.isNotBlank()) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, cleanPrompt)
                    setPackage(installedPkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val sent = runCatching {
                    if (sendIntent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(sendIntent)
                        true
                    } else false
                }.getOrDefault(false)
                if (sent) {
                    return ExternalAiLaunchOutcome(
                        ok = true,
                        usedApp = true,
                        usedWebFallback = false,
                        copiedToClipboard = copied,
                        message = "${app.label} app me prompt share kar diya!" +
                            if (copied) " (Clipboard backup ready)" else ""
                    )
                }
            }

            // 2. Fallback to launching the installed app directly (prompt already in clipboard)
            val launched = runCatching {
                val launch = context.packageManager.getLaunchIntentForPackage(installedPkg)
                    ?: return@runCatching false
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                true
            }.getOrDefault(false)
            if (launched) {
                return ExternalAiLaunchOutcome(
                    ok = true,
                    usedApp = true,
                    usedWebFallback = false,
                    copiedToClipboard = copied,
                    message = "${app.label} open ho gaya!" +
                        if (copied) " Prompt clipboard par copied hai — paste kar do." else ""
                )
            }
        }

        // 3. Official web fallback
        val webOk = runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(app.webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)

        return if (webOk) {
            ExternalAiLaunchOutcome(
                ok = true,
                usedApp = false,
                usedWebFallback = true,
                copiedToClipboard = copied,
                message = "${app.label} app installed nahi mila — official web open kar diya!" +
                    if (copied) " Prompt clipboard par copied hai." else ""
            )
        } else {
            ExternalAiLaunchOutcome(
                ok = false,
                usedApp = false,
                usedWebFallback = false,
                copiedToClipboard = copied,
                message = "${app.label} open nahi ho paya." +
                    if (copied) " Prompt clipboard par safe hai." else ""
            )
        }
    }
    fun cleanTargetPrompt(rawPrompt: String, app: ExternalAiApp): String {
        val cleaned = rawPrompt.trim()
            .replace(Regex("""(?i)^(?:(?:hey|ok|hi)\s+)?lyra[,\s]+"""), "")
            .replace(Regex("""(?i)^(?:tum|please|zara)[,\s]+"""), "")
            .replace(Regex("""(?i)\b(?:please|zara)\b"""), " ")
            .replace(Regex("""(?i)\b(chatgpt|chat\s*gpt|gemini(\s+app)?|flow(\s+ai)?)\s*(me|mein|par|pe|se|ko|app)?\b"""), " ")
            .replace(Regex("""(?i)\b(in|on|via|using|use|ask|open)\s+(chatgpt|chat\s*gpt|gemini(\s+app)?|flow(\s+ai)?)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', ':', '-', '.')
        return cleaned.ifBlank { rawPrompt.trim() }
    }

    suspend fun launchAndAutomate(
        context: Context,
        app: ExternalAiApp,
        rawPrompt: String,
        screenRouter: ScreenControllerRouter?
    ): ExternalAiLaunchOutcome {
        val cleanPrompt = cleanTargetPrompt(rawPrompt, app)
        val outcome = launchWithPrompt(context, app, cleanPrompt)
        if (!outcome.ok || cleanPrompt.isBlank() || screenRouter == null) return outcome

        val ctrl = screenRouter.activeController() ?: return outcome
        delay(1300L)
        val snap = ctrl.readScreen()
        val targetOpen = app.packages.any { snap.packageName.equals(it, ignoreCase = true) } ||
            snap.packageName.contains("chrome", ignoreCase = true) ||
            snap.packageName.contains("browser", ignoreCase = true)
        if (!targetOpen) return outcome

        val summaryLower = snap.textSummary.lowercase()
        val hasInputField = summaryLower.contains("[input]")
        val promptAlreadyVisible = summaryLower.contains(cleanPrompt.take(18).lowercase())

        if (hasInputField && !promptAlreadyVisible) {
            ctrl.typeText(cleanPrompt, realistic = false, speed = TypingSpeed.FAST)
            delay(450L)
        }
        val afterTypeSnap = ctrl.readScreen()
        val sendCoords = findActionButtonCoords(
            afterTypeSnap.textSummary,
            listOf("send", "submit", "ask", "generate", "create", "arrow", "bhejo")
        )
        return if (sendCoords != null) {
            ctrl.tap(sendCoords.first, sendCoords.second)
            outcome.copy(
                message = "${app.label} me prompt auto-type karke Send tap kar diya!"
            )
        } else {
            outcome
        }
    }

    private fun findActionButtonCoords(screenSummary: String, keywords: List<String>): Pair<Float, Float>? {
        val lineRegex = Regex("""\[tap\]\s*(.+?)\s*@\((\d+),(\d+)\)""")
        for (line in screenSummary.lines()) {
            val match = lineRegex.find(line) ?: continue
            val label = match.groupValues[1].lowercase()
            if (keywords.any { label.contains(it) }) {
                val x = match.groupValues[2].toFloatOrNull() ?: continue
                val y = match.groupValues[3].toFloatOrNull() ?: continue
                if (x > 0f && y > 0f) return x to y
            }
        }
        return null
    }
}

class AskChatGptTool(
    private val screenRouter: ScreenControllerRouter? = null
) : LyraTool {
    override val name = "ask_chatgpt"
    override val description = "Send a prompt to the ChatGPT app (clipboard backup + app share + chatgpt.com fallback, with auto-type & send when Accessibility is active)."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("prompt", "Prompt or question to send to ChatGPT", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val prompt = args["prompt"].orEmpty().trim()
        val outcome = ExternalAiLauncher.launchAndAutomate(context, ExternalAiApp.CHATGPT, prompt, screenRouter)
        return ToolResult(ok = outcome.ok, summary = outcome.message, output = outcome.message)
    }
}

class AskGeminiAppTool(
    private val screenRouter: ScreenControllerRouter? = null
) : LyraTool {
    override val name = "ask_gemini_app"
    override val description = "Send a prompt to the official Google Gemini app (clipboard backup + app share + gemini.google.com fallback)."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("prompt", "Prompt or question to send to Gemini app", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val prompt = args["prompt"].orEmpty().trim()
        val outcome = ExternalAiLauncher.launchAndAutomate(context, ExternalAiApp.GEMINI, prompt, screenRouter)
        return ToolResult(ok = outcome.ok, summary = outcome.message, output = outcome.message)
    }
}

class OpenFlowAiTool(
    private val screenRouter: ScreenControllerRouter? = null
) : LyraTool {
    override val name = "open_flow_ai"
    override val description = "Build a polished cinematic video prompt and open Google Flow AI app (with clipboard copy and official web fallback)."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("prompt", "Video scene idea or prompt for Flow AI", required = true),
        ToolParameter("style", "Optional style e.g. cinematic, anime, realistic, drone", required = false),
        ToolParameter("aspect_ratio", "Optional aspect ratio e.g. 16:9 or 9:16", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val raw = args["prompt"].orEmpty().trim()
        val style = args["style"].orEmpty().ifBlank { "cinematic" }
        val aspect = args["aspect_ratio"].orEmpty().ifBlank { "16:9" }
        val finalPrompt = if (raw.length > 140) raw else ExternalAiLauncher.buildFlowPrompt(
            subject = raw,
            style = style,
            aspectRatio = aspect
        )
        val outcome = ExternalAiLauncher.launchAndAutomate(context, ExternalAiApp.FLOW_AI, finalPrompt, screenRouter)
        return ToolResult(
            ok = outcome.ok,
            summary = outcome.message,
            output = "${outcome.message}\n\nFlow Prompt:\n$finalPrompt"
        )
    }
}

class CraftFlowPromptTool : LyraTool {
    override val name = "craft_flow_prompt"
    override val description = "Enhance a short idea into a detailed cinematic prompt for Flow AI video generation and copy it to the clipboard."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("subject", "Core scene or video idea", required = true),
        ToolParameter("style", "Visual style e.g. cinematic, anime, realistic, cyberpunk", required = false),
        ToolParameter("camera", "Camera motion e.g. drone pull back, smooth tracking shot", required = false),
        ToolParameter("lighting", "Lighting mood e.g. golden hour, neon rain, studio rim light", required = false),
        ToolParameter("aspect_ratio", "Aspect ratio e.g. 16:9, 9:16, 1:1", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val prompt = ExternalAiLauncher.buildFlowPrompt(
            subject = args["subject"].orEmpty(),
            style = args["style"].orEmpty(),
            camera = args["camera"].orEmpty(),
            lighting = args["lighting"].orEmpty(),
            aspectRatio = args["aspect_ratio"].orEmpty()
        )
        val copied = ExternalAiLauncher.copyToClipboard(context, "Flow AI Prompt", prompt)
        val note = if (copied) "Flow AI prompt ready aur clipboard par copy hai!" else "Flow AI prompt ready hai:"
        return ToolResult(ok = true, summary = note, output = "$note\n\n$prompt")
    }
}

class CheckExternalAiAppsTool : LyraTool {
    override val name = "check_external_ai_apps"
    override val description = "Check installation status of ChatGPT, Gemini, and Flow AI apps."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val lines = ExternalAiApp.entries.map { app ->
            val pkg = ExternalAiLauncher.installedPackage(context, app)
            if (pkg != null) "- ${app.label}: Installed ($pkg)"
            else "- ${app.label}: Web fallback ready (${app.webUrl})"
        }
        val text = "External AI Apps status:\n" + lines.joinToString("\n")
        return ToolResult(ok = true, summary = "External AI apps status check complete.", output = text)
    }
}

class TranslateRewriteTool(
    private val geminiClient: GeminiClient,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository
) : LyraTool {
    override val name = "translate_rewrite"
    override val description = "Translate text (Hindi/Hinglish/English) or rewrite in a specific tone (formal, friendly, short, professional)."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("text", "Text to translate or rewrite", required = true),
        ToolParameter("target_language", "Target language e.g. Hindi, Hinglish, English", required = false),
        ToolParameter("tone", "Tone e.g. formal, friendly, short, professional", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val input = args["text"].orEmpty().trim()
        if (input.isBlank()) return ToolResult(false, "Translate/rewrite ke liye text empty hai.")
        val key = apiKeyStore.getGeminiKey().orEmpty()
        if (key.isBlank()) return ToolResult(false, "Gemini API key missing hai.")
        val model = prefsRepo.getSnapshot().selectedModelId.ifBlank { GeminiClient.DEFAULT_MODEL }
        val lang = args["target_language"].orEmpty().ifBlank { "Hinglish" }
        val tone = args["tone"].orEmpty().ifBlank { "natural and clear" }

        val result = geminiClient.generateText(
            apiKey = key,
            modelId = model,
            systemInstruction = "You are a precise translator and message rewriter. Output ONLY the improved/translated text cleanly.",
            prompt = "Rewrite/translate into $lang with a $tone tone:\n\n$input",
            jsonMode = false
        )
        val out = result.getOrNull()?.trim().orEmpty()
        if (out.isBlank()) {
            return ToolResult(false, result.exceptionOrNull()?.message ?: "Rewrite fail hua.")
        }
        ExternalAiLauncher.copyToClipboard(context, "Rewritten Text", out)
        return ToolResult(ok = true, summary = "Text ready aur clipboard par copy kar diya.", output = out)
    }
}

class SummarizeNotesQuizTool(
    private val geminiClient: GeminiClient,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository,
    private val journalStore: JournalStore? = null
) : LyraTool {
    override val name = "summarize_notes_quiz"
    override val description = "Summarize notes/text or generate flashcards and a quick quiz (uses clipboard or latest journal entries if text is omitted)."
    override val category = ToolCategory.EXTERNAL_AI
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("text", "Text or notes to analyze (optional — uses clipboard or journal)", required = false),
        ToolParameter("mode", "summary, quiz, or flashcards", required = false)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val key = apiKeyStore.getGeminiKey().orEmpty()
        if (key.isBlank()) return ToolResult(false, "Gemini API key missing hai.")
        val mode = args["mode"].orEmpty().lowercase().ifBlank { "summary" }

        var source = args["text"].orEmpty().trim()
        if (source.isBlank()) {
            source = runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
            }.getOrDefault("")
        }
        val store = journalStore
        if (source.isBlank() && store != null) {
            source = runCatching {
                store.entriesFlow.first().take(5).joinToString("\n\n") { "${it.dateKey}: ${it.content}" }
            }.getOrDefault("")
        }
        if (source.isBlank()) {
            return ToolResult(false, "Summarize karne ke liye text do, clipboard me copy karo, ya journal entry save karo.")
        }

        val instruction = when (mode) {
            "quiz" -> "Create 5 clear multiple-choice or short Q&A quiz questions with answers from these notes."
            "flashcards" -> "Create 6 concise Q/A flashcards from these notes."
            else -> "Summarize these notes in clean, short bullet points highlighting key takeaways."
        }
        val model = prefsRepo.getSnapshot().selectedModelId.ifBlank { GeminiClient.DEFAULT_MODEL }
        val result = geminiClient.generateText(
            apiKey = key,
            modelId = model,
            systemInstruction = "Be crisp, well-structured, and easy to study from. Use Hinglish or match the note language.",
            prompt = "$instruction\n\nNotes:\n${source.take(6000)}",
            jsonMode = false
        )
        val out = result.getOrNull()?.trim().orEmpty()
        if (out.isBlank()) {
            return ToolResult(false, result.exceptionOrNull()?.message ?: "Analysis fail hua.")
        }
        return ToolResult(ok = true, summary = "$mode ready hai!", output = out)
    }
}
