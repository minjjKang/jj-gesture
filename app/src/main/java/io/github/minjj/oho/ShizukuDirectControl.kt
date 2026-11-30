package io.github.minjj.oho

import android.app.UiModeManager
import android.content.AttributionSource
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.IInterface
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Method

/** Calls system audio, input, and toggle Binder services directly through ShizukuBinderWrapper. */
internal object ShizukuDirectControl {
    private const val CALLER = "JJ Gesture"
    private const val SHELL_PACKAGE = "com.android.shell"
    private const val SHELL_UID = 2000
    private val allowedKeys = setOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_FORWARD)

    private val audioLock = Any()
    private var audioExemptionsApplied = false
    private var cachedAudioBinder: IBinder? = null
    private var cachedAudioService: Any? = null
    private var setRingerModeMethod: Method? = null
    private var getRingerModeMethod: Method? = null

    private val inputLock = Any()
    private var inputExemptionsApplied = false
    private var cachedInputBinder: IBinder? = null
    private var cachedInputService: Any? = null
    private var injectInputEventMethod: Method? = null
    private var cachedWindowBinder: IBinder? = null
    private var cachedWindowService: Any? = null
    private var syncInputTransactionsMethod: Method? = null

    private val toggleLock = Any()
    private var toggleExemptionsApplied = false
    private val cachedToggleServices = mutableMapOf<String, Pair<IBinder, Any>>()

    fun setSoundMode(mode: Int): Boolean? {
        if (mode !in AudioManager.RINGER_MODE_SILENT..AudioManager.RINGER_MODE_NORMAL ||
            !ShizukuBridge.authorized()) {
            return null
        }
        return synchronized(audioLock) {
            runCatching {
                ensureAudioInitialized()
                val service = audioService() ?: return@synchronized null
                checkNotNull(setRingerModeMethod).invoke(service, mode, CALLER)
                checkNotNull(getRingerModeMethod).invoke(service) == mode
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku sound mode unavailable", it)
            }.getOrNull()
        }
    }

    fun injectKey(keyCode: Int, syncInputWindows: Boolean): Int? {
        if (keyCode !in allowedKeys || !ShizukuBridge.authorized()) return null
        return synchronized(inputLock) {
            var downAccepted = false
            try {
                ensureInputInitialized()
                if (syncInputWindows) {
                    runCatching { syncInputTransactions() }
                        .onFailure { Log.w("MinjjGesture", "Direct input window sync unavailable", it) }
                }
                val service = inputService() ?: return@synchronized null
                val inject = checkNotNull(injectInputEventMethod)
                val now = SystemClock.uptimeMillis()
                fun event(action: Int) = KeyEvent(
                    now,
                    SystemClock.uptimeMillis(),
                    action,
                    keyCode,
                    0,
                    0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0,
                    KeyEvent.FLAG_FROM_SYSTEM,
                    InputDevice.SOURCE_KEYBOARD
                )
                downAccepted = inject.invoke(service, event(KeyEvent.ACTION_DOWN), 2) == true
                if (!downAccepted) return@synchronized null
                if (inject.invoke(service, event(KeyEvent.ACTION_UP), 2) == true) 0 else -5
            } catch (t: Throwable) {
                Log.w("MinjjGesture", "Direct Shizuku key injection unavailable", t)
                if (downAccepted) -5 else null
            }
        }
    }

    fun setQuickToolsToggle(toggle: QuickToolsSystemToggle, enabled: Boolean): Int? {
        if (!ShizukuBridge.authorized()) return null
        return synchronized(toggleLock) {
            runCatching {
                ensureToggleExemptions()
                when (toggle) {
                    QuickToolsSystemToggle.NIGHT -> {
                        val service = toggleService("uimode", "android.app.IUiModeManager\$Stub")
                            ?: return@synchronized null
                        val method = Class.forName("android.app.IUiModeManager")
                            .getMethod("setNightMode", Int::class.javaPrimitiveType)
                        method.invoke(
                            service,
                            if (enabled) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
                        )
                        0
                    }
                    QuickToolsSystemToggle.WIFI -> {
                        val service = toggleService("wifi", "android.net.wifi.IWifiManager\$Stub")
                            ?: return@synchronized null
                        val invoker = resolveWifiEnabledInvoker(Class.forName("android.net.wifi.IWifiManager"))
                            ?: return@synchronized null
                        if (invoker(service, enabled)) 0 else -1
                    }
                    QuickToolsSystemToggle.AIRPLANE -> {
                        val service = toggleService("connectivity", "android.net.IConnectivityManager\$Stub")
                            ?: return@synchronized null
                        val method = Class.forName("android.net.IConnectivityManager")
                            .getMethod("setAirplaneMode", Boolean::class.javaPrimitiveType)
                        method.invoke(service, enabled)
                        0
                    }
                    QuickToolsSystemToggle.INVERSION -> {
                        val activityService = toggleService("activity", "android.app.IActivityManager\$Stub")
                            ?: return@synchronized null
                        writeSecureSetting(
                            activityService = activityService,
                            key = Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED,
                            value = if (enabled) "1" else "0"
                        )
                        0
                    }
                }
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku toggle ${toggle.name} unavailable", it)
            }.getOrNull()
        }
    }

    internal fun resolveWifiEnabledInvoker(api: Class<*>): ((Any, Boolean) -> Boolean)? {
        runCatching {
            api.getMethod("setWifiEnabled", String::class.java, Boolean::class.javaPrimitiveType)
        }.getOrNull()?.let { method ->
            return { service, enabled -> method.invoke(service, SHELL_PACKAGE, enabled) == true }
        }
        runCatching {
            api.getMethod("setWifiEnabled", Boolean::class.javaPrimitiveType)
        }.getOrNull()?.let { method ->
            return { service, enabled -> method.invoke(service, enabled) == true }
        }
        return null
    }

    private fun writeSecureSetting(activityService: Any, key: String, value: String) {
        val activityApi = Class.forName("android.app.IActivityManager")
        val userId = Process.myUid() / 100_000
        val token = Binder()
        val holder = runCatching {
            activityApi.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
                String::class.java
            ).invoke(activityService, "settings", userId, token, "settings")
        }.getOrElse {
            activityApi.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java
            ).invoke(activityService, "settings", userId, token)
        }
        checkNotNull(holder) { "Settings provider unavailable" }
        try {
            val provider = Class.forName("android.app.ContentProviderHolder")
                .getField("provider")
                .get(holder) as? IInterface ?: error("Settings provider interface missing")
            val wrappedProvider = Class.forName("android.content.ContentProviderNative")
                .getMethod("asInterface", IBinder::class.java)
                .invoke(null, ShizukuBinderWrapper(provider.asBinder()))
            val extras = Bundle().apply {
                putString("value", value)
                putInt("_user", userId)
            }
            val providerApi = Class.forName("android.content.IContentProvider")
            if (Build.VERSION.SDK_INT >= 31) {
                val attribution = AttributionSource.Builder(SHELL_UID).setPackageName(SHELL_PACKAGE).build()
                providerApi.getMethod(
                    "call",
                    AttributionSource::class.java,
                    String::class.java,
                    String::class.java,
                    String::class.java,
                    Bundle::class.java
                ).invoke(wrappedProvider, attribution, "settings", "PUT_secure", key, extras)
            } else {
                val callMethod = providerApi.methods.firstOrNull {
                    it.name == "call" && it.parameterTypes.firstOrNull() == String::class.java
                } ?: error("IContentProvider.call unavailable")
                when (callMethod.parameterCount) {
                    6 -> callMethod.invoke(wrappedProvider, SHELL_PACKAGE, null, "settings", "PUT_secure", key, extras)
                    5 -> callMethod.invoke(wrappedProvider, SHELL_PACKAGE, "settings", "PUT_secure", key, extras)
                    else -> error("Unsupported IContentProvider.call signature")
                }
            }
        } finally {
            runCatching {
                activityApi.getMethod(
                    "removeContentProviderExternalAsUser",
                    String::class.java,
                    IBinder::class.java,
                    Int::class.javaPrimitiveType
                ).invoke(activityService, "settings", token, userId)
            }.onFailure {
                runCatching {
                    activityApi.getMethod(
                        "removeContentProviderExternal",
                        String::class.java,
                        IBinder::class.java
                    ).invoke(activityService, "settings", token)
                }
            }
        }
    }

    private fun ensureToggleExemptions() {
        if (toggleExemptionsApplied) return
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/app/IUiModeManager",
                "Landroid/net/wifi/IWifiManager",
                "Landroid/net/IConnectivityManager",
                "Landroid/app/IActivityManager",
                "Landroid/app/ContentProviderHolder",
                "Landroid/content/ContentProviderNative",
                "Landroid/content/IContentProvider"
            )
        }
        toggleExemptionsApplied = true
    }

    private fun toggleService(name: String, stubClassName: String): Any? {
        val raw = SystemServiceHelper.getSystemService(name) ?: return null
        if (!raw.isBinderAlive) {
            cachedToggleServices.remove(name)
            return null
        }
        val cached = cachedToggleServices[name]
        if (cached != null && cached.first === raw) return cached.second
        val proxy = Class.forName(stubClassName)
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw)) ?: return null
        cachedToggleServices[name] = raw to proxy
        return proxy
    }

    private fun ensureAudioInitialized() {
        if (!audioExemptionsApplied) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/media/IAudioService") }
            audioExemptionsApplied = true
        }
        if (setRingerModeMethod == null || getRingerModeMethod == null) {
            val api = Class.forName("android.media.IAudioService")
            setRingerModeMethod = api.getMethod("setRingerModeInternal", Int::class.javaPrimitiveType, String::class.java)
            getRingerModeMethod = api.getMethod("getRingerModeInternal")
        }
    }

    private fun audioService(): Any? {
        val raw = SystemServiceHelper.getSystemService("audio") ?: return null
        if (!raw.isBinderAlive) {
            cachedAudioBinder = null
            cachedAudioService = null
            return null
        }
        if (raw === cachedAudioBinder && cachedAudioService != null) return cachedAudioService
        val proxy = Class.forName("android.media.IAudioService\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw))
        cachedAudioBinder = raw
        cachedAudioService = proxy
        return proxy
    }

    private fun ensureInputInitialized() {
        if (!inputExemptionsApplied) {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/hardware/input/IInputManager",
                    "Landroid/view/IWindowManager"
                )
            }
            inputExemptionsApplied = true
        }
        if (injectInputEventMethod == null) {
            injectInputEventMethod = Class.forName("android.hardware.input.IInputManager")
                .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        }
        if (syncInputTransactionsMethod == null) {
            syncInputTransactionsMethod = Class.forName("android.view.IWindowManager").methods
                .singleOrNull { it.name == "syncInputTransactions" }
        }
    }

    private fun inputService(): Any? {
        val raw = SystemServiceHelper.getSystemService("input") ?: return null
        if (!raw.isBinderAlive) {
            cachedInputBinder = null
            cachedInputService = null
            return null
        }
        if (raw === cachedInputBinder && cachedInputService != null) return cachedInputService
        val proxy = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw))
        cachedInputBinder = raw
        cachedInputService = proxy
        return proxy
    }

    private fun syncInputTransactions() {
        val method = syncInputTransactionsMethod ?: return
        val raw = SystemServiceHelper.getSystemService("window") ?: return
        if (!raw.isBinderAlive) {
            cachedWindowBinder = null
            cachedWindowService = null
            return
        }
        val service = if (raw === cachedWindowBinder && cachedWindowService != null) {
            cachedWindowService
        } else {
            Class.forName("android.view.IWindowManager\$Stub")
                .getMethod("asInterface", IBinder::class.java)
                .invoke(null, ShizukuBinderWrapper(raw))
                .also {
                    cachedWindowBinder = raw
                    cachedWindowService = it
                }
        }
        if (method.parameterCount == 0) method.invoke(service) else method.invoke(service, false)
    }
}
