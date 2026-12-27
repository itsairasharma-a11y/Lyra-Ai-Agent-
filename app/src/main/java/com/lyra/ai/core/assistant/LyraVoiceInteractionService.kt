package com.lyra.ai.core.assistant

import android.service.voice.VoiceInteractionService

/**
 * Enables LYRA to qualify as a valid Android Default Digital Assistant (ROLE_ASSISTANT).
 * Session invocations are routed through LyraVoiceInteractionSessionService.
 */
class LyraVoiceInteractionService : VoiceInteractionService()
