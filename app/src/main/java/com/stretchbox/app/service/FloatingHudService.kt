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
import com.stretchbox.app.core.RatioPreset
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
    private var trashView: TextView? = null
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
        trashView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        hudView = null
        expandedBar = null
        minimizedBubble = null
        trashView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun onHudDragChanged(isDragging: Boolean, isOverTrash: Boolean) {
        mainHandler.post { setTrashVisible(isDragging, isOverTrash) }
    }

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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            contentDescription = "Seret untuk memindah atau buang ke sampah"
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        attachDragListener(dragHandle, root, params, onTap = null, onDragChanged = ::onHudDragChanged)

        val btnIpad = createPillButton("iPad", "#22C55E") { triggerFreeformIpad() }
        val btnFull = createPillButton("Full", "#F59E0B") { triggerFullStretchHold() }
        val btnReset = createPillButton("Reset", "#EF4444") { triggerReset() }
        val btnMin = createPillButton("−", "#A1A1AA", trailingMarginDp = 0, fontSizeSp = 16f) { setMinimized(true) }
        btnMin.contentDescription = "Minimize HUD"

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
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            contentDescription = "Ketuk untuk membuka kontrol HUD, seret ke sampah untuk menyembunyikan"
            width = dp(40)
            height = dp(40)
            visibility = View.GONE
            background = bubbleBackground(stretchActive = false)
        }
        attachDragListener(bubble, root, params, onTap = { setMinimized(false) }, onDragChanged = ::onHudDragChanged)

        root.addView(bar)
        root.addView(bubble)
        expandedBar = bar
        minimizedBubble = bubble

        // Trash zone shown only while dragging; dropping the HUD here hides it (stretch untouched).
        val trash = TextView(this).apply {
            text = "Hapus HUD"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FAFAFA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(12), dp(20), dp(12))
            visibility = View.GONE
            background = trashBackground(highlighted = false)
        }
        trashView = trash
        val trashParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(28)
        }

        runCatching {
            wm.addView(root, params)
            hudView = root
            wm.addView(trash, trashParams)
        }.onFailure {
            stopSelf()
        }
    }

    private fun trashBackground(highlighted: Boolean): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(28).toFloat()
        setColor(Color.parseColor(if (highlighted) "#EF4444" else "#CC27272A"))
        setStroke(dp(1), Color.parseColor(if (highlighted) "#FAFAFA" else "#EF4444"))
    }

    private fun setTrashVisible(visible: Boolean, highlighted: Boolean = false) {
        trashView?.let { trash ->
            trash.visibility = if (visible) View.VISIBLE else View.GONE
            if (visible) {
                trash.text = if (highlighted) "Lepas untuk sembunyikan" else "Hapus HUD"
                trash.background = trashBackground(highlighted)
            }
        }
    }

    private fun isOverTrash(params: WindowManager.LayoutParams): Boolean {
        val metrics = resources.displayMetrics
        val centerX = params.x + dp(20)
        val centerY = params.y + dp(20)
        return centerY > metrics.heightPixels - dp(170) &&
            abs(centerX - metrics.widthPixels / 2) < dp(110)
    }

    /** Hide HUD only; Full Stretch hold (AppContainer) and native revert are untouched. */
    private fun hideHud() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            app.profileRepository.updateSettings { it.copy(floatingHudEnabled = false) }
        }
        stopSelf()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(
        target: View,
        root: View,
        params: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
        onDragChanged: ((isDragging: Boolean, isOverTrash: Boolean) -> Unit)? = null,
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
                        val metrics = resources.displayMetrics
                        params.x = (startX + dx).coerceIn(0, (metrics.widthPixels - dp(48)).coerceAtLeast(0))
                        params.y = (startY + dy).coerceIn(0, (metrics.heightPixels - dp(48)).coerceAtLeast(0))
                        runCatching { windowManager?.updateViewLayout(root, params) }
                        onDragChanged?.invoke(true, isOverTrash(params))
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val overTrash = isOverTrash(params)
                        onDragChanged?.invoke(false, overTrash)
                        if (overTrash) hideHud()
                    } else {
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
        fontSizeSp: Float = 11f,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
        text = label
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor(hexColor))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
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
            // True iPad View: persistent centered profile-ratio window at full landscape
            // height (state stays held across splash -> lobby -> match). Applied once
            // the display is landscape; while portrait the hold simply waits.
            app.fullStretchHoldManager.startIpad(pkg, preset, scale)
            setMinimized(minimized = true, stretchActive = true)
        }
    }

    private fun triggerFullStretchHold() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app) ?: return@launch
            lastTargetPackage = pkg
            // Persistent hold in AppContainer scope: keeps re-asserting the resize
            // after delayed HyperOS/PUBGM relayouts, and survives this HUD being hidden.
            app.fullStretchHoldManager.startFull(pkg)
            setMinimized(minimized = true, stretchActive = true)
        }
    }

    private fun triggerReset() {
        val app = AppContainer.get(applicationContext)
        app.scope.launch {
            val pkg = resolveTargetPackage(app)
            lastTargetPackage = null
            app.fullStretchHoldManager.stop(clearRuntime = false)
            app.runtimeState.update {
                it.copy(activeProfilePackage = null, stretchHoldActive = false, holdPackage = null)
            }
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
