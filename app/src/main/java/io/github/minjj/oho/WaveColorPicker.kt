package io.github.minjj.oho

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

internal fun showWaveColorPicker(context: Context, title: Int, initial: Int, onSave: (Int) -> Unit) {
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    fun rounded(color: Int, radius: Int) = roundedDrawable(color, dp(radius).toFloat())

    val dialogWidth = (context.resources.configuration.screenWidthDp - 24).coerceIn(1, 390)
    val pickerWidth = (dialogWidth - 80).coerceAtLeast(1)
    val ink = context.getColor(R.color.settings_text)
    val muted = context.getColor(R.color.settings_caption)
    val surface = context.getColor(R.color.gesture_wave_picker_surface)
    val dialog = Dialog(context).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        accessibilityPaneTitle = context.getString(title)
        setPadding(dp(20), dp(20), dp(20), dp(14))
    }
    val root = ScrollView(context).apply {
        background = rounded(surface, 26)
        clipToOutline = true
        addView(content)
    }

    val tabs = LinearLayout(context)
    content.addView(tabs)
    fun textButton(label: Int, row: LinearLayout, click: () -> Unit) = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = 14f
        setText(label)
        setTextColor(ink)
        isFocusable = true
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        setOnClickListener { click() }
        row.addView(this, LinearLayout.LayoutParams(0, dp(44), 1f))
    }

    val palette = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 5)
        clipToOutline = true
    }
    val hsv = FloatArray(3)
    Color.colorToHSV(initial, hsv)
    var rgb = initial or Color.BLACK
    var alpha = Color.alpha(initial)
    fun selectedColor() = (alpha shl 24) or (rgb and 0xFFFFFF)
    val spectrum = WaveColorGradient(context, hsv)
    val swatches = mutableMapOf<Int, View>()
    var markedSwatch: View? = null
    val opacityTrack = GradientDrawable().apply {
        orientation = GradientDrawable.Orientation.LEFT_RIGHT
        cornerRadius = dp(12).toFloat()
    }
    val trackBase = context.getColor(R.color.quick_tools_chip)
    var lastRgb: Int? = null
    fun refresh() {
        if (lastRgb != rgb) {
            lastRgb = rgb
            opacityTrack.colors = intArrayOf(trackBase, rgb)
            markedSwatch?.foreground = null
            markedSwatch?.isSelected = false
            markedSwatch = swatches[rgb]?.apply {
                foreground = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), if (Color.luminance(rgb) < .35f) Color.WHITE else Color.BLACK)
                }
                isSelected = true
            }
        }
        spectrum.invalidate()
    }

    val hues = listOf(0f, 30f, 60f, 110f, 150f, 180f, 210f, 240f, 270f, 300f)
    val tones = listOf(.35f to 1f, .57f to 1f, .77f to 1f, .91f to 1f, 1f to 1f,
        1f to .93f, 1f to .83f, 1f to .65f, 1f to .40f, 1f to .17f)
    tones.forEachIndexed { index, (saturation, brightness) ->
        val row = LinearLayout(context)
        palette.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        val gray = (255 * (9 - index) / 9)
        val colors = listOf(Color.rgb(gray, gray, gray)) +
            hues.map { Color.HSVToColor(floatArrayOf(it, saturation, brightness)) }
        for (color in colors) {
            val swatch = View(context).apply {
                contentDescription = "#%06X".format(color and 0xFFFFFF)
                setBackgroundColor(color)
                isFocusable = true
                setOnClickListener {
                    rgb = color
                    Color.colorToHSV(color, hsv)
                    refresh()
                }
            }
            swatches[color] = swatch
            row.addView(swatch, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    val picker = FrameLayout(context)
    val colorAreaHeight = pickerWidth * 10 / 11
    content.addView(picker, LinearLayout.LayoutParams(dp(pickerWidth + 24), dp(colorAreaHeight + 24)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        topMargin = dp(22)
        bottomMargin = dp(14)
    })
    picker.addView(palette, FrameLayout.LayoutParams(dp(pickerWidth), dp(colorAreaHeight), Gravity.CENTER))
    picker.addView(spectrum, FrameLayout.LayoutParams(-1, -1))

    fun slider(label: Int, value: Int, track: GradientDrawable, change: (Int) -> Unit): Pair<LinearLayout, SeekBar> {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        content.addView(row, LinearLayout.LayoutParams(dp(pickerWidth), dp(44)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        val barFrame = FrameLayout(context)
        row.addView(barFrame, LinearLayout.LayoutParams(0, -1, 1f))
        barFrame.addView(View(context).apply { background = track }, FrameLayout.LayoutParams(-1, dp(18), Gravity.CENTER))
        val percent = TextView(context).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setTextColor(muted)
        }
        row.addView(percent, LinearLayout.LayoutParams(dp(50), -1))
        val bar = SeekBar(context).apply {
            max = 255
            progressDrawable = null
            thumb = rounded(Color.WHITE, 10).apply { setSize(dp(14), dp(14)) }
            thumbOffset = 0
            setPadding(0, 0, 0, 0)
            contentDescription = context.getString(label)
        }
        barFrame.addView(bar, FrameLayout.LayoutParams(-1, -1))
        fun display(progress: Int) {
            percent.text = context.getString(R.string.gesture_wave_color_percent, (progress * 100f / 255).roundToInt())
            bar.stateDescription = percent.text
        }
        bar.progress = value
        display(value)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                display(progress)
                if (fromUser) change(progress)
            }
            override fun onStartTrackingTouch(view: SeekBar) = Unit
            override fun onStopTrackingTouch(view: SeekBar) = Unit
        })
        return row to bar
    }
    fun updateCustomColor() {
        rgb = Color.HSVToColor(hsv)
        refresh()
    }
    spectrum.onChange = ::updateCustomColor
    val (brightness, brightnessBar) = slider(R.string.gesture_wave_color_brightness, (hsv[2] * 255).roundToInt(),
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.BLACK, Color.WHITE)).apply {
            cornerRadius = dp(12).toFloat()
        }) {
        hsv[2] = it / 255f
        updateCustomColor()
    }
    slider(R.string.gesture_wave_color_opacity, alpha, opacityTrack) {
        alpha = it
    }

    fun showMode(useCustom: Boolean) {
        palette.visibility = if (useCustom) View.GONE else View.VISIBLE
        spectrum.visibility = if (useCustom) View.VISIBLE else View.GONE
        brightness.visibility = if (useCustom) View.VISIBLE else View.INVISIBLE
        brightnessBar.progress = (hsv[2] * 255).roundToInt()
        for (index in 0..1) {
            val tab = tabs.getChildAt(index) as TextView
            val selected = (index == 1) == useCustom
            tab.isSelected = selected
            tab.background = if (selected) rounded(context.getColor(R.color.quick_tools_chip), 22) else null
            tab.setTextColor(if (selected) ink else muted)
            tab.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
    }
    textButton(R.string.gesture_wave_color_standard, tabs) { showMode(false) }
    textButton(R.string.gesture_wave_color_custom, tabs) { showMode(true) }

    val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    content.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
    textButton(R.string.gesture_wave_color_cancel, actions) { dialog.dismiss() }.setTypeface(null, Typeface.BOLD)
    actions.addView(View(context).apply {
        setBackgroundColor(context.getColor(R.color.settings_outline))
    }, LinearLayout.LayoutParams(dp(1), dp(16)))
    textButton(R.string.gesture_wave_color_done, actions) {
        dialog.dismiss()
        onSave(selectedColor())
    }.setTypeface(null, Typeface.BOLD)

    showMode(false)
    refresh()
    dialog.setContentView(root)
    dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    dialog.show()
    dialog.window?.setLayout(dp(dialogWidth), WindowManager.LayoutParams.WRAP_CONTENT)
}

