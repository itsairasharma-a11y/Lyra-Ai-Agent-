package com.lyra.ai.core.agentic

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Compact floating overlay pill shown during Advanced Agentic Mode.
 * Displays elapsed time, current step, per-step countdown, and a working STOP button.
 * Falls back gracefully to the in-app banner when SYSTEM_ALERT_WINDOW is not granted.
 */
class AgenticOverlayController(
    private val context: Context
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: LinearLayout? = null
    private var titleText: TextView? = null
    private var detailText: TextView? = null
    private var approvalRow: LinearLayout? = null
    private var approvalPreviewText: TextView? = null
    private var approveBtn: Button? = null
    private var cancelBtn: Button? = null
    private var stopBtn: Button? = null

    fun canDrawOverlay(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun showOrUpdate(
        stepLabel: String,
        elapsedSec: Int,
        timeoutRemainingSec: Int,
        approvalPreview: String? = null,
        onApprove: (() -> Unit)? = null,
        onCancelApproval: (() -> Unit)? = null,
        onStop: () -> Unit
    ) {
        if (!canDrawOverlay()) {
            remove()
            return
        }
        val d = context.resources.displayMetrics.density
        if (rootView == null) {
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f * d
                setColor(Color.parseColor("#EE141B3B"))
                setStroke((1.5f * d).toInt(), Color.parseColor("#FF5AB0FF"))
            }
            val title = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            }
            val detail = TextView(context).apply {
                setTextColor(Color.parseColor("#FFC6D4FF"))
                textSize = 11.5f
                maxLines = 2
            }
            val col = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(title)
                addView(detail)
            }
            val stop = Button(context).apply {
                text = "STOP"
                setTextColor(Color.WHITE)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 14f * d
                    setColor(Color.parseColor("#FFFF4D6D"))
                }
                setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
                minHeight = (36 * d).toInt()
            }
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(col)
                addView(stop)
            }

            val previewTv = TextView(context).apply {
                setTextColor(Color.parseColor("#FFFFE082"))
                textSize = 11f
                setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
                maxLines = 3
            }
            val cancel = Button(context).apply {
                text = "Cancel"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 12f * d
                    setColor(Color.parseColor("#FF3A446E"))
                }
                layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f).apply {
                    marginEnd = (8 * d).toInt()
                }
            }
            val approve = Button(context).apply {
                text = "Approve"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    cornerRadius = 12f * d
                    setColor(Color.parseColor("#FF10B981"))
                }
                layoutParams = LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f)
            }
            val buttonsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(cancel)
                addView(approve)
            }
            val approvalBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                addView(previewTv)
                addView(buttonsRow)
            }

            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = bg
                setPadding((14 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
                addView(headerRow)
                addView(approvalBox)
            }
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (42 * d).toInt()
                horizontalMargin = 0.04f
            }
            runCatching {
                windowManager.addView(container, params)
                rootView = container
                titleText = title
                detailText = detail
                stopBtn = stop
                approvalRow = approvalBox
                approvalPreviewText = previewTv
                approveBtn = approve
                cancelBtn = cancel
            }
        }
        stopBtn?.setOnClickListener { onStop() }
        val isWaiting = !approvalPreview.isNullOrBlank()
        titleText?.text = if (isWaiting) {
            "Agentic · ${elapsedSec}s · Approval chahiye"
        } else {
            "Agentic · ${elapsedSec}s (timeout ${timeoutRemainingSec}s)"
        }
        detailText?.text = stepLabel
        if (isWaiting) {
            approvalPreviewText?.text = approvalPreview
            approveBtn?.setOnClickListener { onApprove?.invoke() }
            cancelBtn?.setOnClickListener { onCancelApproval?.invoke() }
            approvalRow?.visibility = View.VISIBLE
        } else {
            approvalRow?.visibility = View.GONE
        }
        rootView?.visibility = View.VISIBLE
    }

    fun remove() {
        val v = rootView ?: return
        runCatching { windowManager.removeView(v) }
        rootView = null
        titleText = null
        detailText = null
        approvalRow = null
        approvalPreviewText = null
        approveBtn = null
        cancelBtn = null
        stopBtn = null
    }
}
