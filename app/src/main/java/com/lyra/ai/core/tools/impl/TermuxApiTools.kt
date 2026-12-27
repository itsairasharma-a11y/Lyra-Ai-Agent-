package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

/**
 * Termux:API tools (category TERMUX) with SAFE and SENSITIVE split as specified in Part 0.
 */
class SimpleTermuxApiTool(
    private val bridge: TermuxBridge,
    override val name: String,
    override val description: String,
    override val risk: RiskLevel,
    override val parameters: List<ToolParameter> = emptyList(),
    private val commandBuilder: (Map<String, String>) -> String?
) : LyraTool {
    override val category = ToolCategory.TERMUX
    override val mode = ExecutionMode.BACKGROUND

    override fun previewAction(args: Map<String, String>): String {
        val cmd = commandBuilder(args) ?: name
        return "Termux:API\n$cmd"
    }

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val cmd = commandBuilder(args) ?: return ToolResult(false, "Required arguments missing for $name.")
        val res = bridge.run(cmd)
        return if (res.ok) {
            ToolResult(true, res.stdout.trim().take(180).ifBlank { "$name done" }, res.stdout)
        } else {
            ToolResult(false, res.message.ifBlank { res.stderr.take(200).ifBlank { "$name failed (exit ${res.exitCode})" } })
        }
    }
}

private fun shQuote(raw: String): String = "'" + raw.replace("'", "'\\''") + "'"

fun buildTermuxApiTools(bridge: TermuxBridge): List<LyraTool> = listOf(
    // SAFE read-only / local device utilities
    SimpleTermuxApiTool(bridge, "termux_battery_status", "Read detailed battery JSON from Termux:API.", RiskLevel.SAFE) {
        "termux-battery-status"
    },
    SimpleTermuxApiTool(bridge, "termux_location", "Get device location via Termux:API.", RiskLevel.SAFE) {
        "termux-location -p network"
    },
    SimpleTermuxApiTool(bridge, "termux_wifi_info", "Get Wi-Fi connection info via Termux:API.", RiskLevel.SAFE) {
        "termux-wifi-connectioninfo"
    },
    SimpleTermuxApiTool(bridge, "termux_clipboard_get", "Read clipboard text via Termux:API.", RiskLevel.SAFE) {
        "termux-clipboard-get"
    },
    SimpleTermuxApiTool(bridge, "termux_contact_list", "List contacts via Termux:API.", RiskLevel.SAFE) {
        "termux-contact-list"
    },
    SimpleTermuxApiTool(bridge, "termux_call_log", "Read recent call log via Termux:API.", RiskLevel.SAFE,
        parameters = listOf(ToolParameter("limit", "Number of entries", required = false))
    ) { args ->
        val limit = args["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 10
        "termux-call-log -l $limit"
    },
    SimpleTermuxApiTool(bridge, "termux_volume", "Read or set device volume via Termux:API.", RiskLevel.SAFE,
        parameters = listOf(
            ToolParameter("stream", "music, alarm, ring, call", required = false),
            ToolParameter("level", "Volume integer", required = false)
        )
    ) { args ->
        val stream = args["stream"]?.trim()?.lowercase()?.takeIf { it in setOf("music", "alarm", "ring", "call", "system", "notification") }
        val level = args["level"]?.toIntOrNull()?.coerceIn(0, 15)
        if (stream != null && level != null) "termux-volume $stream $level" else "termux-volume"
    },
    SimpleTermuxApiTool(bridge, "termux_torch", "Turn flashlight on/off via Termux:API.", RiskLevel.SAFE,
        parameters = listOf(ToolParameter("state", "on or off"))
    ) { args ->
        val st = if (args["state"]?.trim()?.lowercase() in setOf("on", "true", "1")) "on" else "off"
        "termux-torch $st"
    },
    SimpleTermuxApiTool(bridge, "termux_vibrate", "Vibrate phone via Termux:API.", RiskLevel.SAFE,
        parameters = listOf(ToolParameter("ms", "Duration in milliseconds", required = false))
    ) { args ->
        val ms = args["ms"]?.toIntOrNull()?.coerceIn(50, 3000) ?: 350
        "termux-vibrate -d $ms"
    },
    SimpleTermuxApiTool(bridge, "termux_notification", "Post a notification via Termux:API.", RiskLevel.SAFE,
        parameters = listOf(ToolParameter("title", "Title"), ToolParameter("content", "Body text"))
    ) { args ->
        val title = args["title"]?.trim().orEmpty()
        val content = args["content"]?.trim().orEmpty()
        if (content.isEmpty()) null
        else "termux-notification --title ${shQuote(title.ifBlank { "LYRA" })} --content ${shQuote(content)}"
    },

    // SENSITIVE — always gated by SafetyGate
    SimpleTermuxApiTool(bridge, "termux_sms_send", "Send SMS using Termux:API (requires approval).", RiskLevel.SENSITIVE,
        parameters = listOf(ToolParameter("number", "Phone number"), ToolParameter("text", "Message text"))
    ) { args ->
        val num = args["number"]?.filter { it.isDigit() || it == '+' }.orEmpty()
        val text = args["text"]?.trim().orEmpty()
        if (num.isEmpty() || text.isEmpty()) null
        else "termux-sms-send -n $num ${shQuote(text)}"
    },
    SimpleTermuxApiTool(bridge, "termux_telephony_call", "Place a call using Termux:API (requires approval).", RiskLevel.SENSITIVE,
        parameters = listOf(ToolParameter("number", "Phone number"))
    ) { args ->
        val num = args["number"]?.filter { it.isDigit() || it == '+' }.orEmpty()
        if (num.isEmpty()) null else "termux-telephony-call $num"
    },
    SimpleTermuxApiTool(bridge, "termux_clipboard_set", "Overwrite clipboard text via Termux:API (requires approval).", RiskLevel.SENSITIVE,
        parameters = listOf(ToolParameter("text", "Clipboard text"))
    ) { args ->
        val text = args["text"] ?: return@SimpleTermuxApiTool null
        "termux-clipboard-set ${shQuote(text)}"
    },
    SimpleTermuxApiTool(bridge, "termux_camera_photo", "Capture a timestamped camera photo inside ~/lyra-workspace/captures/ via Termux:API (requires approval).", RiskLevel.SENSITIVE,
        parameters = listOf(ToolParameter("cameraId", "0 rear, 1 front", required = false))
    ) { args ->
        val camId = if (args["cameraId"]?.trim() == "1") "1" else "0"
        val ts = System.currentTimeMillis()
        "mkdir -p ~/lyra-workspace/captures && termux-camera-photo -c $camId ~/lyra-workspace/captures/lyra_$ts.jpg && echo ~/lyra-workspace/captures/lyra_$ts.jpg"
    }
)
