package io.github.minjj.oho

import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal class QuickToolsPickerDialog(
    context: Context,
    config: QuickToolsConfig,
    onConfirm: (QuickToolsConfig) -> Unit
) : Dialog(context) {
    private val surface = context.getColor(R.color.settings_surface)
    private val ink = context.getColor(R.color.settings_text)
    private val choiceTint = context.choiceButtonTint()

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setTitle(R.string.quick_tools_add)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(surface, 16)
            clipToOutline = true
        }
        content.addView(TextView(context).apply {
            setText(R.string.quick_tools_add)
            textSize = 20f
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
            isAccessibilityHeading = true
            setPadding(dp(16), dp(16), dp(16), dp(12))
        })
        divider(content)

        val choices = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
        }
        val brightness = choice(choices, R.string.quick_tools_brightness, config.brightness)
        val volume = choice(choices, R.string.quick_tools_volume, config.volume)
        val tools = (config.tools + QuickTool.entries).distinct().associateWith { tool ->
            choice(choices, tool.label, tool in config.tools, toolDetail(tool))
        }
        content.addView(ScrollView(context).apply {
            addView(choices, MATCH_PARENT, WRAP_CONTENT)
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        divider(content)
        val footer = LinearLayout(context).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        footer.addView(context.dialogActionButton(R.string.quick_tools_picker_cancel) { cancel() })
        footer.addView(context.dialogActionButton(R.string.quick_tools_picker_confirm, primary = true) {
            onConfirm(config.copy(
                brightness = brightness.isChecked,
                volume = volume.isChecked,
                tools = tools.keys.filter { tools.getValue(it).isChecked }
            ))
            dismiss()
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        content.addView(footer)

        setContentView(content)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.setDimAmount(0.4f)
        setCanceledOnTouchOutside(true)
    }

    override fun onStart() {
        super.onStart()
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        val width = metrics.bounds.width() - insets.left - insets.right - dp(24)
        val height = metrics.bounds.height() - insets.top - insets.bottom - dp(24)
        window?.setLayout(width.coerceIn(1, dp(420)), height.coerceIn(1, dp(620)))
    }

    private fun choice(parent: LinearLayout, label: Int, checked: Boolean, detail: Int = 0): CheckBox {
        if (parent.childCount > 0) divider(parent)
        return CheckBox(context).apply {
            text = choiceLabel(label, detail)
            textSize = 16f
            setTextColor(ink)
            isChecked = checked
            buttonTintList = choiceTint
            minHeight = dp(QuickToolsLayout.TOUCH_TARGET_DP)
            setPaddingRelative(dp(4), dp(6), dp(8), dp(6))
            parent.addView(this, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun choiceLabel(label: Int, detail: Int): CharSequence {
        val title = context.getString(label)
        if (detail == 0) return title
        return SpannableString("$title\n${context.getString(detail)}").apply {
            setSpan(RelativeSizeSpan(0.8f), title.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(context.getColor(R.color.settings_caption)),
                title.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun toolDetail(tool: QuickTool): Int = when {
        tool == QuickTool.ROTATION && !Settings.System.canWrite(context) -> R.string.quick_tools_permission_needed
        tool == QuickTool.FLASHLIGHT &&
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) -> R.string.quick_tools_no_flash
        tool.settingsAction != null -> R.string.quick_tools_settings_shortcut
        else -> 0
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(context).apply { setBackgroundColor(context.getColor(R.color.settings_divider)) },
            MATCH_PARENT, dp(1))
    }

    private fun rounded(color: Int, radius: Int) = roundedDrawable(color, dp(radius).toFloat())

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
