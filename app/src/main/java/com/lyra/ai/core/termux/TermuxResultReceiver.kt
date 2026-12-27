package com.lyra.ai.core.termux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives Termux RUN_COMMAND result bundles and forwards them to TermuxBridge
 * using the correlation ID passed inside the PendingIntent.
 */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val correlationId = intent.getStringExtra(TermuxBridge.EXTRA_CORRELATION_ID) ?: return
        val resultBundle = intent.getBundleExtra("result")
        val stdout = resultBundle?.getString("stdout")
            ?: intent.getStringExtra("stdout").orEmpty()
        val stderr = resultBundle?.getString("stderr")
            ?: intent.getStringExtra("stderr").orEmpty()
        val exitCode = when {
            resultBundle != null && resultBundle.containsKey("exitCode") -> resultBundle.getInt("exitCode", -1)
            intent.hasExtra("exitCode") -> intent.getIntExtra("exitCode", -1)
            else -> -1
        }
        val err = when {
            resultBundle != null && resultBundle.containsKey("err") -> resultBundle.getInt("err", 0)
            resultBundle != null && resultBundle.containsKey("errCode") -> resultBundle.getInt("errCode", 0)
            intent.hasExtra("err") -> intent.getIntExtra("err", 0)
            intent.hasExtra("errCode") -> intent.getIntExtra("errCode", 0)
            else -> 0
        }
        val errmsg = resultBundle?.getString("errmsg")
            ?: intent.getStringExtra("errmsg").orEmpty()

        TermuxBridge.deliverResult(
            correlationId = correlationId,
            stdout = stdout,
            stderr = stderr,
            exitCode = exitCode,
            err = err,
            errmsg = errmsg
        )
    }
}
