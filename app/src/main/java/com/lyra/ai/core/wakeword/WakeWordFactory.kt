package com.lyra.ai.core.wakeword

import android.content.Context

object WakeWordFactory {
    fun create(context: Context): WakeWordEngine = SherpaWakeWordEngine(context)
}
