package io.github.minjj.oho

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.*
import io.github.minjj.oho.gesture.*
import rikka.shizuku.Shizuku
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        const val EDIT_QUICK_TOOLS = "io.github.minjj.oho.EDIT_QUICK_TOOLS"
        const val OPEN_CONNECTION_SETTINGS = "io.github.minjj.oho.OPEN_CONNECTION_SETTINGS"
        private const val SETTINGS_PAGE = "settings_page"
        private const val PAGE_HANDLE = "page_handle"
        private const val ANGLE_SIDE = "angle_side"
        private const val TOUCH_TARGET_DP = 48
        private const val MENU_TITLE_SP = 16f
        private const val MENU_CAPTION_SP = 12f
        private const val SWATCH_SIZE_DP = 14
        private const val SWATCH_GAP_DP = 8
        private const val MEASUREMENT_PREVIEW_MS = 1200L
        private const val NOTIFICATION_PERMISSION_REQUEST = 2
        private const val NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
        private const val BACKUP_DOCUMENT_REQUEST = 3
        private const val RESTORE_DOCUMENT_REQUEST = 4
    }

    private lateinit var bridge: ShizukuBridge
    private lateinit var settings: GestureSettings
    private lateinit var quickToolsSettings: QuickToolsSettings
    private var quickToolsEditor: QuickToolsEditor? = null
    private var pageHandle: HandleId? = null
    private var quickToolsReturnGesture: Gesture? = null
    private data class AngleDraft(var side: Side, val zones: MutableMap<Side, AngleZones>)
    private var angleDraft: AngleDraft? = null
    private lateinit var body: LinearLayout
    private data class ConnectionRowViews(val status: TextView, val description: TextView)
    private data class ConnectionStatusViews(
        val overlay: ConnectionRowViews,
        val accessibility: ConnectionRowViews,
        val shizuku: ConnectionRowViews,
        val writeSettings: ConnectionRowViews,
        val handleStatus: TextView
    )

    private var connectionStatus: ConnectionStatusViews? = null
    private var gestureUsageToggle: Switch? = null
    private var stopNotificationToggle: Switch? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private data class MeasurementPopup(val window: PopupWindow, val title: TextView, val ruler: GestureMeasurementRuler)
    private var measurementPopup: MeasurementPopup? = null
    private val hideMeasurement = Runnable { dismissMeasurement() }
    private val gestureUsageListener = CompoundButton.OnCheckedChangeListener { _, enabled ->
        setGestureUsage(enabled)
    }
    private var page = "home"
    private val handler = Handler(Looper.getMainLooper())
    private var startupAttempted = false
    private val backupWorker = Executors.newSingleThreadExecutor()
    private var backupBusy = false
    private val ink by lazy { getColor(R.color.settings_text) }
    private val detailAccent by lazy { getColor(R.color.settings_accent) }
    private val detailMuted by lazy { getColor(R.color.settings_caption) }
    private val refresh = object : Runnable {
        override fun run() {
            resumeRequestedHandles()
            updateStatus()
            handler.postDelayed(this, 1000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = GestureSettings(this)
        quickToolsSettings = QuickToolsSettings(this)
        bridge = ShizukuBridge(this) { runOnUiThread { updateStatus() } }
        val handle = savedInstanceState?.getString(PAGE_HANDLE)?.let { prefix ->
            Side.entries.flatMap(settings::handles).firstOrNull { it.prefix == prefix }
        }
        when (savedInstanceState?.getString(SETTINGS_PAGE)) {
            "quick_tools" -> editQuickTools(handle, savedInstanceState?.getString("action_direction")?.let {
                handle?.let { id -> Gesture(id.side, Direction.valueOf(it), savedInstanceState.getBoolean("action_long")) }
            })
            "connection" -> connection()
            "gestures" -> gestureOptions()
            "angles" -> angleEditor(savedInstanceState)
            "animation" -> animationSettings()
            "backup" -> backupSettings()
            "bottom" -> bottomSettings()
            "handle" -> if (handle != null) handle(handle) else home()
            "home" -> home()
            else -> when (intent.action) {
                EDIT_QUICK_TOOLS -> editQuickTools()
                OPEN_CONNECTION_SETTINGS -> connection()
                else -> home()
            }
        }
        bridge.start()
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { if (!backToSettings()) finish() }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == EDIT_QUICK_TOOLS && page != "quick_tools") editQuickTools()
        if (intent.action == OPEN_CONNECTION_SETTINGS && page != "connection") connection()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SETTINGS_PAGE, page)
        pageHandle?.let { outState.putString(PAGE_HANDLE, it.prefix) }
        quickToolsReturnGesture?.let {
            outState.putString("action_direction", it.direction.name)
            outState.putBoolean("action_long", it.long)
        }
        angleDraft?.let { draft ->
            outState.putString(ANGLE_SIDE, draft.side.name)
            for ((side, zones) in draft.zones) {
                outState.putIntArray("angle_${side.name}", intArrayOf(zones.upOuter, zones.upInner, zones.downInner, zones.downOuter))
            }
        }
    }
    private fun settingsRoot(backgroundColor: Int): LinearLayout {
        dismissMeasurement()
        pageHandle = null
        angleDraft = null
        quickToolsEditor = null
        quickToolsReturnGesture = null
        gestureUsageToggle = null
        stopNotificationToggle = null
        connectionStatus = null
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 35) {
                    val barMask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    val lightBackground = backgroundColor == getColor(R.color.settings_background) &&
                        nightMode != Configuration.UI_MODE_NIGHT_YES
                    view.windowInsetsController?.setSystemBarsAppearance(if (lightBackground) barMask else 0, barMask)
                }
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
    }

    private fun screen(
        title: String, subtitle: String = "", handleColor: Int? = null, horizontalPadding: Int = 12
    ): LinearLayout {
        val root = settingsRoot(getColor(R.color.settings_background))
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(TOUCH_TARGET_DP)
            setPadding(dp(horizontalPadding), 0, dp(horizontalPadding), 0)
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })
        if (page != "home") {
            header.addView(ImageButton(this).apply {
                setImageDrawable(getDrawable(R.drawable.ic_qt_back)?.mutate()?.apply { isAutoMirrored = true })
                setColorFilter(ink)
                contentDescription = getString(R.string.settings_navigate_back)
                setOnClickListener { backToSettings() }
                val style = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = style.getDrawable(0)
                style.recycle()
            }, LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP)))
        }
        text(header, title, 22f, handleColor).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setTypeface(typeface, Typeface.BOLD)
            isAccessibilityHeading = true
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(horizontalPadding), 0, dp(horizontalPadding), dp(16))
        }
        val scroll = ScrollView(this).apply {
            id = R.id.settings_scroll
            isFillViewport = true
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (subtitle.isNotEmpty()) text(body, subtitle, 14f)
        setContentView(root)
        return root
    }
    private fun home() {
        page = "home"
        screen(getString(R.string.app_name))
        val state = card()
        gestureUsageToggle = toggleMenuRow(
            state,
            title = getString(R.string.gesture_usage),
            detail = getString(R.string.gesture_connection_settings),
            toggleLabel = getString(R.string.gesture_usage),
            checked = OverlayService.running,
            openMenu = ::connection
        ).apply {
            setOnCheckedChangeListener(gestureUsageListener)
        }
        val handlesBySlot = Side.entries.flatMap(settings::handles).groupBy(HandleId::slot).toSortedMap()
        for (handles in handlesBySlot.values) {
            val group = card()
            handles.forEachIndexed { index, id ->
                if (index > 0) divider(group)
                handleRow(group, id)
            }
        }
        toggleMenuRow(card(), getString(R.string.bottom_handle), getString(R.string.bottom_summary),
            getString(R.string.bottom_handle), settings.bottomEnabled, openMenu = ::bottomSettings)
            .setOnCheckedChangeListener { _, enabled -> settings.bottomEnabled = enabled }
        if (settings.canAddHandlePair()) {
            row(card(), getString(R.string.handle_add), "") {
                settings.addHandlePair()
                home()
            }
        }
        row(card(), "제스처 설정", getString(R.string.gesture_options_summary)) { gestureOptions() }
        row(card(), getString(R.string.settings_backup_title), getString(R.string.settings_backup_summary)) {
            backupSettings()
        }
        updateStatus()
    }

    private fun bottomSettings() {
        page = "bottom"
        screen(getString(R.string.bottom_handle), getString(R.string.bottom_description))
        val geometry = card()
        toggle(geometry, getString(R.string.bottom_handle), settings.bottomEnabled) { settings.bottomEnabled = it }
        slider(geometry, getString(R.string.bottom_width), 20, 100, settings.bottomWidthPercent, "%") {
            settings.bottomWidthPercent = it
        }
        slider(geometry, getString(R.string.bottom_height), 10, 50, settings.bottomHeightDp, "dp") {
            settings.bottomHeightDp = it
        }
        val actions = card()
        for (gesture in BottomGesture.entries) {
            val title = getString(when (gesture) {
                BottomGesture.UP -> R.string.bottom_up
                BottomGesture.UP_HOLD -> R.string.bottom_hold
                BottomGesture.LEFT -> R.string.bottom_left
                BottomGesture.RIGHT -> R.string.bottom_right
            })
            if (gesture != BottomGesture.UP) divider(actions)
            val choices = GestureSettings.bottomActions
            row(actions, title, getString(settings.bottomAction(gesture).label)) {
                GestureActionDialog(this, title, getString(R.string.bottom_handle),
                    choices.map { GestureActionDialog.Choice(getString(it.label)) },
                    choices.indexOf(settings.bottomAction(gesture))) { index ->
                    settings.setBottomAction(gesture, choices[index])
                    bottomSettings()
                }.show()
            }
        }
    }

    private fun backupSettings() {
        page = "backup"
        screen(getString(R.string.settings_backup_title))
        text(body, getString(R.string.settings_backup_description), 14f)
        val group = card()
        row(group, getString(R.string.settings_backup_save), getString(R.string.settings_backup_save_detail)) {
            val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            openBackupDocument(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "minjj-gesture-settings-$date.json")
            }, BACKUP_DOCUMENT_REQUEST)
        }
        divider(group)
        row(group, getString(R.string.settings_backup_restore), getString(R.string.settings_backup_restore_detail)) {
            if (backupBusy) {
                toast(getString(R.string.settings_backup_busy))
            } else {
                AlertDialog.Builder(this)
                    .setTitle(R.string.settings_backup_restore)
                    .setMessage(R.string.settings_backup_restore_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.settings_backup_select_file) { _, _ ->
                        openBackupDocument(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                        }, RESTORE_DOCUMENT_REQUEST)
                    }.show()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openBackupDocument(intent: Intent, request: Int) {
        if (backupBusy) {
            toast(getString(R.string.settings_backup_busy))
            return
        }
        runCatching { startActivityForResult(intent, request) }
            .onFailure { toast(getString(R.string.settings_backup_picker_unavailable)) }
    }

    @Deprecated("Activity result API for the platform Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != BACKUP_DOCUMENT_REQUEST && requestCode != RESTORE_DOCUMENT_REQUEST) return
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (backupBusy) return
        backupBusy = true
        val restoring = requestCode == RESTORE_DOCUMENT_REQUEST
        backupWorker.execute {
            val result = runCatching {
                val backup = SettingsBackup(this)
                if (restoring) {
                    val snapshot = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        backup.decode(SettingsBackup.read(it))
                    } ?: throw IOException("Cannot open backup")
                    backup.restore(snapshot)
                    OverlayService.onSettingsRestored()
                } else {
                    val json = backup.encode()
                    val output = contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Cannot create backup")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                }
            }
            handler.post {
                backupBusy = false
                if (!isDestroyed && !isFinishing) {
                    val message = when {
                        result.isSuccess && restoring -> R.string.settings_backup_restore_success
                        result.isSuccess -> R.string.settings_backup_save_success
                        restoring && result.exceptionOrNull() is IllegalArgumentException -> R.string.settings_backup_invalid
                        restoring -> R.string.settings_backup_restore_failed
                        else -> R.string.settings_backup_save_failed
                    }
                    toast(getString(message))
                    if (result.isSuccess && restoring) backupSettings()
                }
            }
        }
    }
    private fun setGestureUsage(enabled: Boolean) {
        if (!enabled) {
            OverlayService.stop(this)
        } else if (!OverlayService.ready(this)) {
            toast(getString(R.string.gesture_connection_required))
            connection()
        } else if (!OverlayService.start(this)) {
            toast(getString(R.string.gesture_start_failed))
            updateStatus()
        }
    }

    private fun resumeRequestedHandles() {
        if (!OverlayService.ready(this)) {
            startupAttempted = false
        } else if (!startupAttempted) {
            startupAttempted = true
            OverlayService.resumeIfRequested(this)
        }
    }

    private fun handleRow(parent: LinearLayout, id: HandleId) {
        fun actions(long: Boolean) = Direction.entries.joinToString(" · ") {
            getString(settings.action(id, Gesture(id.side, it, long)).label)
        }
        val longActions = if (settings.longGesturesEnabled(id)) actions(true)
            else getString(R.string.long_gestures_disabled)
        toggleMenuRow(
            parent,
            title = id.title,
            detail = getString(R.string.handle_gesture_summary, actions(false), longActions),
            toggleLabel = getString(R.string.handle_enabled, id.title),
            checked = settings.enabled(id),
            handleColor = id.color,
            openMenu = { handle(id) }
        ).setOnCheckedChangeListener { _, enabled ->
            settings.setEnabled(id, enabled)
        }
    }
    @SuppressLint("RtlHardcoded") // Handle previews follow the physical edge.
    private fun handle(id: HandleId) {
        val side = id.side
        page = "handle"
        screen(id.title, "방향마다 자주 사용하는 동작을 지정하세요.", id.color)
        pageHandle = id
        for (long in listOf(false, true)) {
            val group = if (long) {
                val container = card()
                val enabled = settings.longGesturesEnabled(id)
                val actionRows = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = if (enabled) View.VISIBLE else View.GONE
                }
                toggle(container, getString(R.string.long_gestures), enabled) {
                    settings.setLongGesturesEnabled(id, it)
                    actionRows.visibility = if (it) View.VISIBLE else View.GONE
                }.apply {
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                }
                container.addView(actionRows)
                divider(actionRows)
                actionRows
            } else card(getString(R.string.short_gestures))
            for(direction in Direction.entries) {
                val g=Gesture(side,direction,long)
                val label = gestureLabel(g)
                val action = settings.action(id, g)
                val detail = if (action == Action.LAUNCH_APP) settings.appTarget(id, g)?.let {
                    LauncherApps.label(this, it)
                } ?: getString(R.string.app_missing) else getString(action.label)
                row(group, label, detail) {
                    showGestureActions(id, g)
                }
                if(direction!=Direction.DOWN) divider(group)
            }
        }
        val geometry = card("크기와 위치")
        if (settings.separateLandscape && settings.landscape) text(geometry, getString(R.string.landscape_editing), 13f)
        val showPreview = !OverlayService.running || !settings.enabled(id)
        text(geometry, getString(R.string.shared_geometry_description), 13f)
        if (showPreview) {
            text(geometry, getString(R.string.handle_preview_description), 13f)
        } else {
            text(geometry, getString(R.string.handle_edge_input_description), 13f)
        }
        val metrics = windowManager.currentWindowMetrics
        val insets = metrics.windowInsets.handleAreaInsets()
        val available = (metrics.bounds.height() - insets.top - insets.bottom).coerceAtLeast(0)
        val display = windowManager.maximumWindowMetrics
        val displayInsets = display.windowInsets.handleAreaInsets()
        val displayHeight = display.bounds.height() - displayInsets.top - displayInsets.bottom
        val maxHeight = kotlin.math.ceil(displayHeight / resources.displayMetrics.density).toInt()
            .coerceIn(GestureSettings.MIN_HANDLE_HEIGHT_DP, GestureSettings.MAX_HANDLE_HEIGHT_DP)
        val preview = if (showPreview) {
            View(this).apply {
                setBackgroundColor(id.overlayColor)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                addContentView(this, FrameLayout.LayoutParams(0, 0))
            }
        } else null
        fun updatePreview() {
            if (preview == null) return
            val height = dp(settings.height(id)).coerceAtMost(available)
            val width = dp(settings.handleWidth)
            val origin = IntArray(2)
            (preview.parent as? View)?.getLocationOnScreen(origin) ?: return
            val x = if (side == Side.LEFT) metrics.bounds.left + insets.left
                else metrics.bounds.right - insets.right - width
            val y = metrics.bounds.top + insets.top + (available - height) * settings.position(id) / 100
            preview.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = x - origin[0]
                topMargin = y - origin[1]
            }
        }
        preview?.post { updatePreview() }
        slider(geometry, getString(R.string.handle_height), GestureSettings.MIN_HANDLE_HEIGHT_DP,
            maxHeight, settings.height(id).coerceAtMost(maxHeight), "dp", live = true) {
            settings.setHeight(id, it)
            updatePreview()
        }
        slider(geometry, getString(R.string.handle_position), 0, 100, settings.position(id), "%", live = true) {
            settings.setPosition(id, it)
            updatePreview()
        }
    }
    private fun gestureOptions() {
        page = "gestures"
        val root = screen("제스처 설정")
        val distanceArrow = GestureDistanceArrow()
        val distancePreview = { _: SeekBar, value: Int, dragging: Boolean ->
            if (dragging) {
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                val y = windowManager.currentWindowMetrics.bounds.centerY() - location[1]
                distanceArrow.setBounds(0, y - dp(12), dp(value), y + dp(12))
                root.overlay.add(distanceArrow)
                distanceArrow.invalidateSelf()
            } else {
                root.overlay.remove(distanceArrow)
            }
        }
        val shortGestures = sectionCard(R.string.short_gestures)
        row(shortGestures, getString(R.string.angle_title), "") { angleEditor() }
        divider(shortGestures)
        slider(shortGestures, getString(R.string.gesture_distance), 24, 96, settings.distance, "dp",
            preview = distancePreview) { settings.distance = it }

        val longGestures = sectionCard(R.string.long_gestures)
        toggle(
            longGestures, getString(R.string.instant_long_gesture), settings.instantLongGesture,
            detail = getString(R.string.instant_long_gesture_description)
        ) { settings.instantLongGesture = it }
        divider(longGestures)
        slider(longGestures, getString(R.string.gesture_hold_time), 200, 800, settings.hold, "ms", step = 10) {
            settings.hold = it
        }
        divider(longGestures)
        slider(longGestures, getString(R.string.slide_gesture_hold_time), 200, 800, settings.slideHold, "ms", step = 10) {
            settings.slideHold = it
        }
        divider(longGestures)
        slider(longGestures, getString(R.string.long_gesture_distance), 70, 192,
            settings.longDistance, "dp", preview = distancePreview) { settings.longDistance = it }

        val vibration = sectionCard(R.string.gesture_vibration)
        toggle(vibration, getString(R.string.gesture_vibration_enabled), settings.haptics) { settings.haptics = it }
        divider(vibration)
        toggle(vibration, getString(R.string.gesture_fast_vibration), settings.fastVibration,
            detail = getString(R.string.gesture_fast_vibration_description)) { settings.fastVibration = it }
        divider(vibration)
        var lastVibrationPreview = 0L
        slider(
            vibration, getString(R.string.gesture_vibration_strength), 0, 100,
            settings.vibrationStrength, "%",
            preview = { _, strength, dragging ->
                val now = android.os.SystemClock.uptimeMillis()
                if (!dragging || now - lastVibrationPreview >= 80) {
                    GestureHaptics.play(this, strength)
                    lastVibrationPreview = now
                }
            }
        ) { settings.vibrationStrength = it }

        val handleDisplay = sectionCard(R.string.gesture_handle_display)
        row(handleDisplay, getString(R.string.gesture_wave_style), "") {
            animationSettings()
        }
        divider(handleDisplay)
        toggle(handleDisplay, getString(R.string.gesture_show_handles), settings.showHandles,
            detail = getString(R.string.gesture_show_handles_description)) {
            settings.showHandles = it
        }
        divider(handleDisplay)
        toggle(handleDisplay, getString(R.string.gesture_show_action_label), settings.showActionLabel) {
            settings.showActionLabel = it
        }
        divider(handleDisplay)
        slider(handleDisplay, getString(R.string.shared_handle_width), 8, 32, settings.handleWidth, "dp", live = true,
            preview = { _, value, dragging ->
                if (!OverlayService.running || Side.entries.none { side -> settings.handles(side).any(settings::enabled) }) {
                    showMeasurement(value, dragging)
                }
            }) { settings.handleWidth = it }

        val advanced = sectionCard(R.string.gesture_advanced)
        toggle(advanced, getString(R.string.separate_landscape), settings.separateLandscape,
            getString(R.string.landscape_hint)) { settings.separateLandscape = it }
        toggle(advanced, getString(R.string.pause_ime), settings.pauseOnKeyboard) { settings.pauseOnKeyboard = it }
        toggle(advanced, getString(R.string.landscape_confirm), settings.confirmInLandscape,
            getString(R.string.confirm_hint)) { settings.confirmInLandscape = it }
        row(advanced, getString(R.string.previous_exclude),
            getString(R.string.excluded_count, settings.excludedPackages.size)) {
            LauncherApps.chooseExclusions(this, settings.excludedPackages) {
                settings.excludedPackages = it
                gestureOptions()
            }
        }
        divider(advanced)
        toggle(
            advanced, getString(R.string.fit_keyboard), settings.fitKeyboard,
            detail = getString(R.string.fit_keyboard_description)
        ) { settings.fitKeyboard = it }
        divider(advanced)
        val extended = toggle(
            advanced, getString(R.string.edge_mode_title), settings.extendedEdgeMode,
            detail = getString(R.string.edge_mode_description)
        )
        divider(advanced)
        val suppress = toggle(
            advanced, getString(R.string.edge_mode_suppress_title), settings.suppressSystemBack,
            detail = getString(R.string.edge_mode_suppress_description)
        ) {
            settings.suppressSystemBack = it
        }
        suppress.isEnabled = settings.extendedEdgeMode
        extended.setOnCheckedChangeListener { _, enabled ->
            settings.extendedEdgeMode = enabled
            suppress.isEnabled = enabled
        }

    }

    private fun animationSettings() {
        page = "animation"
        screen(getString(R.string.gesture_wave_style))
        val group = card()
        val style = settings.waveStyle
        fun colorRow(label: Int, color: Int, change: (WaveStyle, Int) -> WaveStyle) {
            row(group, getString(label), "#%08X".format(color), handleColor = color) {
                showWaveColorPicker(this, label, color) { selected ->
                    settings.waveStyle = change(settings.waveStyle, selected)
                    animationSettings()
                }
            }
            divider(group)
        }
        colorRow(R.string.gesture_wave_fill, style.fillColor) { current, color -> current.copy(fillColor = color) }
        colorRow(R.string.gesture_wave_border, style.borderColor) { current, color -> current.copy(borderColor = color) }
        colorRow(R.string.gesture_wave_arrow_color, style.arrowColor) { current, color -> current.copy(arrowColor = color) }
        slider(group, getString(R.string.gesture_wave_border_width), 0, 4, style.borderWidthDp, "dp") {
            settings.waveStyle = settings.waveStyle.copy(borderWidthDp = it)
        }
        divider(group)
        row(group, getString(R.string.gesture_wave_reset), "") {
            settings.waveStyle = settings.defaultWaveStyle
            animationSettings()
        }
    }

    private fun angleEditor(savedState: Bundle? = null) {
        page = "angles"
        val root = settingsRoot(getColor(R.color.angle_background)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        root.addView(TextView(this).apply {
            setText(R.string.angle_title)
            setTextColor(getColor(R.color.angle_label))
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(12)
            bottomMargin = dp(10)
        })
        val reset = angleButton(R.string.angle_reset)
        root.addView(reset, LinearLayout.LayoutParams(-2, -2))
        val zonesBySide = Side.entries.associateWith { side ->
            savedState?.getIntArray("angle_${side.name}")?.let { (upOuter, upInner, downInner, downOuter) ->
                AngleZones(upOuter, upInner, downInner, downOuter)
            } ?: settings.angles(side)
        }.toMutableMap()
        val selectedSide = if (savedState?.getString(ANGLE_SIDE) == Side.RIGHT.name) Side.RIGHT else Side.LEFT
        val draft = AngleDraft(selectedSide, zonesBySide).also { angleDraft = it }
        val diagram = FrameLayout(this)
        root.addView(diagram, LinearLayout.LayoutParams(-1, 0, 1f))
        val fan = AngleFanView(this) { zones -> draft.zones[draft.side] = zones }
        diagram.addView(fan, FrameLayout.LayoutParams(-1, -1))
        val switchSide = ImageButton(this).apply {
            setColorFilter(getColor(R.color.angle_label))
            setImageResource(R.drawable.ic_angle_chevron)
            background = InsetDrawable(anglePill(R.color.angle_handle), dp(6))
            scaleType = ImageView.ScaleType.CENTER
        }
        val switchPosition = FrameLayout.LayoutParams(dp(48), dp(48))
        diagram.addView(switchSide, switchPosition)
        diagram.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val available = ((bottom - top - switchSide.height) / 2).coerceAtLeast(0)
            switchSide.translationY = minOf(dp(48), available).toFloat()
        }

        fun showSide() {
            val left = draft.side == Side.LEFT
            fan.show(draft.side, draft.zones.getValue(draft.side))
            switchSide.rotation = if (left) 0f else 180f
            switchSide.contentDescription = getString(if (left) R.string.angle_show_right else R.string.angle_show_left)
            switchPosition.gravity = Gravity.CENTER_VERTICAL or (if (left) Gravity.END else Gravity.START)
            switchPosition.marginStart = dp(12)
            switchPosition.marginEnd = dp(12)
            switchSide.layoutParams = switchPosition
        }

        switchSide.setOnClickListener {
            draft.side = if (draft.side == Side.LEFT) Side.RIGHT else Side.LEFT
            showSide()
        }
        reset.setOnClickListener {
            draft.zones[draft.side] = AngleZones()
            showSide()
        }

        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER }
        root.addView(footer, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
            bottomMargin = dp(28)
            marginStart = dp(16)
            marginEnd = dp(16)
        })
        val cancel = angleButton(R.string.angle_cancel)
        val confirm = angleButton(R.string.angle_confirm)
        footer.addView(cancel, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
        footer.addView(confirm, LinearLayout.LayoutParams(-2, -2))
        cancel.setOnClickListener { gestureOptions() }
        confirm.setOnClickListener {
            settings.setAngles(draft.zones)
            gestureOptions()
        }
        showSide()
        setContentView(root)
    }

    private fun angleButton(label: Int): Button = Button(this).apply {
        setText(label)
        isAllCaps = false
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(getColor(R.color.angle_label))
        minimumWidth = dp(120)
        minimumHeight = dp(TOUCH_TARGET_DP)
        setPadding(dp(22), dp(8), dp(22), dp(8))
        background = anglePill(R.color.angle_button)
    }

    private fun anglePill(color: Int) = RippleDrawable(
        ColorStateList.valueOf(getColor(R.color.angle_ripple)),
        GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(getColor(color))
        },
        null
    )

    private fun gestureLabel(gesture: Gesture): String {
        val label = getString(when (gesture.direction) {
            Direction.STRAIGHT -> R.string.gesture_direction_straight
            Direction.UP -> R.string.gesture_direction_up
            Direction.DOWN -> R.string.gesture_direction_down
        })
        return if (gesture.side == Side.RIGHT) label.replace('→', '←').replace('↗', '↖').replace('↘', '↙') else label
    }

    private fun showGestureActions(id: HandleId, gesture: Gesture) {
        val actions = Action.entries.filter {
            it != Action.SLIDE || (gesture.long && gesture.direction == Direction.STRAIGHT)
        }
        lateinit var dialog: GestureActionDialog
        val choices = actions.map { action ->
            GestureActionDialog.Choice(
                getString(action.label),
                when (action) {
                    Action.SLIDE -> getString(settings.slideAction(id).label)
                    Action.BACK, Action.RECENTS, Action.NOTIFICATIONS, Action.QUICK_SETTINGS, Action.SCREENSHOT ->
                        getString(R.string.action_accessibility_detail)
                    Action.MENU -> getString(if (Build.VERSION.SDK_INT >= 36)
                        R.string.action_accessibility_detail else R.string.action_shizuku_detail)
                    Action.FORWARD, Action.PREVIOUS_APP, Action.ROTATE_RIGHT -> getString(R.string.action_shizuku_detail)
                    else -> ""
                },
                when (action) {
                    Action.SLIDE -> ({
                        dialog.dismiss()
                        showSlideActions(id, gesture)
                    })
                    Action.QUICK_TOOLS -> ({
                        dialog.dismiss()
                        editQuickTools(id, gesture)
                    })
                    else -> null
                }
            )
        }
        dialog = GestureActionDialog(this, getString(R.string.gesture_action_title),
            getString(R.string.gesture_action_context, id.title,
                getString(if (gesture.long) R.string.long_gestures else R.string.short_gestures), gestureLabel(gesture)),
            choices, actions.indexOf(settings.action(id, gesture))) { index ->
            if (actions[index] == Action.LAUNCH_APP) {
                LauncherApps.choose(this) { target ->
                    settings.setAppTarget(id, gesture, target)
                    handle(id)
                }
            } else {
                settings.setAction(id, gesture, actions[index])
                handle(id)
            }
        }
        dialog.show()
    }

    private fun showSlideActions(id: HandleId, gesture: Gesture) {
        val actions = SlideAction.entries.filter { it != SlideAction.NONE }
        val dialog = GestureActionDialog(this, getString(R.string.slide_gesture), getString(R.string.slide_action_hint),
            actions.map { GestureActionDialog.Choice(getString(it.label)) },
            actions.indexOf(settings.slideAction(id))) { index ->
            settings.setSlideAction(id, actions[index])
        }
        dialog.setOnDismissListener { if (!isFinishing && !isDestroyed) showGestureActions(id, gesture) }
        dialog.show()
    }

    private fun editQuickTools(parent: HandleId? = null, returnGesture: Gesture? = null) {
        page = "quick_tools"
        screen(getString(R.string.quick_tools_title), getString(R.string.quick_tools_editor_hint),
            horizontalPadding = QuickToolsLayout.MARGIN_DP)
        pageHandle = parent
        quickToolsReturnGesture = returnGesture
        val layout = QuickToolsLayout(windowManager.currentWindowMetrics, resources.displayMetrics.density)
        quickToolsEditor = QuickToolsEditor(this, layout, quickToolsSettings, body) {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }.also { editor ->
            body.addView(editor, LinearLayout.LayoutParams(layout.width(QuickToolsConfig.MAX_WIDTH_DP), -2).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
            })
        }
    }

    private fun exitQuickTools() {
        val parent = pageHandle
        val gesture = quickToolsReturnGesture
        if (parent == null) home() else handle(parent)
        if (parent != null && gesture != null) showGestureActions(parent, gesture)
    }

    private fun backToSettings(): Boolean = when (page) {
        "home" -> false
        "angles", "animation" -> { gestureOptions(); true }
        "quick_tools" -> { exitQuickTools(); true }
        else -> { home(); true }
    }
    private fun connection() {
        page = "connection"
        screen(getString(R.string.gesture_connection_settings))
        val group = card()
        val overlayStatus = connectionRow(group, R.string.connection_overlay, R.string.connection_overlay_detail) {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        divider(group)
        val accessibilityStatus = connectionRow(group, R.string.connection_accessibility, R.string.connection_accessibility_detail) {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        divider(group)
        val shizukuHelp = ImageButton(this).apply {
            setImageResource(R.drawable.ic_help)
            setColorFilter(ink)
            contentDescription = getString(R.string.connection_shizuku_help)
            val style = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = style.getDrawable(0)
            style.recycle()
            setOnClickListener {
                open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/guide/setup/")))
            }
        }
        val shizukuStatus = connectionRow(group, R.string.connection_shizuku, R.string.connection_shizuku_detail, shizukuHelp) {
            when {
                !Shizuku.pingBinder() -> toast(getString(R.string.connection_shizuku_start_prompt))
                !ShizukuBridge.authorized() -> if (!bridge.requestPermission()) {
                    toast(getString(R.string.accessibility_shizuku_permission_denied))
                }
                else -> bridge.connect()
            }
        }
        divider(group)
        val writeSettingsStatus = connectionRow(
            group, R.string.connection_write_settings, R.string.connection_write_settings_detail
        ) {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        divider(group)
        stopNotificationToggle = toggle(
            group,
            getString(R.string.stop_notification_permission),
            stopNotificationAllowed(),
            getString(R.string.stop_notification_permission_detail)
        ).apply {
            setOnClickListener {
                isChecked = stopNotificationAllowed()
                changeStopNotificationPermission()
            }
        }
        connectionStatus = ConnectionStatusViews(overlayStatus, accessibilityStatus, shizukuStatus, writeSettingsStatus, text(body, "", 13f))
        body.addView(Space(this), LinearLayout.LayoutParams(-1, dp(12), 1f))
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        text(body, getString(R.string.app_device_info, version, Build.MODEL, Build.VERSION.RELEASE), 12f)
        updateStatus()
    }

    private fun stopNotificationAllowed(): Boolean =
        notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(OverlayService.STOP_NOTIFICATION_CHANNEL)?.importance !=
            NotificationManager.IMPORTANCE_NONE

    private fun changeStopNotificationPermission() {
        if (notifications.areNotificationsEnabled()) {
            OverlayService.createStopNotificationChannel(this)
            open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, OverlayService.STOP_NOTIFICATION_CHANNEL))
            return
        }
        val preferences = getPreferences(MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!preferences.getBoolean(NOTIFICATION_PERMISSION_REQUESTED, false) ||
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            preferences.edit().putBoolean(NOTIFICATION_PERMISSION_REQUESTED, true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
        } else {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun connectionRow(
        parent: LinearLayout, title: Int, detail: Int, help: ImageButton? = null, click: () -> Unit
    ): ConnectionRowViews {
        val line = menuItem(LinearLayout.HORIZONTAL, click)
        parent.addView(line)
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        line.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        text(labels, getString(title), MENU_TITLE_SP, verticalPadding = 0)
        val description = rowDescription(labels, getString(detail))
        if (help != null) line.addView(help, LinearLayout.LayoutParams(dp(TOUCH_TARGET_DP), dp(TOUCH_TARGET_DP)))
        val status = text(line, "", 13f, verticalPadding = 0).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) }
        }
        return ConnectionRowViews(status, description)
    }

    private fun ConnectionRowViews.update(statusText: Int, detailText: Int) {
        val statusLabel = getString(statusText)
        val descriptionLabel = getString(detailText)
        if (status.text != statusLabel) status.text = statusLabel
        if (description.text != descriptionLabel) description.text = descriptionLabel
    }

    private fun updateStatus() {
        val running = OverlayService.running
        gestureUsageToggle?.let { control ->
            if (control.isChecked != running) {
                control.setOnCheckedChangeListener(null)
                control.isChecked = running
                control.setOnCheckedChangeListener(gestureUsageListener)
            }
        }
        val status = connectionStatus ?: return
        status.writeSettings.update(
            if (Settings.System.canWrite(this)) R.string.connection_allowed else R.string.connection_permission_needed,
            R.string.connection_write_settings_detail
        )
        status.overlay.update(
            if (Settings.canDrawOverlays(this)) R.string.connection_allowed else R.string.connection_permission_needed,
            R.string.connection_overlay_detail
        )
        status.accessibility.update(
            if (HandleAccessibilityService.connected) R.string.connection_allowed else R.string.connection_optional,
            R.string.connection_accessibility_detail
        )
        val shizukuState = when {
            !Shizuku.pingBinder() -> R.string.connection_shizuku_start_needed
            !ShizukuBridge.authorized() -> R.string.connection_permission_needed
            bridge.connected || OverlayService.shizukuConnected -> R.string.connection_shizuku_connected
            else -> R.string.connection_shizuku_ready
        }
        status.shizuku.update(
            shizukuState,
            when (shizukuState) {
                R.string.connection_shizuku_start_needed -> R.string.connection_shizuku_start_prompt
                R.string.connection_permission_needed -> R.string.connection_shizuku_permission_detail
                R.string.connection_shizuku_connected -> R.string.connection_shizuku_active
                else -> R.string.connection_shizuku_ready_detail
            }
        )
        val footer = getString(R.string.connection_footer,
            getString(if (running) R.string.connection_handles_running else R.string.connection_handles_stopped),
            OverlayService.lastResult)
        if (status.handleStatus.text != footer) status.handleStatus.text = footer
    }
    private fun sectionCard(title: Int): LinearLayout {
        text(body, getString(title), 14f).apply {
            setTextColor(detailMuted)
            setTypeface(typeface, Typeface.BOLD)
            setPaddingRelative(dp(12), 0, dp(12), dp(6))
            isAccessibilityHeading = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        }
        return card(topMarginDp = 0)
    }

    private fun card(title: String? = null, topMarginDp: Int = 8): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(2), dp(12), dp(2))
        background = roundedDrawable(getColor(R.color.settings_surface), dp(16).toFloat())
        body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(topMarginDp) })
        if (title != null) {
            text(this, title, 15f, verticalPadding = 6).apply {
                setTypeface(typeface, Typeface.BOLD)
                isAccessibilityHeading = true
            }
            divider(this)
        }
    }
    private fun text(
        parent: LinearLayout,
        value: String,
        size: Float,
        handleColor: Int? = null,
        verticalPadding: Int = 4
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(ink)
        includeFontPadding = false
        setPadding(0, dp(verticalPadding), 0, dp(verticalPadding))
        parent.addView(this)
        if (handleColor != null) {
            val swatch = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(handleColor)
                setBounds(0, 0, dp(SWATCH_SIZE_DP), dp(SWATCH_SIZE_DP))
            }
            setCompoundDrawablesRelative(swatch, null, null, null)
            compoundDrawablePadding = dp(SWATCH_GAP_DP)
        }
    }
    private fun row(parent: LinearLayout, title: String, detail: String, handleColor: Int? = null, click: () -> Unit): LinearLayout {
        val box = menuItem(LinearLayout.VERTICAL, click)
        rowLabels(box, title, detail, handleColor)
        parent.addView(box)
        return box
    }

    private fun menuItem(direction: Int, click: () -> Unit) = LinearLayout(this).apply {
        orientation = direction
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        minimumHeight = dp(TOUCH_TARGET_DP)
        isFocusable = true
        setOnClickListener { click() }
        val style = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        foreground = style.getDrawable(0)
        style.recycle()
    }

    private fun rowLabels(box: LinearLayout, title: String, detail: String, handleColor: Int?) {
        text(box, title, MENU_TITLE_SP, handleColor, verticalPadding = 0)
        if (detail.isNotEmpty()) {
            val captionInset = if (handleColor == null) 0 else dp(SWATCH_SIZE_DP) + dp(SWATCH_GAP_DP)
            rowDescription(box, detail, captionInset)
        }
    }

    private fun rowDescription(box: LinearLayout, detail: String, startPadding: Int = 0) =
        text(box, detail, MENU_CAPTION_SP, verticalPadding = 0).apply {
            setPaddingRelative(startPadding, dp(2), 0, 0)
            setTextColor(detailMuted)
        }
    private fun toggleMenuRow(
        parent: LinearLayout,
        title: String,
        detail: String,
        toggleLabel: String,
        checked: Boolean,
        handleColor: Int? = null,
        openMenu: () -> Unit
    ): Switch {
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        parent.addView(line)
        row(line, title, detail, handleColor, openMenu).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        line.addView(View(this).apply { setBackgroundColor(getColor(R.color.settings_outline)) },
            LinearLayout.LayoutParams(dp(1), dp(24)).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            })
        return toggle(line, "", checked).apply {
            contentDescription = toggleLabel
            minimumWidth = dp(TOUCH_TARGET_DP)
        }
    }
    private fun divider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(getColor(R.color.settings_divider)) },
            LinearLayout.LayoutParams(-1, dp(1)))
    }
    private fun toggle(
        parent: LinearLayout, label: String, checked: Boolean, detail: String = "",
        save: ((Boolean) -> Unit)? = null
    ): Switch {
        val control = Switch(this).apply {
            text = label
            textSize = MENU_TITLE_SP
            setTextColor(ink)
            minimumHeight = dp(TOUCH_TARGET_DP)
            isChecked = checked
            if (detail.isNotEmpty()) {
                val captionStart = label.length + 1
                text = SpannableString("$label\n$detail").apply {
                    setSpan(RelativeSizeSpan(MENU_CAPTION_SP / MENU_TITLE_SP), captionStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(detailMuted), captionStart, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                setPaddingRelative(0, dp(6), 0, dp(6))
                setLineSpacing(dp(2).toFloat(), 1f)
                switchPadding = dp(12)
                if (page == "gestures") {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
            }
            if (save != null) setOnCheckedChangeListener { _, enabled -> save(enabled) }
        }
        parent.addView(control)
        return control
    }
    private fun slider(
        parent: LinearLayout, label: String, min: Int, max: Int, current: Int, unit: String,
        step: Int = 1, live: Boolean = false, preview: ((SeekBar, Int, Boolean) -> Unit)? = null, save: (Int) -> Unit
    ) {
        val title=text(parent,getString(R.string.slider_value,label,current,unit),15f)
        val firstValue = min
        val tickCount = (max - min) / step
        var trackingTouch = false
        parent.addView(SeekBar(this).apply {
            this.max = tickCount
            progress = (current - firstValue) / step
            keyProgressIncrement = 1
            contentDescription=label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    val setting = firstValue + value * step
                    title.text=getString(R.string.slider_value,label,setting,unit)
                    if (fromUser && (live || !trackingTouch)) save(setting)
                    if (fromUser) preview?.invoke(bar, setting, trackingTouch)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {
                    trackingTouch = true
                    preview?.invoke(bar, firstValue + progress * step, true)
                }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    trackingTouch = false
                    val setting = firstValue + progress * step
                    if (!live) save(setting)
                    preview?.invoke(bar, setting, false)
                }
            })
        },LinearLayout.LayoutParams(-1,dp(TOUCH_TARGET_DP)))
    }
    private fun showMeasurement(value: Int, dragging: Boolean) {
        if (!body.isAttachedToWindow) return
        handler.removeCallbacks(hideMeasurement)
        val preview = measurementPopup ?: run {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply {
                    setColor(getColor(R.color.settings_preview))
                    setStroke(dp(1), getColor(R.color.settings_outline))
                    cornerRadius = dp(16).toFloat()
                }
            }
            val title = text(content, "", 15f)
            val ruler = GestureMeasurementRuler()
            content.addView(ruler, LinearLayout.LayoutParams(-1, dp(24)))
            val popup = PopupWindow(content, dp(208), -2, false).apply {
                isTouchable = false
                elevation = dp(8).toFloat()
            }
            MeasurementPopup(popup, title, ruler).also { measurementPopup = it }
        }
        preview.title.text = getString(R.string.gesture_width_preview, value)
        preview.ruler.show(value)
        if (!preview.window.isShowing) {
            val bottom = windowManager.currentWindowMetrics.windowInsets.handleAreaInsets().bottom
            preview.window.showAtLocation(body, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, bottom + dp(12))
        }
        if (!dragging) handler.postDelayed(hideMeasurement, MEASUREMENT_PREVIEW_MS)
    }

    private fun dismissMeasurement() {
        handler.removeCallbacks(hideMeasurement)
        measurementPopup?.window?.dismiss()
        measurementPopup = null
    }

    private inner class GestureDistanceArrow : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = detailAccent
            strokeWidth = dp(4).toFloat()
            strokeCap = Paint.Cap.ROUND
        }

        override fun draw(canvas: Canvas) {
            val y = bounds.exactCenterY()
            val tip = bounds.right - paint.strokeWidth / 2
            val head = dp(8).toFloat()
            canvas.drawLine(bounds.left.toFloat(), y, tip, y, paint)
            canvas.drawLine(tip - head, y - head, tip, y, paint)
            canvas.drawLine(tip - head, y + head, tip, y, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    @SuppressLint("ViewConstructor")
    private inner class GestureMeasurementRuler : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = detailAccent
            strokeWidth = dp(2).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private var span = 0f
        fun show(value: Int) {
            span = value * resources.displayMetrics.density
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val left = (width - span) / 2f
            val right = left + span
            val center = height / 2f
            val tick = dp(5).toFloat()
            canvas.drawLine(left, center, right, center, paint)
            canvas.drawLine(left, center - tick, left, center + tick, paint)
            canvas.drawLine(right, center - tick, right, center + tick, paint)
        }
    }
    private fun dp(value: Int)=(value*resources.displayMetrics.density).toInt()
    private fun open(intent: Intent) { runCatching { startActivity(intent) }.onFailure { toast("열 수 있는 앱이 없습니다.") } }
    private fun toast(value: String) { Toast.makeText(this,value,Toast.LENGTH_LONG).show() }
    // Android 13+ uses the registered OnBackInvokedCallback; this path supports API 30-32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Suppress("DEPRECATION") override fun onBackPressed() { if (!backToSettings()) super.onBackPressed() }
    override fun onStart() {
        super.onStart()
        OverlayService.onSettingsScreenVisibilityChanged(true)
    }

    override fun onStop() {
        OverlayService.onSettingsScreenVisibilityChanged(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        stopNotificationToggle?.isChecked = stopNotificationAllowed()
        quickToolsEditor?.refreshAvailability()
        startupAttempted = false
        handler.post(refresh)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATION_PERMISSION_REQUEST) {
            stopNotificationToggle?.isChecked = stopNotificationAllowed()
        }
    }
    override fun onPause() {
        handler.removeCallbacks(refresh)
        dismissMeasurement()
        super.onPause()
    }
    override fun onDestroy() {
        backupWorker.shutdown()
        bridge.close()
        super.onDestroy()
    }
}

