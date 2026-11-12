package io.github.minjj.oho

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

@SuppressLint("ViewConstructor")
internal class SlideFeedbackView(context: Context, action: SlideAction) : LinearLayout(context) {
    private var lastPercent = -1
    private val value = TextView(context).apply {
        textSize = 22f
        setTextColor(context.getColor(R.color.settings_text))
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        minWidth = dp(58)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = roundedDrawable(context.getColor(R.color.settings_surface), dp(16).toFloat()).apply {
            setStroke(dp(1), context.getColor(R.color.settings_outline))
        }
        elevation = dp(8).toFloat()
        addView(ImageView(context).apply {
            setImageResource(if (action == SlideAction.BRIGHTNESS) R.drawable.ic_qt_brightness else R.drawable.ic_qt_volume)
            imageTintList = ColorStateList.valueOf(context.getColor(R.color.settings_accent))
            contentDescription = context.getString(action.label)
        }, LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(8) })
        addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun update(percent: Int) {
        if (lastPercent == percent) return
        lastPercent = percent
        value.text = context.getString(R.string.slide_percentage, percent)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
