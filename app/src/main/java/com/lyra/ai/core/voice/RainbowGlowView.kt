package com.lyra.ai.core.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.WindowManager

enum class LiveVoiceState(val label: String) {
    IDLE("Ready"),
    CONNECTING("Connecting..."),
    LISTENING("Listening"),
    THINKING("Thinking"),
    SPEAKING("Speaking"),
    SLEEPING("Sleeping"),
    ERROR("Error")
}

/**
 * Hardware-accelerated custom View rendering the 4-edge rainbow glow rounded rectangle.
 * Uses layered semi-transparent strokes instead of software BlurMaskFilter to dramatically
 * cut CPU, RAM, and battery usage. Supports pause()/resume() for screen-off efficiency.
 */
class RainbowGlowView(context: Context) : View(context) {

    private var voiceState: LiveVoiceState = LiveVoiceState.LISTENING
    private var amplitude: Float = 0f
    private var rotationAngle: Float = 0f
    private var animating = false
    private var paused = false

    private val density = context.resources.displayMetrics.density
    private val rainbowColors = intArrayOf(
        Color.parseColor("#FF4D6D"),
        Color.parseColor("#FF9E00"),
        Color.parseColor("#FFD60A"),
        Color.parseColor("#39D98A"),
        Color.parseColor("#00E5FF"),
        Color.parseColor("#3B9BFF"),
        Color.parseColor("#9B5DE5"),
        Color.parseColor("#FF4D6D")
    )

    private var sweepShader: SweepGradient? = null
    private val shaderMatrix = Matrix()
    private val rect = RectF()

    private val outerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 28f * density
    }

    private val midHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f * density
    }

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!animating || paused) return
            if (!isShown) {
                postDelayed(this, FRAME_DELAY_IDLE_MS)
                return
            }
            val speed = when (voiceState) {
                LiveVoiceState.THINKING -> 8.0f
                LiveVoiceState.SPEAKING -> 5.2f
                LiveVoiceState.LISTENING -> 2.2f
                else -> 0f
            }
            rotationAngle = (rotationAngle + speed) % 360f
            invalidate()
            val delay = if (voiceState == LiveVoiceState.LISTENING) FRAME_DELAY_IDLE_MS else FRAME_DELAY_ACTIVE_MS
            postDelayed(this, delay)
        }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun setPaused(isPaused: Boolean) {
        if (paused == isPaused) return
        paused = isPaused
        if (paused) {
            removeCallbacks(tickRunnable)
        } else if (animating) {
            removeCallbacks(tickRunnable)
            post(tickRunnable)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating && !paused) {
            removeCallbacks(tickRunnable)
            post(tickRunnable)
        }
    }

    fun updateState(state: LiveVoiceState, amp: Float) {
        voiceState = state
        amplitude = amp.coerceIn(0f, 1f)
        val shouldAnimate = state in setOf(
            LiveVoiceState.LISTENING,
            LiveVoiceState.THINKING,
            LiveVoiceState.SPEAKING
        )
        if (shouldAnimate && !animating) {
            animating = true
            if (!paused) {
                removeCallbacks(tickRunnable)
                post(tickRunnable)
            }
        } else if (!shouldAnimate && animating) {
            animating = false
            removeCallbacks(tickRunnable)
            invalidate()
        } else if (shouldAnimate && !paused) {
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            sweepShader = SweepGradient(w / 2f, h / 2f, rainbowColors, null)
            outerHaloPaint.shader = sweepShader
            midHaloPaint.shader = sweepShader
            corePaint.shader = sweepShader
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val shader = sweepShader ?: return
        if (!animating || paused) return

        shaderMatrix.setRotate(rotationAngle, width / 2f, height / 2f)
        shader.setLocalMatrix(shaderMatrix)

        val energy = when (voiceState) {
            LiveVoiceState.SPEAKING -> amplitude
            LiveVoiceState.THINKING -> 0.45f
            else -> 0.15f
        }

        outerHaloPaint.strokeWidth = (22f + energy * 16f) * density
        outerHaloPaint.alpha = (42 + (energy * 36).toInt()).coerceAtMost(90)

        midHaloPaint.strokeWidth = (11f + energy * 8f) * density
        midHaloPaint.alpha = (95 + (energy * 70).toInt()).coerceAtMost(175)

        corePaint.strokeWidth = (4.5f + energy * 2.5f) * density
        corePaint.alpha = if (voiceState == LiveVoiceState.SPEAKING) 250 else 215

        val inset = 2.5f * density
        val corner = 34f * density
        rect.set(inset, inset, width - inset, height - inset)

        canvas.drawRoundRect(rect, corner, corner, outerHaloPaint)
        canvas.drawRoundRect(rect, corner, corner, midHaloPaint)
        canvas.drawRoundRect(rect, corner, corner, corePaint)
    }

    override fun onDetachedFromWindow() {
        animating = false
        removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val FRAME_DELAY_ACTIVE_MS = 33L // ~30 fps when speaking/thinking
        private const val FRAME_DELAY_IDLE_MS = 50L   // ~20 fps when gently listening
    }
}

class RainbowGlowOverlayController(
    private val context: Context
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var glowView: RainbowGlowView? = null
    private var screenPaused = false

    fun canDrawOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun setScreenPaused(paused: Boolean) {
        screenPaused = paused
        glowView?.setPaused(paused)
        if (paused) {
            remove()
        }
    }

    fun update(state: LiveVoiceState, amplitude: Float, muted: Boolean) {
        val visible = !screenPaused && !muted && state in setOf(
            LiveVoiceState.LISTENING,
            LiveVoiceState.THINKING,
            LiveVoiceState.SPEAKING
        )
        if (!visible || !canDrawOverlay()) {
            remove()
            return
        }

        val view = glowView ?: RainbowGlowView(context).also { created ->
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            runCatching {
                windowManager.addView(created, params)
                glowView = created
            }
        }
        view.setPaused(false)
        view.updateState(state, amplitude)
    }

    fun remove() {
        val v = glowView ?: return
        runCatching { windowManager.removeView(v) }
        glowView = null
    }
}
