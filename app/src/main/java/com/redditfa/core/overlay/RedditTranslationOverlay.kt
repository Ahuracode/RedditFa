package com.redditfa.core.overlay

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button

/**
 * A floating, draggable overlay button used to trigger translation while Reddit
 * is in the foreground.
 *
 * The overlay is rendered with [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY]
 * so it can be displayed above the Reddit app without requiring the
 * SYSTEM_ALERT_WINDOW permission. It uses a plain Android [Button] (no Compose)
 * for lightweight rendering inside the accessibility service process.
 *
 * Responsibilities:
 *  - Show/hide based on whether Reddit is the foreground app.
 *  - Remember its screen position across sessions via [SharedPreferences].
 *  - Be dismissible by the user.
 *  - Notify a listener when the user taps it (to trigger a translation).
 */
class RedditTranslationOverlay(context: Context) {

    interface Callback {
        /** Invoked when the user taps the overlay button to request translation. */
        fun onTranslateRequested()
    }

    companion object {
        private const val PREFS_NAME = "reddit_translation_overlay"
        private const val KEY_X = "overlay_x"
        private const val KEY_Y = "overlay_y"
        private const val DEFAULT_X = 100
        private const val DEFAULT_Y = 100

        /** Label shown on the floating button. */
        const val BUTTON_LABEL: String = "ترجمه"
    }

    private val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val displayMetrics = context.resources.displayMetrics

    private val button: Button = Button(context).apply {
        text = BUTTON_LABEL
        setAllCaps(false)
        // Solid background so the pill stays visible over arbitrary app content.
        setBackgroundColor(BUTTON_BACKGROUND_COLOR)
        setTextColor(Color.WHITE)
        elevation = 6f
        setPadding(
            PADDING_DP.dp(context),
            PADDING_DP.dp(context) / 2,
            PADDING_DP.dp(context),
            PADDING_DP.dp(context) / 2,
        )
        // Click is handled in the touch listener so drags don't trigger it.
        setOnClickListener(null)
    }

    private val params: WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, DEFAULT_X)
            y = prefs.getInt(KEY_Y, DEFAULT_Y)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

    var callback: Callback? = null

    /** Track drag state to distinguish taps from drags. */
    private var isDragging = false

    /** Whether the overlay is currently attached to the window manager. */
    var isShowing: Boolean = false
        private set

    init {
        setupDragHandling()
    }

    /**
     * Attaches the overlay to the [WindowManager] if it is not already attached.
     */
    fun show() {
        if (isShowing) return
        try {
            windowManager.addView(button, params)
            isShowing = true
        } catch (e: Exception) {
            // Window may already be added or window manager not ready; ignore.
        }
    }

    /**
     * Removes the overlay from the [WindowManager] if it is currently attached.
     */
    fun hide() {
        if (!isShowing) return
        try {
            windowManager.removeView(button)
        } catch (e: Exception) {
            // View may already be detached; ignore.
        } finally {
            isShowing = false
        }
    }

    /**
     * Shows the overlay when Reddit is in the foreground and hides it otherwise.
     */
    fun setRedditForeground(redditInForeground: Boolean) {
        if (redditInForeground) show() else hide()
    }

    /**
     * Detaches the overlay and clears any callback reference. Call from the
     * accessibility service's [onDestroy][android.accessibilityservice.AccessibilityService.onDestroy].
     */
    fun destroy() {
        hide()
        callback = null
    }

    /**
     * Configures touch handling so the button can be dragged around the screen.
     * A tap (movement below the drag threshold) triggers [Callback.onTranslateRequested].
     */
    private fun setupDragHandling() {
        // Touch down coordinates and the layout position at drag start.
        var downRawX = 0f
        var downRawY = 0f
        var startLayoutX = 0
        var startLayoutY = 0

        button.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startLayoutX = params.x
                    startLayoutY = params.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    // Only treat as a drag once we exceed a small threshold.
                    if (!isDragging && (kotlin.math.abs(dx) > TOUCH_SLOP || kotlin.math.abs(dy) > TOUCH_SLOP)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        params.x = startLayoutX + dx
                        params.y = startLayoutY + dy
                        clampToScreen()
                        windowManager.updateViewLayout(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        // Drag finished; persist the new position.
                        prefs.edit()
                            .putInt(KEY_X, params.x)
                            .putInt(KEY_Y, params.y)
                            .apply()
                        isDragging = false
                    } else {
                        callback?.onTranslateRequested()
                    }
                    true
                }
                else -> false
            }
        }
    }

    /**
     * Clamps the overlay position so it remains fully on screen after a drag.
     */
    private fun clampToScreen() {
        val width = button.width
        val height = button.height
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels

        if (width > 0 && height > 0) {
            params.x = params.x.coerceIn(0, screenWidth - width)
            params.y = params.y.coerceIn(0, screenHeight - height)
        }
    }

    /** Simple dp-to-px conversion helper. */
    private fun Int.dp(context: Context): Int {
        return (this * context.resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val PADDING_DP = 14
        const val TOUCH_SLOP = 8

        /** Deep blue used as the button background. */
        const val BUTTON_BACKGROUND_COLOR: Int = 0xFF1565C0.toInt()
    }
}