private class WaveColorGradient(context: Context, private val hsv: FloatArray) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wash = Paint()
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val inset = 12f * density
    private val markerHsv = FloatArray(3).apply { this[2] = 1f }
    var onChange: () -> Unit = {}

    init {
        contentDescription = context.getString(R.string.gesture_wave_color_spectrum)
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= inset * 2 || h <= inset * 2) return
        paint.shader = LinearGradient(inset, 0f, w - inset, 0f,
            intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
            null, Shader.TileMode.CLAMP)
        wash.shader = LinearGradient(0f, inset, 0f, h - inset, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val radius = 4f * density
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, paint)
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, wash)
        val x = inset + hsv[0] / 360f * (width - inset * 2)
        val y = inset + hsv[1] * (height - inset * 2)
        marker.color = Color.WHITE
        canvas.drawCircle(x, y, 10f * density, marker)
        markerHsv[0] = hsv[0]
        markerHsv[1] = hsv[1]
        marker.color = Color.HSVToColor(markerHsv)
        canvas.drawCircle(x, y, 7.5f * density, marker)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> hsv[0] = (hsv[0] - 5f).coerceAtLeast(0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> hsv[0] = (hsv[0] + 5f).coerceAtMost(359.99f)
            KeyEvent.KEYCODE_DPAD_UP -> hsv[1] = (hsv[1] - .05f).coerceAtLeast(0f)
            KeyEvent.KEYCODE_DPAD_DOWN -> hsv[1] = (hsv[1] + .05f).coerceAtMost(1f)
            else -> return super.onKeyDown(keyCode, event)
        }
        onChange()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE -> Unit
            MotionEvent.ACTION_UP -> performClick()
            MotionEvent.ACTION_CANCEL -> return true
            else -> return super.onTouchEvent(event)
        }
        hsv[0] = ((event.x - inset) / (width - inset * 2) * 360f).coerceIn(0f, 359.99f)
        hsv[1] = ((event.y - inset) / (height - inset * 2)).coerceIn(0f, 1f)
        onChange()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
