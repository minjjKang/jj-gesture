package io.github.minjj.oho

import android.view.WindowInsets
import android.view.WindowMetrics

internal class QuickToolsLayout(
    metrics: WindowMetrics,
    private val density: Float,
    leftHandleWidth: Int = 0,
    rightHandleWidth: Int = 0
) {
    companion object {
        const val MARGIN_DP = 12
        const val HORIZONTAL_PADDING_DP = 4
        const val TOUCH_TARGET_DP = 48
    }

    private fun dp(value: Int) = (value * density).toInt()
    private val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.mandatorySystemGestures()
    )
    private val ime = metrics.windowInsets.getInsets(WindowInsets.Type.ime()).bottom
    private val margin = dp(MARGIN_DP)
    private val handleInsets = metrics.windowInsets.handleAreaInsets()
    val left = maxOf(insets.left + margin, handleInsets.left + leftHandleWidth)
    val right = maxOf(insets.right + margin, handleInsets.right + rightHandleWidth)
    val top = insets.top + margin
    val bottom = metrics.bounds.height() - maxOf(ime, insets.bottom) - margin
    val height = bottom - top
    private val availableWidth = (metrics.bounds.width() - left - right).coerceAtLeast(1)
    val fits = availableWidth >= dp(120) && height >= dp(96)

    fun width(widthDp: Int) = minOf(availableWidth, dp(widthDp))

    fun scale(widthDp: Int) = (width(widthDp).toFloat() / dp(QuickToolsConfig.MIN_WIDTH_DP)).coerceAtLeast(1f)

    fun columns(widthDp: Int) =
        ((width(widthDp) - 2 * dp(HORIZONTAL_PADDING_DP)) / dp(TOUCH_TARGET_DP)).coerceIn(1, 4)
}
