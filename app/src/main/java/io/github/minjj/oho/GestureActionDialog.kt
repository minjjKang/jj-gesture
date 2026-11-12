package io.github.minjj.oho

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView

/** A single-choice action list with independent, accessible settings targets. */
internal class GestureActionDialog(
    context: Context,
    title: String,
    subtitle: String,
    choices: List<Choice>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) : Dialog(context) {
    data class Choice(val label: String, val detail: String = "", val configure: (() -> Unit)? = null)

    private val ink = context.getColor(R.color.settings_text)
    private val accent = context.getColor(R.color.settings_accent)
    private val muted = context.getColor(R.color.settings_caption)
    private val choiceTint = context.choiceButtonTint()
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(context.getColor(R.color.settings_surface), 16)
        clipToOutline = true
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setTitle(title)
        content.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
            isAccessibilityHeading = true
            setPadding(dp(20), dp(20), dp(20), dp(4))
        })
        content.addView(TextView(context).apply {
            text = subtitle
            textSize = 13f
            setTextColor(muted)
            setPadding(dp(20), 0, dp(20), dp(16))
        })
        divider()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        choices.forEachIndexed { index, choice ->
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            val radio = RadioButton(context).apply {
                text = choice.label
                textSize = 16f
                setTextColor(if (index == selectedIndex) accent else ink)
                isChecked = index == selectedIndex
                buttonTintList = choiceTint
                minHeight = dp(56)
                setPaddingRelative(dp(4), dp(8), dp(8), dp(8))
                background = ripple(context.getColor(R.color.settings_surface), 12)
                setOnClickListener {
                    onSelect(index)
                    dismiss()
                }
            }
            if (choice.detail.isNotEmpty()) {
                // Keep the entire label area a single selection and accessibility target.
                radio.text = android.text.SpannableString("${choice.label}\n${choice.detail}").apply {
                    setSpan(android.text.style.RelativeSizeSpan(0.75f), choice.label.length + 1, length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(muted), choice.label.length + 1, length, 0)
                }
            }
            line.addView(radio, LinearLayout.LayoutParams(0, -2, 1f))
            choice.configure?.let { configure ->
                line.addView(ImageButton(context).apply {
                    setImageResource(R.drawable.ic_action_settings)
                    setColorFilter(accent)
                    contentDescription = context.getString(R.string.gesture_action_configure, choice.label)
                    tooltipText = contentDescription
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = ripple(context.getColor(R.color.settings_preview), 24)
                    setOnClickListener { configure() }
                }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(4) })
            }
            list.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
        content.addView(ScrollView(context).apply {
            addView(list)
        }, LinearLayout.LayoutParams(-1, -2, 1f))
        divider()
        content.addView(LinearLayout(context).apply {
            gravity = Gravity.END
            setPadding(dp(12), dp(8), dp(12), dp(12))
            addView(context.dialogActionButton(R.string.quick_tools_picker_cancel, horizontalPaddingDp = 20) { cancel() })
        })
        setContentView(content)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.setDimAmount(0.4f)
        setCanceledOnTouchOutside(true)
        setOnShowListener {
            // Make the current choice visible even when it is near the end of the list.
            list.getChildAt(selectedIndex)?.let { selected ->
                selected.post { (list.parent as ScrollView).smoothScrollTo(0, selected.top - dp(56)) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        val width = (metrics.bounds.width() - insets.left - insets.right - dp(24)).coerceIn(1, dp(420))
        val availableHeight = (metrics.bounds.height() - insets.top - insets.bottom).coerceAtLeast(1)
        val maxHeight = (availableHeight * 0.8f).toInt().coerceAtLeast(1)
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        window?.setLayout(width, content.measuredHeight.coerceIn(1, maxHeight))
    }

    private fun divider() {
        content.addView(View(context).apply {
            setBackgroundColor(context.getColor(R.color.settings_divider))
        }, LinearLayout.LayoutParams(-1, dp(1)))
    }

    private fun rounded(color: Int, radius: Int) = roundedDrawable(color, dp(radius).toFloat())

    private fun ripple(color: Int, radius: Int) = RippleDrawable(
        ColorStateList.valueOf(context.getColor(R.color.quick_tools_ripple)),
        rounded(color, radius), null
    )

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
