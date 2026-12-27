package com.lyra.ai.core.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.lyra.ai.core.voice.LyraLiveService

/**
 * Handles system assistant trigger sessions (e.g. power-button hold / corner swipe)
 * and launches LYRA Live Voice or opens the app cleanly.
 */
class LyraVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        LyraVoiceInteractionSession(this)
}

private class LyraVoiceInteractionSession(
    private val appContext: Context
) : VoiceInteractionSession(appContext) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            runCatching {
                LyraLiveService.sendAction(appContext, LyraLiveService.ACTION_START)
            }
        }
        val launch = Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_ASSIST
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { appContext.startActivity(launch) }
        hide()
    }
}
