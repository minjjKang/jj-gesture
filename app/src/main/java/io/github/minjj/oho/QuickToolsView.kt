package io.github.minjj.oho

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.DragEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

@SuppressLint("ViewConstructor")
internal class QuickToolsView(
    context: Context,
    config: QuickToolsConfig,
    layout: QuickToolsLayout,
    private val actions: Actions? = null,
    private val editing: Editing? = null,
    sharedTorch: TorchControl? = null
) : LinearLayout(context) {
    class Actions(
        val close: () -> Unit,
        val openWriteAccess: () -> Unit,
        val setSoundMode: (Int, () -> Unit) -> Boolean,
        val execute: (QuickTool) -> Unit,
        val launchFavorite: (String) -> Unit,
        val readBrightness: () -> Int?,
        val previewBrightness: (Int) -> Unit,
        val commitBrightness: (Int, (Boolean) -> Unit) -> Unit
    )

    class Editing(
        val addTools: () -> Unit,
        val editTool: (QuickTool) -> Unit,
        val moveTool: (QuickTool, QuickTool) -> Unit,
        val editSlider: (Int) -> Unit,
        val editFavorite: (String) -> Unit
    )

    private val panelContext = context.createConfigurationContext(Configuration().apply {
        uiMode = Configuration.UI_MODE_NIGHT_YES
    })
    private val ink = panelContext.getColor(R.color.settings_text)
    private val muted = panelContext.getColor(R.color.settings_caption)
    private val accent = panelContext.getColor(R.color.quick_tools_accent)
    private val onAccent = panelContext.getColor(R.color.quick_tools_on_accent)
    private val chipColor = panelContext.getColor(R.color.quick_tools_chip)
    private val rippleColor = panelContext.getColorStateList(R.color.quick_tools_ripple)
    private var dispatcher: OnBackInvokedDispatcher? = null
    private var backCallback: OnBackInvokedCallback? = null
    private var hadWindowFocus = false
    var isClosing = false
        private set
    private val controls = QuickToolsControls(context, config, actions?.openWriteAccess ?: {},
        actions?.setSoundMode ?: { _, _ -> false }, sharedTorch, ::showState,
        actions?.readBrightness, actions?.previewBrightness, actions?.commitBrightness)
    private val tiles = mutableMapOf<QuickTool, ControlButton>()
    private var brightness: Slider? = null
    private var volume: Slider? = null
    private var autoBrightness: ControlButton? = null
    private var soundMode: ControlButton? = null
    private val heightLimit = layout.height.coerceAtLeast(1)
    private val scale = layout.scale(config.widthDp)
    private val touchTarget = dp(QuickToolsLayout.TOUCH_TARGET_DP)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val spec = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED || height > heightLimit)
            MeasureSpec.makeMeasureSpec(heightLimit, MeasureSpec.AT_MOST)
            else heightMeasureSpec
        super.onMeasure(widthMeasureSpec, spec)
    }

    init {
        orientation = VERTICAL
        isFocusableInTouchMode = actions != null
        defaultFocusHighlightEnabled = false
        val padding = dp(QuickToolsLayout.HORIZONTAL_PADDING_DP)
        setPadding(padding, padding, padding, padding)
        background = rounded(panelContext.getColor(R.color.settings_surface), 18)
        clipToOutline = true
        elevation = dp(6).toFloat()

        val content = LinearLayout(context).apply { orientation = VERTICAL }
        addView(ScrollView(context).apply {
            isNestedScrollingEnabled = true
            addView(content)
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val columns = layout.columns(config.widthDp)
        val iconWidth = dp(TOOL_ICON_DP)
        val trackEndInset = if (config.tools.isEmpty()) dp(2) else (touchTarget - iconWidth) / 2

        if (config.brightness) {
            val button = sliderButton(R.string.quick_tools_auto_brightness, R.drawable.ic_qt_brightness,
                controls::toggleAutoBrightness)
            autoBrightness = button
            brightness = slider(content, R.string.quick_tools_brightness, button, 0, 0, trackEndInset, 1, 255, 130,
                onChange = { value, dragging ->
                    if (dragging) controls.previewBrightness(value) else controls.commitBrightness(value)
                },
                onStop = { value -> controls.commitBrightness(value) }
            )
        }
        if (config.volume) {
            val button = sliderButton(R.string.quick_tools_ringer_mode, R.drawable.ic_qt_volume, controls::cycleSoundMode)
            soundMode = button
            volume = slider(content, R.string.quick_tools_volume, button, 0, 0, trackEndInset, 0, 15, 8,
                onChange = { value, _ -> controls.setVolume(value) },
                onStop = { controls.refreshState() }
            )
        }
        val toolCount = config.tools.size
        val slotCount = toolCount + if (editing != null) 1 else 0
        for (first in 0 until slotCount step columns) {
            val row = LinearLayout(context)
            for (index in first until first + columns) {
                val alignment = when (index - first) {
                    0 -> Gravity.START
                    columns - 1 -> Gravity.END
                    else -> Gravity.CENTER_HORIZONTAL
                }
                when {
                    index < toolCount -> addTile(row, config.tools[index], alignment)
                    index == toolCount && editing != null -> addPlaceholder(row, editing.addTools, alignment)
                    else -> row.addView(View(context), LayoutParams(0, 1, 1f))
                }
            }
            content.addView(row, sectionParams(content))
        }
        for (target in config.favorites) {
            val favorite = TextView(context).apply {
                text = LauncherApps.label(context, target)
                setTextColor(ink)
                textSize = 15f
                gravity = Gravity.CENTER
                minHeight = touchTarget
                isFocusable = true
                background = RippleDrawable(rippleColor, rounded(chipColor, 12), null)
                setOnClickListener {
                    if (editing != null) editing.editFavorite(target) else actions?.launchFavorite?.invoke(target)
                }
            }
            content.addView(favorite, sectionParams(content))
        }
        if (editing == null && !config.brightness && !config.volume && toolCount == 0 && config.favorites.isEmpty()) {
            content.addView(label(R.string.quick_tools_empty_panel, 14f, muted), sectionParams(content))
        }
    }

    private fun addPlaceholder(row: LinearLayout, onClick: () -> Unit, alignment: Int) {
        val button = ControlButton(R.string.quick_tools_add, R.drawable.ic_qt_add, TOOL_ICON_DP, placeholder = true, alignment = alignment).apply {
            isFocusable = true
            setOnClickListener { onClick() }
            show(QuickToolsControls.Status())
        }
        row.addView(button, LayoutParams(0, touchTarget, 1f))
    }

    private fun addTile(row: LinearLayout, tool: QuickTool, alignment: Int) {
        val button = ControlButton(tool.label, tool.icon, TOOL_ICON_DP, alignment = alignment).apply {
            if (actions != null) {
                isFocusable = true
                setOnClickListener {
                    when (tool) {
                        QuickTool.ROTATION -> controls.toggleRotation()
                        QuickTool.FLASHLIGHT -> controls.toggleFlashlight()
                        QuickTool.SOUND_MODE -> controls.cycleSoundMode()
                        else -> actions.execute(tool)
                    }
                }
            }
            if (editing != null) {
                isFocusable = true
                setOnClickListener { editing.editTool(tool) }
                setOnLongClickListener { startToolDrag(tool) }
                setOnDragListener { view, event ->
                    val source = event.localState as? QuickTool ?: return@setOnDragListener false
                    when (event.action) {
                        DragEvent.ACTION_DRAG_ENTERED -> if (source != tool) view.background = rounded(chipColor, 12)
                        DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> view.background = null
                        DragEvent.ACTION_DROP -> if (source != tool) editing.moveTool(source, tool)
                    }
                    true
                }
            }
        }
        tiles[tool] = button
        button.show(QuickToolsControls.Status(if (tool.settingsAction != null) R.string.quick_tools_settings_shortcut else 0))
        row.addView(button, LayoutParams(0, touchTarget, 1f))
    }

    private fun View.startToolDrag(tool: Any) =
        startDragAndDrop(ClipData.newPlainText("", ""), DragShadowBuilder(this), tool, 0)

    private inner class ControlButton(
        label: Int,
        private val drawable: Int,
        diameter: Int,
        private val placeholder: Boolean = false,
        alignment: Int = Gravity.CENTER_HORIZONTAL
    ) : FrameLayout(context) {
        private val icon = ImageView(context).apply {
            setPadding(dp(7), dp(7), dp(7), dp(7))
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            isDuplicateParentStateEnabled = true
        }
        private var lastStatus: QuickToolsControls.Status? = null
        private var lastImage = 0
        private val fill = rounded(if (placeholder) Color.TRANSPARENT else chipColor, 24).apply {
            if (placeholder) setStroke(dp(1), muted, dp(3).toFloat(), dp(2).toFloat())
        }

        init {
            icon.background = RippleDrawable(rippleColor, fill,
                if (placeholder) rounded(Color.WHITE, 24) else null)
            contentDescription = context.getString(label)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(icon, FrameLayout.LayoutParams(dp(diameter), dp(diameter), alignment or Gravity.CENTER_VERTICAL).apply {
                val inset = (touchTarget - dp(diameter)) / 2
                if (alignment == Gravity.START) marginStart = inset
                if (alignment == Gravity.END) marginEnd = inset
            })
        }

        fun show(value: QuickToolsControls.Status, image: Int = drawable) {
            if (image != lastImage) {
                icon.setImageResource(image)
                lastImage = image
            }
            if (value == lastStatus) return
            lastStatus = value
            if (isClickable) isEnabled = editing != null || value.enabled
            val active = value.checked == true
            if (!placeholder) fill.setColor(if (active) accent else chipColor)
            icon.setColorFilter(when {
                placeholder -> ink
                active -> onAccent
                value.enabled -> ink
                else -> muted
            })
            stateDescription = describeState(value)
        }
    }

    private fun describeState(value: QuickToolsControls.Status): String? = when {
        value.label != 0 -> context.getString(value.label)
        value.checked == true -> context.getString(R.string.quick_tools_on)
        value.checked == false -> context.getString(R.string.quick_tools_off)
        else -> null
    }

    private inner class Slider(
        val bar: SeekBar,
        val note: TextView
    ) {
        var dragging = false
        private var lastStatus: QuickToolsControls.Status? = null
        private var lastPermission = false

        fun show(value: QuickToolsControls.Level, permission: Boolean = false) {
            if (!dragging) {
                if (bar.min != value.min || bar.max != value.max) {
                    bar.max = maxOf(bar.min, value.max)
                    bar.min = value.min
                    bar.max = value.max
                }
                if (bar.progress != value.value) bar.progress = value.value
            }
            if (value.status == lastStatus && permission == lastPermission) return
            lastStatus = value.status
            lastPermission = permission
            bar.isEnabled = actions != null && value.status.enabled
            bar.alpha = if (value.status.enabled) 1f else 0.45f
            note.visibility = if (value.status.label == 0) GONE else VISIBLE
            if (value.status.label != 0) {
                note.setText(if (permission) R.string.quick_tools_write_access else value.status.label)
            }
            note.isClickable = actions != null && permission
            note.isFocusable = note.isClickable
        }
    }

    private fun slider(
        parent: LinearLayout,
        title: Int,
        button: ControlButton,
        startInset: Int,
        endInset: Int,
        trackEndInset: Int,
        min: Int,
        max: Int,
        sample: Int,
        onChange: (Int, Boolean) -> Unit,
        onStop: (Int) -> Unit
    ): Slider {
        val isBrightness = title == R.string.quick_tools_brightness
        val trackRadius = SLIDER_TRACK_HEIGHT_DP / 2
        val section = LinearLayout(context).apply {
            orientation = VERTICAL
            if (editing != null) {
                contentDescription = context.getString(title)
                isFocusable = true
                setOnClickListener { editing.editSlider(title) }
                setOnLongClickListener { startToolDrag(title) }
            }
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(button, LayoutParams(touchTarget, touchTarget))
        val bar = SeekBar(context).apply {
            this.min = min
            this.max = max
            progress = sample
            minHeight = dp(SLIDER_TRACK_HEIGHT_DP)
            maxHeight = dp(SLIDER_TRACK_HEIGHT_DP)
            setPaddingRelative(dp(2), 0, trackEndInset, 0)
            progressDrawable = LayerDrawable(arrayOf(
                rounded(chipColor, trackRadius),
                ClipDrawable(rounded(accent, trackRadius), Gravity.START, ClipDrawable.HORIZONTAL)
            )).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
            thumb = null
            contentDescription = context.getString(title)
            isEnabled = false
        }
        row.addView(bar, LayoutParams(0, touchTarget, 1f))
        section.addView(row)
        val note = label(0, 13f, ink).apply {
            visibility = GONE
            minHeight = touchTarget
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            if (isBrightness && actions != null) {
                setOnClickListener { actions.openWriteAccess() }
            }
        }
        section.addView(note)
        parent.addView(section, sectionParams(parent).apply {
            marginStart = startInset
            marginEnd = endInset
        })
        return Slider(bar, note).also { slider ->
            if (actions != null) bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { slider.dragging = true }
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(progress, slider.dragging)
                }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    slider.dragging = false
                    onStop(bar.progress)
                }
            })
        }
    }

    private fun showState(state: QuickToolsControls.State) {
        brightness?.show(state.brightness, state.needsWriteAccess)
        volume?.show(state.volume)
        tiles[QuickTool.ROTATION]?.show(state.rotation)
        tiles[QuickTool.FLASHLIGHT]?.show(state.flashlight)
        autoBrightness?.show(state.autoBrightness)
        soundMode?.showSoundMode(state.soundMode)
        tiles[QuickTool.SOUND_MODE]?.showSoundMode(state.soundMode)
        state.systemToggles.forEach { (tool, status) -> tiles[tool]?.show(status) }
    }

    private fun ControlButton.showSoundMode(mode: QuickToolsControls.SoundMode?) {
        if (mode == null) {
            show(QuickToolsControls.Status(R.string.quick_tools_unavailable, enabled = false))
        } else {
            show(QuickToolsControls.Status(mode.label, checked = mode == QuickToolsControls.SoundMode.SOUND), mode.icon)
        }
    }

    private fun sliderButton(label: Int, icon: Int, click: () -> Unit) =
        ControlButton(label, icon, SLIDER_ICON_DP).apply {
            show(QuickToolsControls.Status())
            if (actions != null) {
                isFocusable = true
                setOnClickListener { click() }
            } else {
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }

    private fun label(res: Int, size: Float, color: Int) = TextView(context).apply {
        if (res != 0) setText(res)
        textSize = size
        setTextColor(color)
    }

    private fun sectionParams(parent: LinearLayout) = LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        if (parent.childCount > 0) topMargin = dp(4)
    }
    private fun rounded(color: Int, radius: Int) = roundedDrawable(color, dp(radius).toFloat())
    private fun dp(value: Int) = (value * resources.displayMetrics.density * scale).toInt()

    private companion object {
        const val TOOL_ICON_DP = 36
        const val SLIDER_ICON_DP = 30
        const val SLIDER_TRACK_HEIGHT_DP = SLIDER_ICON_DP
        const val FADE_DURATION_MS = 120L
    }

    fun fadeOut(onFinished: () -> Unit) {
        isClosing = true
        controls.stop()
        animate().cancel()
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() || alpha == 0f) {
            onFinished()
            return
        }
        animate().alpha(0f).setDuration(FADE_DURATION_MS)
            .setInterpolator(DecelerateInterpolator()).withEndAction(onFinished).start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE) controls.start()
        if (actions == null) return
        if (ValueAnimator.areAnimatorsEnabled()) {
            alpha = 0f
            animate().alpha(1f).setDuration(FADE_DURATION_MS)
                .setInterpolator(DecelerateInterpolator()).start()
        } else {
            alpha = 1f
        }
        requestFocus()
        if (Build.VERSION.SDK_INT >= 33) {
            dispatcher = findOnBackInvokedDispatcher()
            val callback = OnBackInvokedCallback { actions.close() }
            backCallback = callback
            dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow && !isClosing) {
            if (visibility == VISIBLE) controls.start() else controls.stop()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            hadWindowFocus = true
        } else if (hadWindowFocus && !isClosing) {
            // System surfaces such as the notification shade take focus from the panel.
            actions?.close?.invoke()
        }
    }

    override fun onDetachedFromWindow() {
        if (actions != null) animate().cancel()
        controls.stop()
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let { dispatcher?.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null
        dispatcher = null
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isClosing) return true
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isClosing) return true
        if (actions != null && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) actions.close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
