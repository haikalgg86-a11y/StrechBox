package com.stretchbox.app.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Collapsible floating mini-control (SYSTEM_ALERT_WINDOW) to trigger orientation-safe
 * Freeform iPad View, expand to persistent Full Stretch, or Reset back to Native.
 */
class FloatingHudService : Service() {

    private var windowManager: WindowManager? = null
    private var hudView: View? = null
    private var expandedBar: View? = null
    private var minimizedBubble: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isMinimized: Boolean = false
    @Volatile
    private var lastTargetPackage: String? = null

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
        expandedBar = null
        minimizedBubble = null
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
            x = dp(12)
            y = dp(96)
        }
        layoutParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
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
        attachDragListener(dragHandle, root, params, onTap = null)

        val btnIpad = createPillButton("iPad", "#22C55E") { triggerFreeformIpad() }
        val btnFull = createPillButton("Full", "#F59E0B") { triggerFullStretchHold() }
        val btnReset = createPillButton("Reset", "#EF4444") { triggerReset() }
        val btnMin = createPillButton("−", "#A1A1AA", trailingMarginDp = 0) { setMinimized(true) }

        bar.addView(dragHandle)
        bar.addView(btnIpad)
        bar.addView(btnFull)
        bar.addView(btnReset)
        bar.addView(btnMin)

        val bubble = TextView(this).apply {
            text = "SB"
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FAFAFA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            width = dp(32)
            height = dp(32)
            visibility = View.GONE
            background = bubbleBackground(stretchActive = false)
        }
        attachDragListener(bubble, root, params, onTap = { setMinimized(false) })

        root.addView(bar)
        root.addView(bubble)
        expandedBar = bar
        minimizedBubble = bubble

        runCatching {
            wm.addView(root, params)
            hudView = root
        }.onFailure {
            stopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(
        target: View,
        root: View,
        params: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
    ) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val tapSlop = dp(6)

        target.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > tapSlop || abs(dy) > tapSlop) {
                        moved = true
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        runCatching { windowManager?.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTap?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun setMinimized(minimized: Boolean, stretchActive: Boolean? = null) {
        mainHandler.post {
            isMinimized = minimized
            expandedBar?.visibility = if (minimized) View.GONE else View.VISIBLE
            minimizedBubble?.let { bubble ->
                bubble.visibility = if (minimized) View.VISIBLE else View.GONE
                val active = stretchActive ?: AppContainer.get(applicationContext).runtimeState.value.stretchHoldActive
                bubble.background = bubbleBackground(active)
            }
            val root = hudView
            val params = layoutParams
            if (root != null && params != null) {
                runCatching { windowManager?.updateViewLayout(root, params) }
            }
        }
    }

    private fun bubbleBackground(stretchActive: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#B8121215"))
            setStroke(
                dp(if (stretchActive) 2 else 1),
                Color.parseColor(if (stretchActive) "#22C55E" else "#27272A"),
            )
        }

    private fun createPillButton(
        label: String,
        hexColor: String,
        trailingMarginDp: Int = 4,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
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
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginEnd = dp(trailingMarginDp)
        }
        setOnClickListener { onClick() }
    }

    private fun triggerFreeformIpad() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app) ?: return@launch
            lastTargetPackage = pkg
            val profiles = app.profileRepository.profiles.first()
            val preset = profiles[pkg]?.ratioPreset ?: RatioPreset.RATIO_4_3
            val scale = profiles[pkg]?.scalePercent ?: 100
            val (curW, curH) = currentScreenSize(app)
            val bounds = DisplayMetricsHelper.calculateFreeformBounds(curW, curH, preset, scale)

            app.runtimeState.update { it.copy(activeProfilePackage = pkg, stretchHoldActive = true) }
            app.shellExecutor.setResizableFlags(true)
            packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()?.let { cmp ->
                app.shellExecutor.launchFreeform(cmp)
            }
            val taskId = awaitTaskId(app, pkg)
            if (taskId != null) {
                app.shellExecutor.resizeTask(taskId, bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
        }
    }

    private fun triggerFullStretchHold() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app) ?: return@launch
            lastTargetPackage = pkg
            val (curW, curH) = currentScreenSize(app)
            val targetW = maxOf(curW, curH)
            val targetH = minOf(curW, curH)

            app.runtimeState.update { it.copy(activeProfilePackage = pkg, stretchHoldActive = true) }
            app.shellExecutor.setResizableFlags(true)

            // Stay inside windowingMode 5 (do NOT force launchFullscreen) so UE4/HyperOS does not
            // immediately dispatch a fullscreen relayout that snaps the game back to native ratio.
            var taskId = app.shellExecutor.findTaskId(pkg)
            if (taskId == null) {
                packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()?.let { cmp ->
                    app.shellExecutor.launchFreeform(cmp)
                }
                taskId = awaitTaskId(app, pkg)
            }
            if (taskId != null) {
                app.shellExecutor.resizeTask(taskId, 0, 0, targetW, targetH)
                // Re-assert once after transition settles to counter delayed HyperOS relayout.
                delay(800L)
                if (app.runtimeState.value.stretchHoldActive) {
                    app.shellExecutor.resizeTask(taskId, 0, 0, targetW, targetH)
                }
            }
            setMinimized(minimized = true, stretchActive = true)
        }
    }

    private fun triggerReset() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app)
            lastTargetPackage = null
            app.runtimeState.update { it.copy(activeProfilePackage = null, stretchHoldActive = false) }
            app.shellExecutor.setResizableFlags(false)
            if (pkg != null) {
                packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()?.let { cmp ->
                    app.shellExecutor.launchFullscreen(cmp)
                }
            }
            app.watchdogManager.revertToNative()
            setMinimized(minimized = isMinimized, stretchActive = false)
        }
    }

    private suspend fun awaitTaskId(app: AppContainer, pkg: String): Int? {
        repeat(3) {
            delay(250L)
            app.shellExecutor.findTaskId(pkg)?.let { return it }
        }
        return null
    }

    private fun currentScreenSize(app: AppContainer): Pair<Int, Int> {
        DisplayMetricsHelper.readCurrentScreenSize(this)?.let { return it }
        val physical = app.physicalMetrics.value ?: PhysicalDisplayMetrics(1080, 2400, 420)
        return physical.width to physical.height
    }

    private suspend fun resolveTargetPackage(app: AppContainer): String? {
        val state = app.runtimeState.value
        val known = lastTargetPackage
            ?: state.activeProfilePackage
            ?: state.currentForegroundPackage
        if (!known.isNullOrBlank() && known != packageName) {
            return known
        }
        return app.shellExecutor.findTopResumedPackage(packageName)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()
}
