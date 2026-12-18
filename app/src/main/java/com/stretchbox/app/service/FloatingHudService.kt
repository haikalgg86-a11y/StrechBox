package com.stretchbox.app.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.stretchbox.app.core.DisplayMetricsHelper
import com.stretchbox.app.core.PhysicalDisplayMetrics
import com.stretchbox.app.core.RatioPreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Optional floating mini-control (SYSTEM_ALERT_WINDOW) to trigger Freeform iPad View,
 * expand back to Fullscreen, or Reset to Native while inside a game.
 */
class FloatingHudService : Service() {

    private var windowManager: WindowManager? = null
    private var hudView: View? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        attachOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (hudView == null) {
            attachOverlay()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        hudView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        hudView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        windowManager = wm

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6121215"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#27272A"))
            }
        }

        val dragHandle = TextView(this).apply {
            text = "≡"
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(4), dp(2), dp(8), dp(2))
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 2 || abs(dy) > 2) {
                        params.x = startX + dx
                        params.y = startY + dy
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                else -> false
            }
        }

        val btnIpad = createPillButton("iPad", "#22C55E") { triggerFreeformIpad() }
        val btnFull = createPillButton("Full", "#F59E0B") { triggerFullscreenExpand() }
        val btnReset = createPillButton("Reset", "#EF4444") { triggerReset() }

        container.addView(dragHandle)
        container.addView(btnIpad)
        container.addView(btnFull)
        container.addView(btnReset)

        runCatching {
            wm.addView(container, params)
            hudView = container
        }.onFailure {
            stopSelf()
        }
    }

    private fun createPillButton(label: String, hexColor: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor(hexColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A1A1F"))
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.parseColor("#27272A"))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(4)
            }
            layoutParams = lp
            setOnClickListener { onClick() }
        }

    private fun triggerFreeformIpad() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app) ?: return@launch
            val profiles = app.profileRepository.profiles.first()
            val preset = profiles[pkg]?.ratioPreset ?: RatioPreset.RATIO_4_3
            val scale = profiles[pkg]?.scalePercent ?: 100
            val physical = app.physicalMetrics.value ?: PhysicalDisplayMetrics(1080, 2400, 420)
            val bounds = DisplayMetricsHelper.calculateLandscapeFreeformBounds(physical, preset, scale)

            app.shellExecutor.setResizableFlags(true)
            packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()?.let { cmp ->
                app.shellExecutor.launchFreeform(cmp)
            }
            val taskId = app.shellExecutor.findTaskId(pkg)
            if (taskId != null) {
                app.shellExecutor.resizeTask(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
        }
    }

    private fun triggerFullscreenExpand() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app) ?: return@launch
            val physical = app.physicalMetrics.value ?: PhysicalDisplayMetrics(1080, 2400, 420)
            val screenW = maxOf(physical.width, physical.height)
            val screenH = minOf(physical.width, physical.height)

            packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()?.let { cmp ->
                app.shellExecutor.launchFullscreen(cmp)
            }
            val taskId = app.shellExecutor.findTaskId(pkg)
            if (taskId != null) {
                app.shellExecutor.resizeTask(taskId, 0, 0, screenW, screenH)
            }
        }
    }

    private fun triggerReset() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            app.shellExecutor.setResizableFlags(false)
            app.watchdogManager.revertToNative()
        }
    }

    private fun resolveTargetPackage(app: AppContainer): String? {
        val state = app.runtimeState.value
        val candidate = state.activeProfilePackage ?: state.currentForegroundPackage
        return candidate?.takeIf { it != packageName }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()
}
