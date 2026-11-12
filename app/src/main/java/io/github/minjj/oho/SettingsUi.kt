package io.github.minjj.oho

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Button

internal fun roundedDrawable(color: Int, radiusPx: Float) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radiusPx
}

internal fun Context.choiceButtonTint() = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
    intArrayOf(getColor(R.color.settings_accent), getColor(R.color.settings_caption))
)

internal fun Context.dialogActionButton(
    label: Int, primary: Boolean = false, horizontalPaddingDp: Int = 16, action: () -> Unit
) = Button(this).apply {
    fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    setText(label)
    isAllCaps = false
    minimumHeight = dp(48)
    setPadding(dp(horizontalPaddingDp), 0, dp(horizontalPaddingDp), 0)
    setTextColor(getColor(if (primary) R.color.settings_on_accent else R.color.settings_text))
    stateListAnimator = null
    val fill = roundedDrawable(
        getColor(if (primary) R.color.settings_accent else R.color.settings_surface), dp(24).toFloat()
    ).apply {
        if (!primary) setStroke(dp(1), getColor(R.color.settings_outline))
    }
    background = RippleDrawable(ColorStateList.valueOf(getColor(R.color.quick_tools_ripple)), fill, null)
    setOnClickListener { action() }
}
