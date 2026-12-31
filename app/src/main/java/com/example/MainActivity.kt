package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyra.ai.LyraApplication
import com.lyra.ai.core.update.UpdateNotificationHelper
import com.lyra.ai.core.voice.LyraLiveService
import com.lyra.ai.ui.LyraAppRoot
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val openUpdateSheetSignal = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        val container = (application as LyraApplication).container
        setContent {
            val updateSheetTrigger by openUpdateSheetSignal.collectAsStateWithLifecycle()
            LyraAppRoot(
                container = container,
                openUpdateSheetTrigger = updateSheetTrigger
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATE_SHEET, false)) {
            openUpdateSheetSignal.value += 1
            intent.removeExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATE_SHEET)
        }
        if (intent.action == Intent.ACTION_ASSIST) {
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                runCatching {
                    LyraLiveService.sendAction(this, LyraLiveService.ACTION_START)
                }
            }
        }
    }
}
