package io.github.minjj.oho

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.net.wifi.WifiManager
import android.provider.Settings

enum class QuickToolsSystemToggle(val id: Int, val settingsAction: String) {
    WIFI(0, Settings.ACTION_WIFI_SETTINGS),
    NIGHT(1, Settings.ACTION_DISPLAY_SETTINGS),
    INVERSION(2, Settings.ACTION_ACCESSIBILITY_SETTINGS),
    AIRPLANE(3, Settings.ACTION_AIRPLANE_MODE_SETTINGS);

    internal fun isEnabled(context: Context): Boolean? = runCatching {
        when (this) {
            WIFI -> context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled
            NIGHT -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            INVERSION -> Settings.Secure.getInt(context.contentResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED, 0) != 0
            AIRPLANE -> Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }
    }.getOrNull()

    internal fun canSet(context: Context): Boolean = this == NIGHT &&
        context.getSystemService(UiModeManager::class.java)?.nightMode.let {
            it == UiModeManager.MODE_NIGHT_YES || it == UiModeManager.MODE_NIGHT_NO
        }
}
