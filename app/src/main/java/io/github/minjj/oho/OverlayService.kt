package io.github.minjj.oho

import android.app.*
import android.annotation.SuppressLint
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.*
import android.widget.Toast
import io.github.minjj.oho.gesture.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class OverlayService : Service() {
    companion object {
        const val STOP = "io.github.minjj.oho.STOP"
        internal const val STOP_NOTIFICATION_CHANNEL = "handles"
        private const val REQUESTED = "requested"
        private const val WAKE_CHECK_INTERVAL_MS = 32L
        private const val FAST_WAKE_CHECK_DURATION_MS = 2_000L
        private const val LOCKED_EDGE_CHECK_INTERVAL_MS = 250L
        @Volatile var running = false
            private set
        @Volatile var lastResult = "아직 실행하지 않음"
            private set
        private var instance: OverlayService? = null
        internal val shizukuConnected: Boolean
            get() = instance?.bridge?.connected == true
        private var visibleSettingsScreens = 0

        internal fun onSettingsScreenVisibilityChanged(visible: Boolean) {
            visibleSettingsScreens += if (visible) 1 else -1
            instance?.updateHandleAppearance()
        }

        internal fun onSettingsRestored() {
            instance?.let { service ->
                service.main.post {
                    if (!service.destroyed) {
                        service.closeQuickTools(animate = false)
                        service.refreshHandles()
                    }
                }
            }
        }

        fun ready(context: Context): Boolean =
            HandleAccessibilityService.overlayWindows != null || Settings.canDrawOverlays(context)

        internal fun onAccessibilityConnectionChanged(context: Context) {
            val service = instance
            if (service != null) {
                service.main.post { if (!service.destroyed) service.refreshHandles(rebuild = false) }
            } else {
                resumeIfRequested(context)
            }
        }

        internal fun createStopNotificationChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    STOP_NOTIFICATION_CHANNEL,
                    context.getString(R.string.stop_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        fun start(context: Context): Boolean {
            if (running) return true
            if (!ready(context)) return false
            return runCatching {
                context.startForegroundService(Intent(context, OverlayService::class.java))
                rememberRequest(context, true)
            }.onFailure { Log.w("MinjjGesture", "Could not start handles", it) }.isSuccess
        }

        fun stop(context: Context) {
            rememberRequest(context, false)
            context.stopService(Intent(context, OverlayService::class.java))
        }

        fun resumeIfRequested(context: Context) {
            if (preferences(context).getBoolean(REQUESTED, false)) start(context)
        }

        private fun rememberRequest(context: Context, enabled: Boolean) {
            preferences(context).edit().putBoolean(REQUESTED, enabled).apply()
        }

        private fun preferences(context: Context) = context.getSharedPreferences("gesture_usage", MODE_PRIVATE)
    }
    private lateinit var bridge: ShizukuBridge
    private lateinit var settings: GestureSettings
    private lateinit var quickToolsSettings: QuickToolsSettings
    private lateinit var torch: TorchControl
    private lateinit var windows: WindowManager
    private var overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private lateinit var power: PowerManager
    private lateinit var keyguard: KeyguardManager
    private val handles = mutableListOf<HandleView>()
    private var bottomHandle: BottomHandleView? = null
    private val swipeConfirmation = SwipeConfirmation()
    private var pausedForKeyboard = false
    private var curve: CurveView? = null
    private var curveOwner: HandleView? = null
    private var curveTop = 0
    private var curveHeight = 0
    private var curveShowsLabel = false
    private var curveGesture: Gesture? = null
    private var curveAction = Action.NONE
    private var curveLabelRes = 0
    private var curveLabel = ""
    private var slideFeedback: SlideFeedbackView? = null
    private var slideFeedbackOwner: HandleView? = null
    private var quickTools: QuickToolsView? = null
    private var quickToolsTouchBlocker: View? = null
    private class SoundModeRequest(val mode: Int, val onSettled: () -> Unit)
    private var soundModeRequest: SoundModeRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val brightnessWorker = Executors.newSingleThreadExecutor()
    private lateinit var brightnessControl: BrightnessControl
    private var tapRelayInProgress = false
    private var tapRelayGeneration = 0
    private val busy = AtomicBoolean(false)
    private var capturingScreen = false
    @Volatile private var destroyed = false
    private val edgeOwner = Binder()
    private data class EdgeRequest(val remote: IInputBridge, val limitDp: Int, val suppressBack: Boolean)
    private var edgeRequest: EdgeRequest? = null
    private var appliedEdgeLimit: Int? = null
    private var screenOff = false
    private var fastWakeCheckUntil = 0L
    private var wakeKeyguardLocked: Boolean? = null
    private val checkWake = object : Runnable {
        override fun run() {
            if (!running || destroyed || screenOff) return
            val fastCheck = SystemClock.uptimeMillis() < fastWakeCheckUntil
            if (power.isInteractive) {
                val locked = keyguard.isKeyguardLocked
                if (wakeKeyguardLocked != locked) {
                    wakeKeyguardLocked = locked
                    if (locked) closeQuickTools(animate = false)
                    refreshHandles(rebuild = false)
                }
                if (!locked || !settings.extendedEdgeMode) return
            } else if (!fastCheck) {
                return
            }
            // Some devices omit USER_PRESENT. Keep checking for extended mode while awake and locked.
            main.postDelayed(this, if (fastCheck) WAKE_CHECK_INTERVAL_MS else LOCKED_EDGE_CHECK_INTERVAL_MS)
        }
    }
    private var keyboardBottom = 0
    private val watchKeyboard = object : Runnable {
        override fun run() {
            val metrics = windows.currentWindowMetrics
            val bottom = if (settings.fitKeyboard) metrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom else 0
            val pause = settings.pauseOnKeyboard && imeVisible(metrics)
            if (pause != pausedForKeyboard || bottom != keyboardBottom) refreshHandles(rebuild = false)
            else {
                if (settings.bottomEnabled && !tapRelayInProgress && !capturingScreen) layoutBottomHandle(metrics)
                main.postDelayed(this, 250)
            }
        }
    }
    private var receiverRegistered = false
    @Suppress("DEPRECATION") // Receive system dismissal requests; never send this protected broadcast.
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> closeQuickTools(animate = false)
                Intent.ACTION_SCREEN_OFF -> {
                    main.removeCallbacks(checkWake)
                    screenOff = true
                    refreshHandles()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    main.removeCallbacks(checkWake)
                    wakeKeyguardLocked = null
                    screenOff = false
                    // Power and keyguard state can lag behind the corresponding broadcasts.
                    fastWakeCheckUntil = SystemClock.uptimeMillis() + FAST_WAKE_CHECK_DURATION_MS
                    checkWake.run()
                }
            }
        }
    }
    private val refreshFromSettings = Runnable { if (!destroyed) refreshHandles() }
    private val refreshGeometry = Runnable { if (!destroyed) refreshHandles(rebuild = false) }
    private fun shouldShowHandles() = visibleSettingsScreens > 0 || settings.showHandles

    private fun updateHandleAppearance() {
        val showHandles = shouldShowHandles()
        handles.forEach { it.updateAppearance(showHandles) }
        bottomHandle?.setBackgroundColor(if (showHandles) HandleId(Side.LEFT, 0).overlayColor else Color.TRANSPARENT)
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == GestureSettings.KEY_SHOW_HANDLES) {
            if (!destroyed) updateHandleAppearance()
            return@OnSharedPreferenceChangeListener
        }
        val refresh = if (settings.isHandleGeometryKey(key)) refreshGeometry else refreshFromSettings
        main.removeCallbacks(refresh)
        main.post(refresh)
    }
    override fun onCreate() {
        super.onCreate()
        settings = GestureSettings(this)
        quickToolsSettings = QuickToolsSettings(this)
        torch = TorchControl(this)
        power = getSystemService(PowerManager::class.java)
        keyguard = getSystemService(KeyguardManager::class.java)
        bridge = ShizukuBridge(this) { main.post { if (!destroyed) refreshHandles(rebuild = false) } }
        bridge.start()
        brightnessControl = BrightnessControl(
            context = this,
            remote = { bridge.remote },
            connectRemote = { main.post { if (!destroyed && ShizukuBridge.authorized()) bridge.connect() } },
            executor = brightnessWorker,
            postMain = { main.post(it) }
        )
        settings.prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        registerScreenReceiver()
        instance = this
    }

    @Suppress("DEPRECATION")
    @SuppressLint("UnspecifiedRegisterReceiverFlag") // Export flags are supported on API 33+ only.
    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        receiverRegistered = true
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            rememberRequest(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        if (!ready(this)) { stopSelf(); return START_NOT_STICKY }
        val accessibilityWindows = HandleAccessibilityService.overlayWindows
        windows = accessibilityWindows ?: getSystemService(WindowManager::class.java)
        overlayType = if (accessibilityWindows != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        createStopNotificationChannel(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, OverlayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, STOP_NOTIFICATION_CHANNEL).setSmallIcon(R.drawable.ic_gesture)
            .setContentTitle(getString(R.string.notification_running_title)).setContentText("설정을 열거나 중지를 눌러 핸들을 끌 수 있습니다.")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null, "중지", stop).build()).build()
        startForeground(1, notification)
        running = true
        GestureTileService.refresh(this)
        refreshHandles()
        return START_NOT_STICKY
    }
    private fun refreshHandles(rebuild: Boolean = true) {
        main.removeCallbacks(watchKeyboard)
        main.removeCallbacks(refreshGeometry)
        if (rebuild) removeHandles()
        if (!running || destroyed) return
        if (!ready(this)) {
            lastResult = getString(R.string.gesture_connection_lost)
            stopSelf(); return
        }
        val accessibilityWindows = HandleAccessibilityService.overlayWindows
        val nextWindows = accessibilityWindows ?: getSystemService(WindowManager::class.java)
        if (windows !== nextWindows) {
            removeHandles()
            windows = nextWindows
            overlayType = if (accessibilityWindows != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        val remote = bridge.remote
        val canDisplay = !screenOff && power.isInteractive
        if (!canDisplay) {
            if (!rebuild) removeHandles()
            torch.stop()
        }
        val metrics = windows.currentWindowMetrics
        val pause = settings.pauseOnKeyboard && imeVisible(metrics)
        if (pause && !pausedForKeyboard) removeHandles()
        pausedForKeyboard = pause
        val hasHandles = !pause && Side.entries.any { side -> settings.handles(side).any(settings::enabled) }
        // Keep the exclusion budget ready across sleep so handles can claim their full area at wake.
        val extended = hasHandles && settings.extendedEdgeMode
        val suppressBack = extended && settings.suppressSystemBack && canDisplay && !keyguard.isKeyguardLocked
        if (extended && ShizukuBridge.authorized()) bridge.connect()
        val maxPixels = maxOf(metrics.bounds.width(), metrics.bounds.height())
        val limit = if (extended) {
            kotlin.math.ceil(maxPixels / resources.displayMetrics.density).toInt().coerceIn(200, 8192)
        } else 0
        val request = remote?.let { EdgeRequest(it, limit, suppressBack) }
        if (request == null) appliedEdgeLimit = null
        if (request != null && edgeRequest != request) {
            val previous = edgeRequest
            val wasExtended = previous != null && previous.limitDp > 0
            edgeRequest = request
            // Back suppression outside the handles can change independently of the exclusion budget.
            if (previous == null || previous.remote != request.remote || previous.limitDp != request.limitDp) {
                appliedEdgeLimit = null
            }
            worker.execute {
                if (destroyed) return@execute
                val applied = runCatching { request.remote.configureEdgeMode(edgeOwner, limit, request.suppressBack) }
                    .getOrDefault(-1)
                main.post {
                    if (destroyed || edgeRequest !== request) return@post
                    appliedEdgeLimit = applied
                    if (applied < 0) {
                        lastResult = getString(R.string.edge_mode_unavailable)
                    } else if (limit > 0) {
                        lastResult = getString(R.string.edge_mode_active, applied)
                    } else if (wasExtended) {
                        lastResult = getString(R.string.edge_mode_restored)
                    }
                    refreshHandles(rebuild = false)
                }
            }
        }
        if (!canDisplay || capturingScreen || tapRelayInProgress) return
        if (pause) {
            keyboardBottom = if (settings.fitKeyboard) metrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom else 0
            main.postDelayed(watchKeyboard, 250)
            return
        }
        if (!hasHandles && !settings.bottomEnabled) return
        if (handles.isEmpty() && quickToolsTouchBlocker == null) addQuickToolsTouchBlocker()
        if (settings.fitKeyboard || settings.bottomEnabled || settings.pauseOnKeyboard) {
            main.postDelayed(watchKeyboard, 250)
        }
        keyboardBottom = if (settings.fitKeyboard) metrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom else 0
        // Show with the standard exclusion budget while Shizuku applies the requested policy.
        layoutHandles(metrics, (appliedEdgeLimit ?: 0) > 0)
        if (settings.bottomEnabled) layoutBottomHandle(metrics)
    }

    // Reserve the stable navigation bar even when another app temporarily hides it.
    // A visible taskbar or mandatory gesture can reserve more space than the buttons.
    private fun imeVisible(metrics: WindowMetrics): Boolean =
        metrics.windowInsets.isVisible(WindowInsets.Type.ime()) ||
            metrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom > 0

    private fun bottomHandleBounds(metrics: WindowMetrics): Rect? {
        val insets = metrics.windowInsets
        if (insets.isVisible(WindowInsets.Type.ime()) || insets.getInsets(WindowInsets.Type.ime()).bottom > 0 ||
            keyguard.isKeyguardLocked || quickTools != null) return null
        val safe = insets.handleAreaInsets()
        val touch = insets.getInsets(WindowInsets.Type.tappableElement() or WindowInsets.Type.systemGestures())
        fun margin(side: Side, reserved: Int, systemTouch: Int): Int {
            val handle = if (settings.handles(side).any(settings::enabled)) dp(settings.handleWidth) else 0
            return maxOf(reserved + handle, systemTouch)
        }
        val left = margin(Side.LEFT, safe.left, touch.left)
        val right = metrics.bounds.width() - margin(Side.RIGHT, safe.right, touch.right)
        val width = (right - left) * settings.bottomWidthPercent / 100
        val bottom = metrics.bounds.height() - maxOf(safe.bottom, touch.bottom)
        val top = bottom - dp(settings.bottomHeightDp)
        if (width <= 0 || top < safe.top) return null
        val x = left + (right - left - width) / 2
        return Rect(x, top, x + width, bottom)
    }

    @SuppressLint("RtlHardcoded") // Bounds use physical display coordinates.
    private fun layoutBottomHandle(metrics: WindowMetrics) {
        val bounds = bottomHandleBounds(metrics)
        if (bounds == null) {
            removeBottomHandle()
            return
        }
        val existing = bottomHandle
        val params = existing?.layoutParams as? WindowManager.LayoutParams ?: WindowManager.LayoutParams(
            bounds.width(), bounds.height(), overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            setFitInsetsTypes(0)
            gravity = Gravity.TOP or Gravity.LEFT
            title = getString(R.string.bottom_handle)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        if (existing != null && params.x == bounds.left && params.y == bounds.top &&
            params.width == bounds.width() && params.height == bounds.height()) return
        params.x = bounds.left
        params.y = bounds.top
        params.width = bounds.width()
        params.height = bounds.height()
        try {
            if (existing == null) {
                val view = BottomHandleView(this, settings, ::executeBottomGesture, ::relayHandleTap)
                windows.addView(view, params)
                bottomHandle = view
                updateHandleAppearance()
            } else {
                existing.cancelGesture()
                windows.updateViewLayout(existing, params)
            }
        } catch (_: RuntimeException) {
            lastResult = getString(R.string.accessibility_overlay_failed)
            stopSelf()
        }
    }

    private fun executeBottomGesture(gesture: BottomGesture) {
        val action = settings.bottomAction(gesture)
        if (action == Action.NONE || quickTools != null || keyguard.isKeyguardLocked) return
        if (settings.haptics) GestureHaptics.play(this, settings.vibrationStrength)
        execute(action)
    }

    private fun removeBottomHandle() {
        bottomHandle?.let {
            it.cancelGesture()
            runCatching { windows.removeViewImmediate(it) }
        }
        bottomHandle = null
    }

    // Sides are physical screen edges, independent of the UI language's reading direction.
    @SuppressLint("RtlHardcoded")
    private fun layoutHandles(metrics: WindowMetrics, edgeMode: Boolean) {
        val insets = metrics.windowInsets.handleAreaInsets()
        val displayHeight = metrics.bounds.height()
        val normalAvailable = (displayHeight - insets.top - insets.bottom).coerceAtLeast(0)
        val visibleBottom = displayHeight - maxOf(insets.bottom, keyboardBottom)
        val backInsets = metrics.windowInsets.getInsets(WindowInsets.Type.systemGestures())
        for (side in Side.entries) {
            val active = settings.handles(side).filter(settings::enabled)
            val safeInset = if (side == Side.LEFT) insets.left else insets.right
            val backInset = if (side == Side.LEFT) backInsets.left else backInsets.right
            val normalHeights = active.map { dp(settings.height(it)).coerceAtMost(normalAvailable) }
            val tops = active.mapIndexed { index, id ->
                insets.top + (normalAvailable - normalHeights[index]) * settings.position(id) / 100
            }
            val heights = normalHeights.mapIndexed { index, height ->
                minOf(height, visibleBottom - tops[index]).coerceAtLeast(0)
            }
            // Publish full handle exclusions even when the current Back inset is zero. The inset
            // can change before the next layout when SystemUI restores or suppresses Back.
            val exclusions = when {
                edgeMode -> heights
                safeInset < backInset -> allocateEdgeExclusion(heights, dp(200))
                else -> List(heights.size) { 0 }
            }
            for ((index, id) in active.withIndex()) {
                val height = heights[index]
                try {
                    val existing = handles.firstOrNull { it.id == id }
                    if (height == 0) {
                        if (existing != null) {
                            if (curveOwner === existing) removeCurve()
                            windows.removeViewImmediate(existing)
                            handles.remove(existing)
                        }
                        continue
                    }
                    val params = WindowManager.LayoutParams(dp(settings.handleWidth), height,
                        overlayType,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT).apply {
                        setFitInsetsTypes(0)
                        gravity = Gravity.TOP or if (side == Side.LEFT) Gravity.LEFT else Gravity.RIGHT
                        x = safeInset
                        y = tops[index]
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                    if (existing != null) {
                        existing.updateExclusionHeight(exclusions[index])
                        val previous = existing.layoutParams as WindowManager.LayoutParams
                        params.flags = previous.flags
                        params.alpha = previous.alpha
                        if (previous.width < params.width) closeQuickTools(animate = false)
                        if (previous.width != params.width || previous.height != height ||
                            previous.x != params.x || previous.y != params.y) {
                            windows.updateViewLayout(existing, params)
                        }
                    } else {
                        val view = HandleView(
                            this, id, settings, exclusions[index], ::showCurve, ::relayHandleTap,
                            ::dismissQuickToolsOnSwipe, ::beginHandleSlide, ::executeHandleGesture
                        ).apply {
                            onInputCancelled = swipeConfirmation::clear
                            updateAppearance(shouldShowHandles())
                        }
                        windows.addView(view, params)
                        handles += view
                    }
                } catch (_: RuntimeException) {
                    lastResult = getString(R.string.accessibility_overlay_failed)
                    stopSelf()
                    return
                }
            }
        }
    }

    private fun dismissQuickToolsOnSwipe(handle: HandleView, startX: Float, startY: Float): Boolean {
        if (quickTools == null || reservesSystemBack(handle, startX, startY)) return false
        if (settings.confirmInLandscape && settings.landscape) return false
        closeQuickTools(animate = false)
        return true
    }

    private fun beginHandleSlide(
        handle: HandleView, action: SlideAction, startX: Float, startY: Float
    ): SlideSession? {
        if (reservesSystemBack(handle, startX, startY)) return null
        swipeConfirmation.clear()
        if (quickTools != null) closeQuickTools(animate = false)
        val displayId = handle.display?.displayId ?: Display.DEFAULT_DISPLAY
        return beginSlideAdjustment(action, displayId, brightnessControl) { percent ->
            showSlideFeedback(handle, action, percent)
        }?.also { handle.performActionHaptic() }
    }

    private fun showSlideFeedback(handle: HandleView, action: SlideAction, percent: Int) {
        if (slideFeedbackOwner !== handle) {
            removeSlideFeedback()
            val view = SlideFeedbackView(this, action)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, dp(64),
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                alpha = 0.5f
                gravity = Gravity.CENTER
                setFitInsetsTypes(0)
            }
            if (runCatching { windows.addView(view, params) }.isFailure) return
            slideFeedback = view
            slideFeedbackOwner = handle
        }
        slideFeedback?.update(percent)
    }

    private fun removeSlideFeedback() {
        val view = slideFeedback ?: return
        slideFeedback = null
        slideFeedbackOwner = null
        runCatching { windows.removeViewImmediate(view) }
    }

    private fun executeHandleGesture(
        handle: HandleView, gesture: Gesture, startX: Float, startY: Float, dismissedPanel: Boolean
    ) {
        if (reservesSystemBack(handle, startX, startY)) {
            swipeConfirmation.clear()
            return
        }
        val action = settings.action(handle.id, gesture)
        if (settings.confirmInLandscape && settings.landscape && !gesture.long && !keyguard.isKeyguardLocked &&
            action != Action.NONE) {
            if (!swipeConfirmation.accept(handle.id.slot, gesture, SystemClock.uptimeMillis())) return
        } else swipeConfirmation.clear()
        if (action == Action.QUICK_TOOLS) {
            if (quickTools == null) {
                openQuickTools(handle, startY)
            } else {
                handle.performActionHaptic()
                closeQuickTools()
            }
        } else {
            val target = if (action == Action.LAUNCH_APP) settings.appTarget(handle.id, gesture) else null
            execute(action, handle, dismissedPanel, target)
        }
    }

    private fun reservesSystemBack(handle: HandleView, x: Float, y: Float): Boolean {
        val metrics = windows.currentWindowMetrics
        val insets = metrics.windowInsets.getInsets(WindowInsets.Type.systemGestures())
        val inBackArea = when (handle.id.side) {
            Side.LEFT -> x < metrics.bounds.left + insets.left
            Side.RIGHT -> x >= metrics.bounds.right - insets.right
        }
        if (!inBackArea) return false
        // Android applies exclusions to the window that covers the initial touch.
        val location = IntArray(2)
        handle.getLocationOnScreen(location)
        val localX = x.toInt() - location[0]
        val localY = y.toInt() - location[1]
        return handle.systemGestureExclusionRects.none { it.contains(localX, localY) }
    }

    private fun relayHandleTap(handle: View, x: Float, y: Float, event: MotionEvent) {
        if (quickTools != null) {
            closeQuickTools()
            return
        }
        if (keyguard.isKeyguardLocked || tapRelayInProgress || event.flags and MotionEvent.FLAG_CANCELED != 0) return
        if (!HandleAccessibilityService.connected) {
            Toast.makeText(this, R.string.gesture_tap_accessibility_required, Toast.LENGTH_SHORT).show()
            return
        }
        val displayId = handle.display?.displayId ?: return
        // Remove the input windows rather than racing a touch-region update against injection.
        removeHandles()
        val generation = tapRelayGeneration
        tapRelayInProgress = true
        fun finish() {
            if (generation != tapRelayGeneration) return
            tapRelayInProgress = false
            main.removeCallbacksAndMessages(handle)
            if (!destroyed) refreshHandles(rebuild = false)
        }
        main.postAtTime({ finish() }, handle, SystemClock.uptimeMillis() + 750)
        // Let WindowManager apply the touchability change before the public gesture API.
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback {
            choreographer.postFrameCallback {
                if (destroyed || generation != tapRelayGeneration) return@postFrameCallback
                val accepted = HandleAccessibilityService.tap(displayId, x, y) {
                    // Keep the overlay out of the input path until the final UP has been routed.
                    choreographer.postFrameCallback { choreographer.postFrameCallback { finish() } }
                }
                Log.i("MinjjGesture", "tap route=accessibility accepted=$accepted x=$x y=$y")
                if (!accepted) finish()
            }
        }
    }

    @Suppress("DEPRECATION") // The WindowManager is scoped to the handle display.
    private fun showCurve(handle: HandleView, frame: CurveFrame?) {
        if (frame == null) {
            if (slideFeedbackOwner === handle) removeSlideFeedback()
            if (curveOwner === handle) curve?.release(::removeCurve)
            return
        }
        if (frame.slideAction != null) {
            if (curveOwner === handle) removeCurve()
            return
        }
        if (curveOwner !== handle) {
            removeCurve()
            val source = handle.layoutParams as? WindowManager.LayoutParams ?: return
            val bounds = windows.currentWindowMetrics.bounds
            curveHeight = dp(248).coerceAtMost(bounds.height())
            curveTop = (frame.originY.toInt() - curveHeight / 2).coerceIn(0, bounds.height() - curveHeight)
            val params = WindowManager.LayoutParams(dp(156), curveHeight,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT).apply {
                setFitInsetsTypes(0)
                alpha = 0.5f
                gravity = source.gravity
                x = source.x
                y = curveTop
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            val view = CurveView(this, handle.id.side, settings.waveStyle)
            if (runCatching { windows.addView(view, params) }.isFailure) return
            curve = view
            curveOwner = handle
            curveShowsLabel = settings.showActionLabel
        }
        val gesture = frame.gesture?.takeIf { curveShowsLabel }
        if (gesture != curveGesture) {
            curveGesture = gesture
            curveAction = gesture?.let { settings.action(handle.id, it) } ?: Action.NONE
        }
        val labelRes = when {
            gesture == null -> 0
            curveAction == Action.ROTATE_RIGHT -> rotationStep(windows.defaultDisplay.rotation).label
            else -> curveAction.label
        }
        if (labelRes != curveLabelRes) {
            curveLabelRes = labelRes
            curveLabel = if (labelRes == 0) "" else getString(labelRes)
        }
        curve?.update(frame, curveTop, curveHeight, curveLabel)
    }

    private fun removeCurve() {
        val view = curve ?: return
        curve = null
        curveOwner = null
        curveGesture = null
        curveAction = Action.NONE
        curveLabelRes = 0
        curveLabel = ""
        view.stopAnimation()
        runCatching { windows.removeViewImmediate(view) }
    }

    private data class RotationStep(val target: Int, val label: Int)

    private fun rotationStep(current: Int): RotationStep {
        val bounds = windows.currentWindowMetrics.bounds
        val sideways = current == Surface.ROTATION_90 || current == Surface.ROTATION_270
        val naturalLandscape = if (sideways) bounds.height() > bounds.width() else bounds.width() > bounds.height()
        val portrait = if (naturalLandscape) Surface.ROTATION_270 else Surface.ROTATION_0
        val right = (portrait + 1) % 4
        val left = (portrait + 3) % 4
        return when (current) {
            portrait -> RotationStep(right, R.string.gesture_action_rotate_right)
            right -> RotationStep(portrait, R.string.gesture_action_rotate_left)
            left -> RotationStep(portrait, R.string.gesture_action_rotate_right)
            else -> RotationStep(portrait, R.string.gesture_action_rotate_portrait)
        }
    }

    private fun execute(action: Action, handle: HandleView? = null, dismissedPanel: Boolean = false, target: String? = null) {
        if (action == Action.NONE || action == Action.QUICK_TOOLS || busy.get() || !actionAvailable(action)) return
        handle?.performActionHaptic()
        if (quickTools == null) {
            executeAfterPanelClosed(action, panelWasOpen = dismissedPanel, target = target)
            return
        }
        closeQuickTools {
            if (!destroyed && !busy.get() && actionAvailable(action)) {
                executeAfterPanelClosed(action, panelWasOpen = true, target = target)
            }
        }
    }

    @Suppress("DEPRECATION") // The WindowManager is scoped to the handle display.
    private fun executeAfterPanelClosed(action: Action, panelWasOpen: Boolean, target: String?) {
        when (action) {
            Action.NONE, Action.QUICK_TOOLS, Action.SLIDE -> Unit
            Action.LAUNCH_APP -> {
                val intent = LauncherApps.intent(this, target)
                if (intent == null || !launchActivity(intent)) {
                    lastResult = getString(R.string.app_missing)
                    Toast.makeText(this, R.string.app_missing, Toast.LENGTH_LONG).show()
                } else {
                    recordAction(action, action.label, 0, 0, "launcher")
                }
            }
            Action.MEDIA_PREVIOUS, Action.MEDIA_PLAY_PAUSE, Action.MEDIA_NEXT -> {
                val audio = getSystemService(AudioManager::class.java)
                val time = SystemClock.uptimeMillis()
                val key = checkNotNull(action.keyCode)
                val sent = runCatching {
                    audio.dispatchMediaKeyEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0))
                    audio.dispatchMediaKeyEvent(KeyEvent(time, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, key, 0))
                }.isSuccess
                recordAction(action, action.label, if (sent) 0 else -1, SystemClock.uptimeMillis() - time, "media-key")
            }
            Action.FLASHLIGHT -> torch.toggle()
            Action.AUTO_ROTATION -> toggleAutoRotation(this, ::openWriteAccess)
            Action.HOME -> requestPublicAction(action, "android") {
                launchActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
            Action.ALL_APPS -> {
                if (launchActivity(Intent(Intent.ACTION_ALL_APPS))) {
                    recordAction(action, action.label, 0, 0, "android")
                } else if (Build.VERSION.SDK_INT >= 31) {
                    requestAccessibilityAction(action, panelWasOpen)
                } else {
                    requestAction(action) { it.execute(checkNotNull(action.keyCode)) }
                }
            }
            Action.BACK, Action.RECENTS, Action.NOTIFICATIONS, Action.QUICK_SETTINGS, Action.SCREENSHOT ->
                requestAccessibilityAction(action, panelWasOpen)
            Action.MENU -> if (Build.VERSION.SDK_INT >= 36) requestAccessibilityAction(action, panelWasOpen) else {
                val key = checkNotNull(action.keyCode)
                requestAction(
                    action,
                    direct = { ShizukuDirectControl.injectKey(key, syncInputWindows = panelWasOpen) }
                ) { if (panelWasOpen) it.executeAfterWindowChange(key) else it.execute(key) }
            }
            Action.PREVIOUS_APP -> {
                val displayId = windows.defaultDisplay.displayId
                val excluded = settings.excludedPackages
                requestAction(
                    action,
                    direct = { PreviousApp.switchDirect(displayId, excluded) }
                ) { if (excluded.isEmpty()) it.switchToPreviousApp(displayId)
                    else it.switchToPreviousAppExcluding(displayId, excluded.toTypedArray()) }
            }
            Action.ROTATE_RIGHT -> {
                val display = windows.defaultDisplay
                val step = rotationStep(display.rotation)
                requestAction(
                    action,
                    step.label,
                    direct = { if (ShizukuWindowRotation.rotateDisplay(display.displayId, step.target)) 0 else null }
                ) { it.rotateDisplay(display.displayId, step.target) }
            }
            Action.FORWARD -> {
                val key = checkNotNull(action.keyCode)
                requestAction(
                    action,
                    direct = { ShizukuDirectControl.injectKey(key, syncInputWindows = panelWasOpen) }
                ) { if (panelWasOpen) it.executeAfterWindowChange(key) else it.execute(key) }
            }
        }
    }

    private fun launchActivity(intent: Intent): Boolean = runCatching {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }.isSuccess

    private fun requestAccessibilityAction(action: Action, afterPanelClosed: Boolean) {
        if (!HandleAccessibilityService.connected) {
            Toast.makeText(this, R.string.gesture_accessibility_required, Toast.LENGTH_SHORT).show()
            return
        }
        requestPublicAction(action, "accessibility", afterPanelClosed) { HandleAccessibilityService.execute(action) }
    }

    private fun requestPublicAction(action: Action, route: String, waitForWindows: Boolean = false, execute: () -> Boolean) {
        if (!busy.compareAndSet(false, true)) return
        val capture = action == Action.SCREENSHOT
        if (capture) {
            capturingScreen = true
            removeHandles()
        }
        val run = Runnable {
            if (destroyed) return@Runnable
            val start = SystemClock.elapsedRealtime()
            val code = if (canExecute(action) && runCatching(execute).getOrDefault(false)) 0 else -1
            recordAction(action, action.label, code, SystemClock.elapsedRealtime() - start, route)
            if (capture) {
                main.postDelayed({
                    capturingScreen = false
                    busy.set(false)
                    refreshHandles()
                }, if (code == 0) 500L else 0L)
            } else busy.set(false)
        }
        if (capture || waitForWindows) {
            // Let removal of the panel and its input focus reach WindowManager first.
            val choreographer = Choreographer.getInstance()
            choreographer.postFrameCallback { choreographer.postFrameCallback { run.run() } }
        } else run.run()
    }

    private fun recordAction(action: Action, labelRes: Int, code: Int, elapsed: Long, route: String) {
        val label = getString(labelRes)
        lastResult = if (code == 0) getString(R.string.gesture_action_requested, label, elapsed)
            else getString(R.string.gesture_action_failed, label, code, elapsed)
        Log.i("MinjjGesture", "action=${action.name} route=$route code=$code elapsedMs=$elapsed")
        if (code != 0) Toast.makeText(this, lastResult, Toast.LENGTH_SHORT).show()
    }

    private fun addQuickToolsTouchBlocker() {
        // Register below the handles so they keep receiving edge gestures when the blocker is enabled.
        val blocker = object : View(this) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_UP && event.flags and MotionEvent.FLAG_CANCELED == 0) {
                    closeQuickTools()
                }
                return true
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            alpha = 0f
            title = "Quick tools outside touch blocker"
        }
        if (runCatching { windows.addView(blocker, params) }.isSuccess) quickToolsTouchBlocker = blocker
    }

    private fun setQuickToolsTouchBlocking(enabled: Boolean): Boolean {
        val blocker = quickToolsTouchBlocker ?: return false
        val params = blocker.layoutParams as WindowManager.LayoutParams
        val previous = params.flags
        val notTouchable = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        params.flags = if (enabled) previous and notTouchable.inv() else previous or notTouchable
        params.alpha = if (enabled) 1f else 0f
        if (params.flags == previous) return true
        if (runCatching { windows.updateViewLayout(blocker, params) }.isSuccess) return true
        params.flags = previous
        params.alpha = if (previous and notTouchable == 0) 1f else 0f
        if (!enabled) {
            runCatching { windows.removeViewImmediate(blocker) }
            quickToolsTouchBlocker = null
        }
        return false
    }

    @SuppressLint("RtlHardcoded")
    private fun openQuickTools(handle: HandleView, startY: Float) {
        if (busy.get() || !actionAvailable(Action.QUICK_TOOLS)) return
        val side = handle.id.side
        removeCurve()
        val config = quickToolsSettings.read()
        val metrics = windows.currentWindowMetrics
        val handleWidth = dp(settings.handleWidth)
        val layout = QuickToolsLayout(
            metrics, resources.displayMetrics.density,
            leftHandleWidth = if (settings.handles(Side.LEFT).any(settings::enabled)) handleWidth else 0,
            rightHandleWidth = if (settings.handles(Side.RIGHT).any(settings::enabled)) handleWidth else 0
        )
        if (!layout.fits) {
            Toast.makeText(this, R.string.quick_tools_open_error, Toast.LENGTH_SHORT).show()
            return
        }
        val panelWidth = layout.width(config.widthDp)
        val anchor = startY.toInt() - metrics.bounds.top
        fun panelTop(height: Int) = (anchor - height / 2).coerceIn(layout.top, maxOf(layout.top, layout.bottom - height))
        val displayId = handle.display?.displayId ?: Display.DEFAULT_DISPLAY
        val actions = QuickToolsView.Actions(
            close = { closeQuickTools() },
            openWriteAccess = ::openWriteAccess,
            setSoundMode = ::setQuickToolsSoundMode,
            execute = ::executeQuickTool,
            launchFavorite = { execute(Action.LAUNCH_APP, target = it) },
            readBrightness = { brightnessControl.currentBrightness(displayId) },
            previewBrightness = { brightnessControl.preview(displayId, it) },
            commitBrightness = { value, settled -> brightnessControl.commit(displayId, value, settled) }
        )
        val view = QuickToolsView(this, config, layout, actions, sharedTorch = torch)
        view.measure(View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(layout.height, View.MeasureSpec.AT_MOST))
        val params = WindowManager.LayoutParams(panelWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            // Keep Back focus without becoming the IME target and dismissing the editor's keyboard.
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or if (side == Side.LEFT) Gravity.LEFT else Gravity.RIGHT
            x = if (side == Side.LEFT) layout.left else layout.right
            y = panelTop(view.measuredHeight)
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        view.addOnLayoutChangeListener { _, _, viewTop, _, viewBottom, _, _, _, _ ->
            val y = panelTop(viewBottom - viewTop)
            if (quickTools === view && params.y != y) {
                params.y = y
                windows.updateViewLayout(view, params)
            }
        }
        if (setQuickToolsTouchBlocking(true) && runCatching { windows.addView(view, params) }.isSuccess) {
            quickTools = view
            removeBottomHandle()
            handle.performActionHaptic()
        } else {
            setQuickToolsTouchBlocking(false)
            Toast.makeText(this, R.string.quick_tools_open_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun executeQuickTool(tool: QuickTool) {
        tool.systemToggle?.let {
            toggleQuickToolsSetting(it)
            return
        }
        tool.settingsAction?.let {
            val fallback = when (tool) {
                QuickTool.INTERNET -> Settings.ACTION_WIFI_SETTINGS
                QuickTool.HOTSPOT -> Settings.ACTION_WIRELESS_SETTINGS
                QuickTool.VOLUME_PANEL -> Settings.ACTION_SOUND_SETTINGS
                else -> null
            }
            openQuickToolsActivity(Intent(it), fallback?.let(::Intent))
            return
        }
        tool.action?.let {
            execute(it)
            closeQuickTools()
        }
    }

    private fun toggleQuickToolsSetting(toggle: QuickToolsSystemToggle) {
        val panel = quickTools ?: return
        if (!actionAvailable(Action.QUICK_TOOLS) || !busy.compareAndSet(false, true)) return
        worker.execute {
            var route = "android"
            val code = runCatching {
                val current = toggle.isEnabled(this) ?: return@runCatching -1
                fun waitForChange(timeout: Long): Boolean {
                    val deadline = SystemClock.uptimeMillis() + timeout
                    while (!destroyed && toggle.isEnabled(this) != !current && SystemClock.uptimeMillis() < deadline) {
                        SystemClock.sleep(50)
                    }
                    return toggle.isEnabled(this) == !current
                }
                val nativeChanged = toggle == QuickToolsSystemToggle.NIGHT && toggle.canSet(this) && runCatching {
                    getSystemService(UiModeManager::class.java).setNightMode(
                        if (current) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES)
                    waitForChange(250)
                }.getOrDefault(false)
                if (nativeChanged) return@runCatching 0
                val directResult = ShizukuDirectControl.setQuickToolsToggle(toggle, !current)
                if (directResult != null) {
                    route = "shizuku-direct"
                    return@runCatching if (directResult != 0) directResult else if (waitForChange(2_000)) 0 else -1
                }
                route = "shizuku"
                val remote = awaitShizuku(Action.QUICK_TOOLS) ?: return@runCatching -4
                val result = remote.setQuickToolsToggle(toggle.id, !current)
                if (result != 0) result else if (waitForChange(2_000)) 0 else -1
            }.getOrDefault(-1)
            main.post {
                busy.set(false)
                if (destroyed) return@post
                Log.i("MinjjGesture", "quickTool=${toggle.name} route=$route code=$code")
                if (code != 0) {
                    val message = if (code == -4) getString(R.string.gesture_shizuku_required)
                        else getString(R.string.quick_tools_change_error,
                            getString(QuickTool.entries.first { it.systemToggle == toggle }.label))
                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                } else if (quickTools === panel && toggle == QuickToolsSystemToggle.NIGHT) closeQuickTools()
            }
        }
    }

    private fun setQuickToolsSoundMode(mode: Int, onSettled: () -> Unit): Boolean {
        if (quickTools == null || !actionAvailable(Action.QUICK_TOOLS)) return false
        val request = SoundModeRequest(mode, onSettled)
        if (soundModeRequest != null) {
            soundModeRequest = request
            return true
        }
        if (!busy.compareAndSet(false, true)) return false
        soundModeRequest = request
        applyQuickToolsSoundMode(request)
        return true
    }

    private fun applyQuickToolsSoundMode(request: SoundModeRequest) {
        worker.execute {
            var route = "android"
            val error = runCatching {
                val notifications = getSystemService(NotificationManager::class.java)
                when {
                    destroyed || !canExecute(Action.QUICK_TOOLS) -> null
                    notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL ->
                        R.string.quick_tools_ringer_dnd_active
                    else -> {
                        // Public silent-mode writes may enter DND, so use the internal system path for silent.
                        val nativeChanged = request.mode != AudioManager.RINGER_MODE_SILENT && runCatching {
                            val audio = getSystemService(AudioManager::class.java)
                            audio.ringerMode = request.mode
                            audio.ringerMode == request.mode
                        }.getOrDefault(false)
                        if (nativeChanged) 0 else {
                            val directApplied = ShizukuDirectControl.setSoundMode(request.mode)
                            if (directApplied != null) {
                                route = "shizuku-direct"
                                if (directApplied) 0 else R.string.quick_tools_ringer_error
                            } else {
                                route = "shizuku"
                                val remote = awaitShizuku(Action.QUICK_TOOLS)
                                when {
                                    remote == null -> R.string.gesture_shizuku_required
                                    remote.setQuickToolsSoundMode(request.mode) -> 0
                                    else -> R.string.quick_tools_ringer_error
                                }
                            }
                        }
                    }
                }
            }.getOrDefault(R.string.quick_tools_ringer_error)
            main.post {
                Log.i("MinjjGesture", "soundMode=${request.mode} route=$route code=$error")
                val latest = soundModeRequest
                // Only the latest selection needs applying after the in-flight write.
                if (!destroyed && error == 0 && latest != null && latest.mode != request.mode) {
                    applyQuickToolsSoundMode(latest)
                    return@post
                }
                soundModeRequest = null
                busy.set(false)
                if (destroyed) return@post
                latest?.onSettled?.invoke()
                if (error != null && error != 0) {
                    Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun openWriteAccess() =
        openQuickToolsActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))

    private fun openQuickToolsActivity(intent: Intent, fallback: Intent? = null) {
        closeQuickTools {
            fun launch(target: Intent) = runCatching {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.isSuccess
            if (!launch(intent) && (fallback == null || !launch(fallback))) {
                Toast.makeText(this, R.string.quick_tools_launch_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun closeQuickTools(animate: Boolean = true, onClosed: () -> Unit = {}) {
        val view = quickTools
        if (view == null) {
            onClosed()
            return
        }
        if (animate && view.isClosing) return
        val remove = {
            if (quickTools === view) {
                quickTools = null
                runCatching { windows.removeViewImmediate(view) }
                setQuickToolsTouchBlocking(false)
                onClosed()
            }
        }
        if (animate) view.fadeOut(remove) else remove()
    }

    private fun canExecute(action: Action): Boolean {
        if (!power.isInteractive) return false
        if (!keyguard.isKeyguardLocked) return true
        return when (action) {
            Action.NONE, Action.BACK, Action.HOME, Action.NOTIFICATIONS, Action.QUICK_SETTINGS, Action.FLASHLIGHT -> true
            else -> false
        }
    }

    private fun actionAvailable(action: Action): Boolean {
        if (canExecute(action)) return true
        if (power.isInteractive) {
            Toast.makeText(this, R.string.gesture_unlock_required, Toast.LENGTH_SHORT).show()
        }
        return false
    }

    private fun awaitShizuku(action: Action): IInputBridge? {
        if (destroyed || !canExecute(action) || !ShizukuBridge.authorized()) return null
        if (bridge.remote == null) main.post { if (!destroyed) bridge.connect() }
        val deadline = SystemClock.uptimeMillis() + 2_000
        var remote = bridge.remote
        while (remote == null && !destroyed && canExecute(action) && ShizukuBridge.authorized() &&
            SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(25)
            remote = bridge.remote
        }
        return remote.takeIf { !destroyed && canExecute(action) && ShizukuBridge.authorized() }
    }

    private fun requestAction(
        action: Action,
        labelRes: Int = action.label,
        direct: (() -> Int?)? = null,
        request: (IInputBridge) -> Int
    ) {
        if (!ShizukuBridge.authorized()) {
            Toast.makeText(this, R.string.gesture_shizuku_required, Toast.LENGTH_SHORT).show()
            return
        }
        if (direct == null) bridge.connect()
        if (!busy.compareAndSet(false, true)) return
        worker.execute {
            val start = SystemClock.elapsedRealtime()
            var route = "shizuku"
            val code = runCatching {
                if (destroyed || !canExecute(action) || !ShizukuBridge.authorized()) {
                    -4
                } else {
                    val directCode = direct?.invoke()
                    if (directCode != null) {
                        route = "shizuku-direct"
                        directCode
                    } else {
                        awaitShizuku(action)?.let(request) ?: -4
                    }
                }
            }.getOrDefault(-1)
            val elapsed = SystemClock.elapsedRealtime() - start
            main.post {
                busy.set(false)
                if (!destroyed) recordAction(action, labelRes, code, elapsed, route)
            }
        }
    }
    private fun removeHandles() {
        closeQuickTools(animate = false)
        removeHandleWindows()
        quickToolsTouchBlocker?.let { runCatching { windows.removeViewImmediate(it) } }
        quickToolsTouchBlocker = null
    }

    private fun removeHandleWindows() {
        swipeConfirmation.clear()
        removeBottomHandle()
        removeSlideFeedback()
        tapRelayGeneration++
        tapRelayInProgress = false
        removeCurve()
        handles.forEach { it.cancelGesture(); runCatching { windows.removeViewImmediate(it) } }
        handles.clear()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); refreshHandles() }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        instance = null
        destroyed = true; running = false
        soundModeRequest = null
        removeHandles()
        brightnessControl.close()
        brightnessWorker.shutdown()
        torch.stop()
        if (receiverRegistered) unregisterReceiver(receiver)
        settings.prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        main.removeCallbacksAndMessages(null)
        val remote = edgeRequest?.remote ?: bridge.remote
        worker.execute {
            val restored = runCatching { remote?.releaseEdgeMode(edgeOwner) ?: true }.getOrDefault(false)
            if (!restored) lastResult = getString(R.string.edge_mode_unavailable)
            main.post { bridge.close() }
        }
        worker.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        GestureTileService.refresh(this)
        super.onDestroy()
    }
}
