package com.lyra.ai.core.voice

import android.content.Context
import android.graphics.BlurMaskFilter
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
 * Custom View rendering the 4-edge rainbow glow rounded rectangle around the screen at 30 fps.
 * Click-through when attached via TYPE_APPLICATION_OVERLAY.
 */
class RainbowGlowView(context: Context) : View(context) {

    private var voiceState: LiveVoiceState = LiveVoiceState.LISTENING
    private var amplitude: Float = 0f
    private var rotationAngle: Float = 0f
    private var animating = false

    private val density = context.resources.displayMetrics.density
    private val rainbowColors = intArrayOf(
        Color.parseColor("#FF4D6D"), // Red
        Color.parseColor("#FF9E00"), // Orange
        Color.parseColor("#FFD60A"), // Yellow
        Color.parseColor("#39D98A"), // Green
        Color.parseColor("#00E5FF"), // Cyan
        Color.parseColor("#3B9BFF"), // Blue
        Color.parseColor("#9B5DE5"), // Violet
        Color.parseColor("#FF4D6D")  // Wrap cleanly
    )

    private var sweepShader: SweepGradient? = null
    private val shaderMatrix = Matrix()
    private val rect = RectF()

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f * density
        maskFilter = BlurMaskFilter(14f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!animating) return
            if (!isShown) {
                postDelayed(this, FRAME_DELAY_MS)
                return
            }
            val speed = when (voiceState) {
                LiveVoiceState.THINKING -> 8.5f
                LiveVoiceState.SPEAKING -> 5.5f
                LiveVoiceState.LISTENING -> 2.4f
                else -> 0f
            }
            rotationAngle = (rotationAngle + speed) % 360f
            invalidate()
            postDelayed(this, FRAME_DELAY_MS) // capped at ~30 fps
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animating) {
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
            removeCallbacks(tickRunnable)
            post(tickRunnable)
        } else if (!shouldAnimate && animating) {
            animating = false
            removeCallbacks(tickRunnable)
            invalidate()
        } else if (shouldAnimate) {
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            sweepShader = SweepGradient(w / 2f, h / 2f, rainbowColors, null)
            corePaint.shader = sweepShader
            glowPaint.shader = sweepShader
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val shader = sweepShader ?: return
        if (!animating) return

        shaderMatrix.setRotate(rotationAngle, width / 2f, height / 2f)
        shader.setLocalMatrix(shaderMatrix)

        val pulseStroke = when (voiceState) {
            LiveVoiceState.SPEAKING -> (18f + amplitude * 14f) * density
            LiveVoiceState.THINKING -> 20f * density
            else -> 16f * density
        }
        val glowAlpha = when (voiceState) {
            LiveVoiceState.SPEAKING -> (185 + (amplitude * 70).toInt()).coerceAtMost(255)
            LiveVoiceState.THINKING -> 190
            else -> 150
        }

        glowPaint.strokeWidth = pulseStroke
        glowPaint.alpha = glowAlpha
        corePaint.strokeWidth = if (voiceState == LiveVoiceState.SPEAKING) (6f + amplitude * 3f) * density else 6f * density
        corePaint.alpha = if (voiceState == LiveVoiceState.SPEAKING) 255 else 220

        val inset = 3f * density
        val corner = 34f * density
        rect.set(inset, inset, width - inset, height - inset)

        canvas.drawRoundRect(rect, corner, corner, glowPaint)
        canvas.drawRoundRect(rect, corner, corner, corePaint)
    }

    override fun onDetachedFromWindow() {
        animating = false
        removeCallbacks(tickRunnable)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val FRAME_DELAY_MS = 33L // ~30 fps
    }
}

class RainbowGlowOverlayController(
    private val context: Context
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var glowView: RainbowGlowView? = null

    fun canDrawOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun update(state: LiveVoiceState, amplitude: Float, muted: Boolean) {
        val visible = !muted && state in setOf(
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
        view.updateState(state, amplitude)
    }

    fun remove() {
        val v = glowView ?: return
        runCatching { windowManager.removeView(v) }
        glowView = null
    }
}
