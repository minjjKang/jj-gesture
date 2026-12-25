package io.github.minjj.oho

import android.content.Context
import android.provider.Settings

enum class QuickTool(
    val label: Int,
    val icon: Int,
    val settingsAction: String? = null,
    val action: Action? = null,
    val systemToggle: QuickToolsSystemToggle? = null
) {
    BACK(R.string.quick_tool_back, R.drawable.ic_qt_back, action = Action.BACK),
    HOME(R.string.quick_tool_home, R.drawable.ic_qt_home, action = Action.HOME),
    RECENTS(R.string.quick_tool_recents, R.drawable.ic_qt_recents, action = Action.RECENTS),
    NOTIFICATIONS(R.string.quick_tools_notifications, R.drawable.ic_qt_notifications, action = Action.NOTIFICATIONS),
    QUICK_SETTINGS(R.string.quick_tools_settings, R.drawable.ic_qt_settings, action = Action.QUICK_SETTINGS),
    ROTATION(R.string.quick_tool_rotation, R.drawable.ic_qt_rotation),
    FLASHLIGHT(R.string.quick_tool_flashlight, R.drawable.ic_qt_flashlight),
    VOLUME_PANEL(R.string.quick_tool_volume_panel, R.drawable.ic_qt_volume, Settings.Panel.ACTION_VOLUME),
    INTERNET(R.string.quick_tool_internet, R.drawable.ic_qt_internet, Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
    BLUETOOTH(R.string.quick_tool_bluetooth, R.drawable.ic_qt_bluetooth, Settings.ACTION_BLUETOOTH_SETTINGS),
    HOTSPOT(R.string.quick_tool_hotspot, R.drawable.ic_qt_hotspot, "android.settings.TETHER_SETTINGS"),
    WIFI(R.string.quick_tool_wifi, R.drawable.ic_qt_internet, systemToggle = QuickToolsSystemToggle.WIFI),
    SOUND_MODE(R.string.quick_tools_ringer_mode, R.drawable.ic_qt_volume),
    NIGHT_MODE(R.string.quick_tool_night_mode, R.drawable.ic_qt_night, systemToggle = QuickToolsSystemToggle.NIGHT),
    COLOR_INVERSION(R.string.quick_tool_color_inversion, R.drawable.ic_qt_inversion,
        systemToggle = QuickToolsSystemToggle.INVERSION),
    FORWARD(R.string.gesture_action_forward, R.drawable.ic_qt_forward, action = Action.FORWARD),
    AIRPLANE_MODE(R.string.quick_tool_airplane, R.drawable.ic_qt_airplane,
        systemToggle = QuickToolsSystemToggle.AIRPLANE),
    MENU(R.string.gesture_action_menu, R.drawable.ic_qt_menu, action = Action.MENU),
    ALL_APPS(R.string.gesture_action_all_apps, R.drawable.ic_qt_all_apps, action = Action.ALL_APPS),
    PREVIOUS_APP(R.string.gesture_action_previous_app, R.drawable.ic_qt_previous_app, action = Action.PREVIOUS_APP),
    SCREENSHOT(R.string.gesture_action_screenshot, R.drawable.ic_qt_screenshot, action = Action.SCREENSHOT),
    ROTATE_RIGHT(R.string.gesture_action_rotate_right, R.drawable.ic_qt_rotate_right, action = Action.ROTATE_RIGHT),
    MEDIA_PREVIOUS(R.string.media_previous, android.R.drawable.ic_media_previous, action = Action.MEDIA_PREVIOUS),
    MEDIA_PLAY_PAUSE(R.string.media_play_pause, android.R.drawable.ic_media_play, action = Action.MEDIA_PLAY_PAUSE),
    MEDIA_NEXT(R.string.media_next, android.R.drawable.ic_media_next, action = Action.MEDIA_NEXT)
}

data class QuickToolsConfig(
    val tools: List<QuickTool> = listOf(
        QuickTool.BACK, QuickTool.HOME, QuickTool.RECENTS, QuickTool.NOTIFICATIONS, QuickTool.QUICK_SETTINGS
    ),
    val brightness: Boolean = false,
    val volume: Boolean = true,
    val widthDp: Int = DEFAULT_WIDTH_DP,
    val favorites: List<String> = emptyList()
) {
    // Keep the theme field readable by older builds.
    fun encode(): String = listOf(tools.joinToString(",") { it.name }, brightness, volume, "SYSTEM")
        .joinToString("|") + "|" + favorites.joinToString(",")

    companion object {
        const val MIN_WIDTH_DP = 224
        const val DEFAULT_WIDTH_DP = 272
        const val MAX_WIDTH_DP = 360

        fun decode(encoded: String?): QuickToolsConfig {
            val parts = encoded?.split('|') ?: return QuickToolsConfig()
            if (parts.size !in 4..5) return QuickToolsConfig()
            val tools = parts[0].split(',').mapNotNull { id ->
                QuickTool.entries.find { it.name == id }
            }.distinct()
            return QuickToolsConfig(
                tools,
                parts[1].toBooleanStrictOrNull() ?: false,
                parts[2].toBooleanStrictOrNull() ?: true,
                favorites = parts.getOrNull(4).orEmpty().split(',').filter(LauncherApps::validTarget).distinct()
            )
        }
    }
}

class QuickToolsSettings(context: Context) {
    internal val prefs = context.getSharedPreferences("quick_tools", Context.MODE_PRIVATE)

    fun read(): QuickToolsConfig = QuickToolsConfig.decode(prefs.getString("layout", null)).copy(
        widthDp = prefs.getInt("width_dp", QuickToolsConfig.DEFAULT_WIDTH_DP)
            .coerceIn(QuickToolsConfig.MIN_WIDTH_DP, QuickToolsConfig.MAX_WIDTH_DP)
    )

    fun save(config: QuickToolsConfig) {
        prefs.edit().putString("layout", config.encode()).putInt("width_dp", config.widthDp).apply()
    }
}
