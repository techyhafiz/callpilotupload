package com.callpilot.phone.ai.bridge

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Crisp Light-Theme floating instruction card shown at the top of Settings during guided
 * Developer Options + Wireless Debugging Auto-Setup. Never steals touch focus from Settings
 * underneath while keeping the "Cancel" pill interactive.
 */
@SuppressLint("StaticFieldLeak")
object BridgeGuideOverlay {
    private val mainHandler = Handler(Looper.getMainLooper())

    // Held strictly using applicationContext and cleared inside dismiss().
    @SuppressLint("StaticFieldLeak")
    private var rootView: LinearLayout? = null

    @SuppressLint("StaticFieldLeak")
    private var titleView: TextView? = null

    @SuppressLint("StaticFieldLeak")
    private var messageView: TextView? = null

    @SuppressLint("StaticFieldLeak")
    private var cancelButtonView: TextView? = null

    fun showOrUpdate(
        context: Context,
        title: String,
        message: String,
        onCancel: () -> Unit,
    ) {
        val appCtx = context.applicationContext
        mainHandler.post {
            if (!Settings.canDrawOverlays(appCtx)) return@post
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val existing = rootView
            if (existing != null && existing.isAttachedToWindow) {
                titleView?.text = title
                messageView?.text = message
                cancelButtonView?.setOnClickListener { onCancel() }
                return@post
            }

            if (existing != null) {
                runCatching { wm.removeViewImmediate(existing) }
                clearRefs()
            }

            val card = buildCardView(appCtx, title, message, onCancel)
            val widthPx = (appCtx.resources.displayMetrics.widthPixels - dp(appCtx, 32))
                .coerceAtLeast(dp(appCtx, 260))

            val params = WindowManager.LayoutParams(
                widthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(appCtx, 40)
            }

            runCatching {
                wm.addView(card, params)
                rootView = card
            }.onFailure {
                clearRefs()
            }
        }
    }

    fun dismiss(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            val view = rootView ?: return@post
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            runCatching {
                if (view.isAttachedToWindow) {
                    wm?.removeViewImmediate(view)
                }
            }
            clearRefs()
        }
    }

    private fun buildCardView(
        context: Context,
        title: String,
        message: String,
        onCancel: () -> Unit,
    ): LinearLayout {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(context, 10).toFloat()
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 20).toFloat()
                setColor(Color.parseColor("#FFFFFF"))
                setStroke(dp(context, 1), Color.parseColor("#CBD5E1"))
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val badge = TextView(context).apply {
            text = "CALLPILOT AUTO-SETUP"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#004349"))
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 99).toFloat()
                setColor(Color.parseColor("#E0F2F1"))
            }
        }

        val spacer = LinearLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val cancelBtn = TextView(context).apply {
            text = "Cancel"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#334155"))
            setPadding(dp(context, 12), dp(context, 5), dp(context, 12), dp(context, 5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(context, 99).toFloat()
                setColor(Color.parseColor("#F1F5F9"))
                setStroke(dp(context, 1), Color.parseColor("#CBD5E1"))
            }
            setOnClickListener { onCancel() }
        }
        cancelButtonView = cancelBtn

        headerRow.addView(badge)
        headerRow.addView(spacer)
        headerRow.addView(cancelBtn)

        val titleTv = TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(context, 8)
            }
        }
        titleView = titleTv

        val messageTv = TextView(context).apply {
            text = message
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#475569"))
            setLineSpacing(0f, 1.2f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(context, 4)
            }
        }
        messageView = messageTv

        container.addView(headerRow)
        container.addView(titleTv)
        container.addView(messageTv)
        return container
    }

    private fun clearRefs() {
        rootView = null
        titleView = null
        messageView = null
        cancelButtonView = null
    }

    private fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()
    }
}
