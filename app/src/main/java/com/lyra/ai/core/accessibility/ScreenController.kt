package com.lyra.ai.core.accessibility

import android.util.Base64
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.ScreenBackend
import com.lyra.ai.core.data.TypingSpeed
import com.lyra.ai.core.shizuku.ShizukuBridge

data class ScreenSnapshot(
    val packageName: String,
    val textSummary: String,
    val backendUsed: String,
    val note: String = ""
)

interface ScreenController {
    val backendName: String
    fun isAvailable(): Boolean
    fun currentPackage(): String
    suspend fun readScreen(): ScreenSnapshot
    suspend fun tap(x: Float, y: Float): Pair<Boolean, String>
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 350L): Pair<Boolean, String>
    suspend fun scroll(direction: String): Pair<Boolean, String>
    suspend fun typeText(
        text: String,
        realistic: Boolean,
        speed: TypingSpeed,
        onProgress: ((String) -> Unit)? = null
    ): Pair<Boolean, String>
    suspend fun pressKey(key: String): Pair<Boolean, String>
    suspend fun takeScreenshotJpeg(): ByteArray?
    fun cancelActiveAction()
}

class AccessibilityScreenController : ScreenController {
    override val backendName = "Accessibility"

    private fun svc(): LyraAccessibilityService? = LyraAccessibilityService.instance.value

    override fun isAvailable(): Boolean = svc() != null

    override fun currentPackage(): String = svc()?.currentPackageName().orEmpty()

    override suspend fun readScreen(): ScreenSnapshot {
        val service = svc() ?: return ScreenSnapshot("", "", backendName, "Accessibility service chalu nahi hai.")
        return service.readScreenTree()
    }

    override suspend fun tap(x: Float, y: Float): Pair<Boolean, String> {
        val service = svc() ?: return false to "Accessibility service off hai."
        return service.tap(x, y)
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Pair<Boolean, String> {
        val service = svc() ?: return false to "Accessibility service off hai."
        return service.swipe(x1, y1, x2, y2, durationMs)
    }

    override suspend fun scroll(direction: String): Pair<Boolean, String> {
        val service = svc() ?: return false to "Accessibility service off hai."
        return service.scroll(direction)
    }

    override suspend fun typeText(
        text: String,
        realistic: Boolean,
        speed: TypingSpeed,
        onProgress: ((String) -> Unit)?
    ): Pair<Boolean, String> {
        val service = svc() ?: return false to "Accessibility service off hai."
        return service.typeText(text, realistic, speed, onProgress)
    }

    override suspend fun pressKey(key: String): Pair<Boolean, String> {
        val service = svc() ?: return false to "Accessibility service off hai."
        return service.pressGlobalAction(key)
    }

    override suspend fun takeScreenshotJpeg(): ByteArray? = svc()?.takeScreenshotJpeg()

    override fun cancelActiveAction() {
        svc()?.cancelActiveAction()
    }
}

class ShizukuScreenController(
    private val shizukuBridge: ShizukuBridge
) : ScreenController {
    override val backendName = "Shizuku"

    override fun isAvailable(): Boolean = shizukuBridge.isRunning() && shizukuBridge.hasPermission()

    override fun currentPackage(): String = ""

    override suspend fun readScreen(): ScreenSnapshot = ScreenSnapshot(
        packageName = "",
        textSummary = "",
        backendUsed = backendName,
        note = "Shizuku backend me node-tree text nahi milta; screenshot vision fallback use hoga."
    )

    override suspend fun tap(x: Float, y: Float): Pair<Boolean, String> =
        shizukuBridge.runScreenCommand("input tap ${x.toInt()} ${y.toInt()}")

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Pair<Boolean, String> =
        shizukuBridge.runScreenCommand(
            "input swipe ${x1.toInt()} ${y1.toInt()} ${x2.toInt()} ${y2.toInt()} ${durationMs.coerceIn(80L, 2000L)}"
        )

    override suspend fun scroll(direction: String): Pair<Boolean, String> {
        return when (direction.lowercase().trim()) {
            "up" -> swipe(540f, 650f, 540f, 1650f, 320L)
            "left" -> swipe(860f, 1100f, 220f, 1100f, 300L)
            "right" -> swipe(220f, 1100f, 860f, 1100f, 300L)
            else -> swipe(540f, 1650f, 540f, 650f, 320L)
        }
    }

    override suspend fun typeText(
        text: String,
        realistic: Boolean,
        speed: TypingSpeed,
        onProgress: ((String) -> Unit)?
    ): Pair<Boolean, String> {
        // Encode spaces as %s per Android `input text` spec; strip dangerous shell chars
        val safe = text
            .replace(Regex("[;&|`$\\r\\n]"), " ")
            .replace(" ", "%s")
            .take(240)
        return shizukuBridge.runScreenCommand("input text $safe")
    }

    override suspend fun pressKey(key: String): Pair<Boolean, String> {
        val keyCode = when (key.lowercase().trim()) {
            "back" -> 4
            "home" -> 3
            "recents" -> 187
            "enter" -> 66
            "delete", "backspace" -> 67
            else -> return false to "Unsupported Shizuku key: $key"
        }
        return shizukuBridge.runScreenCommand("input keyevent $keyCode")
    }

    override suspend fun takeScreenshotJpeg(): ByteArray? {
        val (ok, b64) = shizukuBridge.runScreenCommand("screencap -p | base64 -w 0")
        if (!ok || b64.isBlank()) return null
        return runCatching { Base64.decode(b64.trim(), Base64.DEFAULT) }.getOrNull()
    }

    override fun cancelActiveAction() {
        // Individual shell invocations complete quickly; TaskDispatcher cancels subsequent steps.
    }
}

class ScreenControllerRouter(
    private val prefsRepo: PreferencesRepository,
    shizukuBridge: ShizukuBridge
) {
    val accessibility = AccessibilityScreenController()
    val shizuku = ShizukuScreenController(shizukuBridge)

    suspend fun activeController(): ScreenController? {
        val pref = prefsRepo.getSnapshot().screenBackend
        return when (pref) {
            ScreenBackend.ACCESSIBILITY -> accessibility.takeIf { it.isAvailable() }
            ScreenBackend.SHIZUKU -> shizuku.takeIf { it.isAvailable() }
            ScreenBackend.AUTO -> when {
                accessibility.isAvailable() -> accessibility
                shizuku.isAvailable() -> shizuku
                else -> null
            }
        }
    }

    fun cancelActiveAction() {
        accessibility.cancelActiveAction()
        shizuku.cancelActiveAction()
    }
}
