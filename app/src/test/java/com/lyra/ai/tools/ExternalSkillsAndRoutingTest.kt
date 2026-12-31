package com.lyra.ai.tools

import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.tools.TaskDispatcher
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.impl.ExternalAiLauncher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalSkillsAndRoutingTest {

    @Test
    fun buildFlowPromptIncludesStyleCameraLightingAndAspect() {
        val prompt = ExternalAiLauncher.buildFlowPrompt(
            subject = "Rainy Tokyo alley at night",
            style = "anime",
            camera = "drone pull back",
            lighting = "neon reflections",
            aspectRatio = "9:16"
        )
        assertTrue(prompt.contains("Rainy Tokyo alley at night"))
        assertTrue(prompt.contains("Style: anime"))
        assertTrue(prompt.contains("Camera: drone pull back"))
        assertTrue(prompt.contains("Lighting: neon reflections"))
        assertTrue(prompt.contains("Aspect ratio: 9:16"))
        assertTrue(prompt.contains("No watermarks"))
    }

    @Test
    fun buildFlowPromptUsesDefaultsWhenBlank() {
        val prompt = ExternalAiLauncher.buildFlowPrompt(
            subject = "   ",
            style = "",
            camera = "",
            lighting = "",
            aspectRatio = ""
        )
        assertTrue(prompt.contains("futuristic neon city"))
        assertTrue(prompt.contains("Style: cinematic"))
        assertTrue(prompt.contains("Aspect ratio: 16:9"))
    }

    @Test
    fun defaultEnabledCategoriesIncludeNewSkillPacks() {
        val defaults = UserPrefs.DEFAULT_ENABLED_CATEGORIES
        assertTrue(defaults.contains(ToolCategory.EXTERNAL_AI.name))
        assertTrue(defaults.contains(ToolCategory.PRODUCTIVITY.name))
        assertTrue(defaults.contains(ToolCategory.DEVICE_CONTROLS.name))
    }

    @Test
    fun taskDispatcherRoutesNewSkillsAndLeavesMediaPromptsAlone() {
        assertTrue(TaskDispatcher.looksLikeActionRequest("ask chatgpt to explain quantum computing"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("flow ai prompt cinematic mountain sunrise"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("aaj ka mausam batao Delhi"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("weather in Mumbai"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("add a todo buy milk"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("show my todo list"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("kharch likh 250 food"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("habit check in workout"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("good night"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("focus mode"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("translate hello friend to Hindi"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("quiz banao from my notes"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("navigate to India Gate"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("turn on flashlight"))

        // Informational questions stay in normal chat
        assertFalse(TaskDispatcher.looksLikeActionRequest("what is a todo list?"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("how does weather forecasting work?"))

        // Media generation prompts must NOT be hijacked by TaskDispatcher
        assertFalse(TaskDispatcher.looksLikeActionRequest("ek photo banao futuristic car ki"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("generate a cinematic video of ocean waves"))

        // Explicit external AI app requests MUST route to TaskDispatcher even if mentioning image/logo/video
        assertTrue(TaskDispatcher.looksLikeActionRequest("tum chatgpt me LYRA AI ka ak logo image banao"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("chatgpt par weather forecast dikhao"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("gemini app me solar eclipse image banao"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("flow ai me neon city video banao"))
    }

    @Test
    fun cleanTargetPrompt_stripsAppWrapperWords() {
        val cleaned = ExternalAiLauncher.cleanTargetPrompt(
            "tum chatgpt me LYRA AI ka ak logo image banao",
            com.lyra.ai.core.tools.impl.ExternalAiApp.CHATGPT
        )
        assertFalse(cleaned.contains("chatgpt", ignoreCase = true))
        assertTrue(cleaned.contains("LYRA AI", ignoreCase = true))
        assertTrue(cleaned.contains("logo image banao", ignoreCase = true))
    }
}
