package io.github.minjj.oho

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
internal class QuickToolsEditor(
    context: Context,
    private val layout: QuickToolsLayout,
    private val settings: QuickToolsSettings,
    dropArea: LinearLayout,
    openWriteAccess: () -> Unit
) : LinearLayout(context) {
    private var config = settings.read()
    private val preview = FrameLayout(context).apply { setPadding(0, 0, 0, dp(40)) }
    private var panel: QuickToolsView? = null
    private var picker: QuickToolsPickerDialog? = null
    private val resizeHandle = ImageButton(context).apply {
        setImageResource(R.drawable.ic_qt_resize)
        setColorFilter(context.getColor(R.color.settings_text))
        contentDescription = context.getString(R.string.quick_tools_resize)
        val style = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
        background = style.getDrawable(0)
        style.recycle()
        setOnClickListener { chooseSize() }
    }
    private val permission = button(R.string.quick_tools_write_access)

    init {
        orientation = VERTICAL
        addView(preview, LayoutParams(layout.width(config.widthDp), WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        preview.clipToPadding = false
        preview.addView(resizeHandle, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = -dp(40)
        })
        bindResizeHandle()
        addView(button(R.string.favorite_add).apply {
            setOnClickListener {
                LauncherApps.choose(context) { target ->
                    update(config.copy(favorites = (config.favorites + target).distinct()))
                }
            }
        })
        addView(permission)
        dropArea.setOnDragListener { _, event ->
            val tool = event.localState
            if (tool !is QuickTool && tool != R.string.quick_tools_brightness && tool != R.string.quick_tools_volume) {
                return@setOnDragListener false
            }
            if (event.action == DragEvent.ACTION_DROP) {
                val panel = panel ?: return@setOnDragListener false
                val bounds = Rect(0, 0, panel.width, panel.height)
                dropArea.offsetDescendantRectToMyCoords(panel, bounds)
                if (bounds.contains(event.x.toInt(), event.y.toInt())) return@setOnDragListener false
                when (tool) {
                    is QuickTool -> removeTool(tool)
                    is Int -> removeSlider(tool)
                }
            }
            true
        }
        permission.setOnClickListener { openWriteAccess() }
        render()
    }

    fun refreshAvailability() {
        val saved = settings.read()
        if (saved != config) {
            config = saved
            render()
        } else {
            updatePermission()
        }
    }

    override fun onDetachedFromWindow() {
        picker?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun update(next: QuickToolsConfig) {
        if (next == config) return
        settings.save(next)
        config = next
        render()
    }

    private fun render() {
        renderPreview(config.widthDp)
        updatePermission()
    }

    private fun showPicker() {
        if (picker != null) return
        picker = QuickToolsPickerDialog(context, config, ::update).apply {
            setOnDismissListener { picker = null }
            show()
        }
    }

    private fun renderPreview(widthDp: Int) {
        val editing = QuickToolsView.Editing(
            addTools = ::showPicker,
            editTool = ::editTool,
            moveTool = ::moveTool,
            editSlider = ::editSlider,
            editFavorite = { target ->
                AlertDialog.Builder(context).setTitle(LauncherApps.label(context, target))
                    .setItems(arrayOf(context.getString(R.string.favorite_remove))) { _, _ ->
                        update(config.copy(favorites = config.favorites - target))
                    }.show()
            }
        )
        panel?.let { preview.removeView(it) }
        val width = layout.width(widthDp)
        preview.layoutParams = preview.layoutParams.apply { this.width = width }
        panel = QuickToolsView(context, config.copy(widthDp = widthDp), layout, editing = editing).also {
            preview.addView(it, 0, FrameLayout.LayoutParams(width, WRAP_CONTENT))
        }
        resizeHandle.stateDescription = context.getString(R.string.quick_tools_size_dp, widthDp)
    }

    @SuppressLint("ClickableViewAccessibility") // A click opens the equivalent size choices.
    private fun bindResizeHandle() {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var startX = 0f
        var draft = config.widthDp
        var dragging = false
        resizeHandle.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    draft = config.widthDp
                    dragging = false
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = event.rawX - startX
                    if (dragging || abs(delta) > slop) {
                        dragging = true
                        val direction = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1
                        // The preview is centered, so its trailing edge moves by half the width change.
                        val width = config.widthDp + direction * 2 * delta / resources.displayMetrics.density
                        val step = ((width - QuickToolsConfig.MIN_WIDTH_DP) / SIZE_STEP_DP).roundToInt()
                        val next = (QuickToolsConfig.MIN_WIDTH_DP + step * SIZE_STEP_DP)
                            .coerceIn(QuickToolsConfig.MIN_WIDTH_DP, QuickToolsConfig.MAX_WIDTH_DP)
                        if (next != draft) {
                            draft = next
                            renderPreview(draft)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) update(config.copy(widthDp = draft)) else view.performClick()
                    view.parent.requestDisallowInterceptTouchEvent(false)
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (draft != config.widthDp) renderPreview(config.widthDp)
                    view.parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            true
        }
    }

    private fun chooseSize() {
        val widths = (QuickToolsConfig.MIN_WIDTH_DP..QuickToolsConfig.MAX_WIDTH_DP step SIZE_STEP_DP).toList()
        AlertDialog.Builder(context).setTitle(R.string.quick_tools_resize)
            .setSingleChoiceItems(widths.map { context.getString(R.string.quick_tools_size_dp, it) }.toTypedArray(),
                widths.indexOf(config.widthDp)) { dialog, index ->
                dialog.dismiss()
                update(config.copy(widthDp = widths[index]))
            }.show()
    }

    private fun updatePermission() {
        val needsAccess = (config.brightness || QuickTool.ROTATION in config.tools) && !Settings.System.canWrite(context)
        permission.visibility = if (needsAccess) VISIBLE else GONE
    }

    private fun editTool(tool: QuickTool) {
        val index = config.tools.indexOf(tool)
        if (index < 0) return
        val options = buildList {
            if (index > 0) add(R.string.quick_tools_move_earlier to { moveTool(tool, config.tools[index - 1]) })
            if (index < config.tools.lastIndex) add(R.string.quick_tools_move_later to { moveTool(tool, config.tools[index + 1]) })
            add(R.string.quick_tools_remove to { removeTool(tool) })
        }
        AlertDialog.Builder(context).setTitle(tool.label)
            .setItems(options.map { context.getString(it.first) }.toTypedArray()) { _, item -> options[item].second() }
            .show()
    }

    private fun editSlider(title: Int) {
        AlertDialog.Builder(context).setTitle(title)
            .setItems(arrayOf(context.getString(R.string.quick_tools_remove))) { _, _ -> removeSlider(title) }
            .show()
    }

    private fun removeTool(tool: QuickTool) = update(config.copy(tools = config.tools - tool))

    private fun removeSlider(title: Int) = update(if (title == R.string.quick_tools_brightness) {
        config.copy(brightness = false)
    } else {
        config.copy(volume = false)
    })

    private fun moveTool(source: QuickTool, destination: QuickTool) {
        val tools = config.tools.toMutableList()
        val index = tools.indexOf(destination)
        if (index < 0 || source == destination || !tools.remove(source)) return
        tools.add(index, source)
        update(config.copy(tools = tools))
    }

    private fun button(res: Int) = Button(context).apply {
        setText(res)
        isAllCaps = false
        minimumHeight = dp(QuickToolsLayout.TOUCH_TARGET_DP)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val SIZE_STEP_DP = 8
    }
}
