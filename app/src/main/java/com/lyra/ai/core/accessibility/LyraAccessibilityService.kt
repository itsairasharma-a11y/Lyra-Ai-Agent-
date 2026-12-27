package com.lyra.ai.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.lyra.ai.core.data.TypingSpeed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.random.Random

/**
 * LYRA Accessibility Service:
 * - Reads on-screen node tree first (skips password fields completely!)
 * - Takes screenshot on API 30+ only when needed; respects secure screens (FLAG_SECURE).
 * - Dispatches tap, swipe, scroll gestures and realistic char-by-char typing.
 * - Cancels realistic typing immediately on STOP or any user touch interaction.
 */
class LyraAccessibilityService : AccessibilityService() {

    private val cancelRequested = AtomicBoolean(false)

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            cancelRequested.set(true)
        }
    }

    override fun onInterrupt() {
        cancelRequested.set(true)
    }

    override fun onDestroy() {
        if (_instance.value === this) {
            _instance.value = null
        }
        super.onDestroy()
    }

    fun cancelActiveAction() {
        cancelRequested.set(true)
    }

    fun currentPackageName(): String =
        rootInActiveWindow?.packageName?.toString().orEmpty()

    fun readScreenTree(): ScreenSnapshot {
        val root = rootInActiveWindow
            ?: return ScreenSnapshot(
                packageName = "",
                textSummary = "",
                backendUsed = "Accessibility",
                note = "Active screen node tree abhi available nahi hai."
            )
        val pkg = root.packageName?.toString().orEmpty()
        val lines = mutableListOf<String>()
        var sawPassword = false
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || lines.size >= MAX_NODES || depth > MAX_DEPTH) return
            if (node.isPassword) {
                sawPassword = true
                lines.add("[Password field hidden]")
                return
            }
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val clickable = node.isClickable
            val editable = node.isEditable
            if (text.isNotEmpty() || desc.isNotEmpty() || clickable || editable) {
                node.getBoundsInScreen(rect)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val label = when {
                    text.isNotEmpty() -> text.take(80)
                    desc.isNotEmpty() -> desc.take(80)
                    editable -> "TextField"
                    else -> "Button"
                }
                val tag = buildString {
                    if (editable) append("[input] ")
                    else if (clickable) append("[tap] ")
                }
                lines.add("$tag$label @($cx,$cy)")
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        val note = if (sawPassword) "Password field(s) safely skip kiye gaye." else ""
        return ScreenSnapshot(
            packageName = pkg,
            textSummary = lines.joinToString("\n"),
            backendUsed = "Accessibility",
            note = note
        )
    }

    suspend fun tap(x: Float, y: Float): Pair<Boolean, String> {
        cancelRequested.set(false)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return dispatchGestureAwait(gesture, "Tap @(${x.toInt()},${y.toInt()})")
    }

    suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 350L
    ): Pair<Boolean, String> {
        cancelRequested.set(false)
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 2000L)))
            .build()
        return dispatchGestureAwait(gesture, "Swipe (${x1.toInt()},${y1.toInt()}) -> (${x2.toInt()},${y2.toInt()})")
    }

    suspend fun scroll(direction: String): Pair<Boolean, String> {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val h = dm.heightPixels.toFloat()
        return when (direction.lowercase().trim()) {
            "up" -> swipe(cx, h * 0.30f, cx, h * 0.78f, 320L)
            "left" -> swipe(dm.widthPixels * 0.80f, h / 2f, dm.widthPixels * 0.20f, h / 2f, 300L)
            "right" -> swipe(dm.widthPixels * 0.20f, h / 2f, dm.widthPixels * 0.80f, h / 2f, 300L)
            else -> swipe(cx, h * 0.78f, cx, h * 0.30f, 320L)
        }
    }

    suspend fun typeText(
        text: String,
        realistic: Boolean,
        speed: TypingSpeed,
        onProgress: ((String) -> Unit)? = null
    ): Pair<Boolean, String> {
        cancelRequested.set(false)
        val root = rootInActiveWindow ?: return false to "Active window nahi mila."
        val target = findEditableNode(root) ?: return false to "Koi editable text field focus/screen par nahi mila."
        if (target.isPassword) {
            return false to "Security rule: Password field me auto-typing allowed nahi hai."
        }

        if (!realistic) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            return ok to if (ok) "Instant text entered (${text.length} chars)." else "Text set fail hua."
        }

        val currentBase = target.text?.toString().orEmpty()
        val sb = StringBuilder(currentBase)
        for (i in text.indices) {
            if (cancelRequested.get()) {
                return false to "Typing user touch ya STOP se beech me rok di gayi ($i/${text.length})."
            }
            val ch = text[i]
            sb.append(ch)
            val bundle = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, sb.toString())
            }
            val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
            if (!ok) {
                return false to "ACTION_SET_TEXT fail hua ($i/${text.length})."
            }
            if (i % 6 == 0 || i == text.lastIndex) {
                onProgress?.invoke("Typing ${i + 1}/${text.length}...")
            }
            val delayMs = when (ch) {
                '\n' -> Random.nextLong(speed.maxDelayMs, speed.maxDelayMs + 140L)
                ' ', '.', ',' -> Random.nextLong(speed.minDelayMs + 25L, speed.maxDelayMs + 70L)
                else -> Random.nextLong(speed.minDelayMs, speed.maxDelayMs.coerceAtLeast(speed.minDelayMs + 1L))
            }
            delay(delayMs)
        }
        return true to "Realistic typing complete (${text.length} chars, ${speed.label})."
    }

    fun pressGlobalAction(actionName: String): Pair<Boolean, String> {
        val code = when (actionName.lowercase().trim()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false to "Unsupported key: $actionName"
        }
        val ok = performGlobalAction(code)
        return ok to if (ok) "Key '$actionName' done." else "Key '$actionName' fail hua."
    }

    suspend fun takeScreenshotJpeg(): ByteArray? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext null
        val deferred = CompletableDeferred<ByteArray?>()
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val bytes = runCatching {
                            val hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            screenshot.hardwareBuffer.close()
                            if (hw == null) return@runCatching null
                            val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                            hw.recycle()
                            val maxDim = max(soft.width, soft.height)
                            val scaled = if (maxDim > 1024) {
                                val ratio = 1024f / maxDim.toFloat()
                                Bitmap.createScaledBitmap(
                                    soft,
                                    (soft.width * ratio).toInt().coerceAtLeast(1),
                                    (soft.height * ratio).toInt().coerceAtLeast(1),
                                    true
                                ).also { soft.recycle() }
                            } else soft
                            val out = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 72, out)
                            scaled.recycle()
                            out.toByteArray()
                        }.getOrNull()
                        deferred.complete(bytes)
                    }

                    override fun onFailure(errorCode: Int) {
                        // Secure screens (FLAG_SECURE) or OS restriction safely return null
                        deferred.complete(null)
                    }
                }
            )
        }.onFailure { deferred.complete(null) }
        withTimeoutOrNull(6_000L) { deferred.await() }
    }

    private fun findEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused
        fun dfs(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isEditable && node.isVisibleToUser) return node
            for (i in 0 until node.childCount) {
                val found = dfs(node.getChild(i))
                if (found != null) return found
            }
            return null
        }
        return dfs(root)
    }

    private suspend fun dispatchGestureAwait(
        gesture: GestureDescription,
        label: String
    ): Pair<Boolean, String> {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null
        )
        if (!dispatched) return false to "$label dispatch nahi hua."
        val ok = withTimeoutOrNull(4_000L) { deferred.await() } ?: false
        return ok to if (ok) "$label done." else "$label cancel ya timeout hua."
    }

    companion object {
        private const val MAX_NODES = 120
        private const val MAX_DEPTH = 14

        private val _instance = MutableStateFlow<LyraAccessibilityService?>(null)
        val instance: StateFlow<LyraAccessibilityService?> = _instance.asStateFlow()

        fun isConnected(): Boolean = _instance.value != null

        fun isEnabledInSettings(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val expected = "${context.packageName}/${LyraAccessibilityService::class.java.name}"
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
