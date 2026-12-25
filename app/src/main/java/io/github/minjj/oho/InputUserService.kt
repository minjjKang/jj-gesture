package io.github.minjj.oho

import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.os.SystemClock
import android.os.IBinder
import android.util.Log
import android.view.Display
import android.view.InputEvent
import android.view.KeyEvent
import android.view.KeyCharacterMap
import android.view.InputDevice

/** Runs as Shizuku's shell UID. Never accepts shell text from the app. */
class InputUserService : IInputBridge.Stub() {
    private val allowedKeys = setOf(
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ALL_APPS, KeyEvent.KEYCODE_FORWARD
    )
    private val edgePolicy = SystemEdgePolicy().also { it.recover() }
    private val brightnessLock = Any()
    private var temporaryBrightnessDisplayId: Int? = null
    private val audioService by lazy {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "audio") as IBinder
        Class.forName("android.media.IAudioService\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }
    private val displayService by lazy {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "display") as IBinder
        Class.forName("android.hardware.display.IDisplayManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
    }
    private val setTemporaryBrightnessApi by lazy {
        val api = Class.forName("android.hardware.display.IDisplayManager")
        runCatching { api.getMethod("setTemporaryBrightness", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType) }
            .getOrNull()
            ?: api.getMethod("setTemporaryBrightness", Float::class.javaPrimitiveType)
    }
    private val setBrightnessApi by lazy {
        runCatching {
            Class.forName("android.hardware.display.IDisplayManager")
                .getMethod("setBrightness", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        }.getOrNull()
    }
    private val brightnessIntToFloatApi by lazy {
        runCatching {
            Class.forName("com.android.internal.display.BrightnessSynchronizer")
                .getMethod("brightnessIntToFloat", Int::class.javaPrimitiveType)
        }.getOrNull()
    }
    override fun configureEdgeMode(owner: IBinder, limitDp: Int, suppressBack: Boolean): Int =
        edgePolicy.configure(owner, limitDp, suppressBack)
    override fun releaseEdgeMode(owner: IBinder): Boolean = edgePolicy.release(owner)

    private val injector by lazy {
        val type = Class.forName("android.hardware.input.InputManager")
        type.getMethod("getInstance").invoke(null) to
            type.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
    }

    private val inputWindowSync by lazy {
        val manager = Class.forName("android.view.WindowManagerGlobal")
            .getMethod("getWindowManagerService").invoke(null)
        val method = Class.forName("android.view.IWindowManager").methods
            .single { it.name == "syncInputTransactions" }
        manager to method
    }
    private fun syncInputWindows() {
        val (windowManager, sync) = inputWindowSync
        // API 30 has no option to skip waiting for animations.
        if (sync.parameterCount == 0) sync.invoke(windowManager) else sync.invoke(windowManager, false)
    }

    override fun executeAfterWindowChange(keyCode: Int): Int = runCatching {
        syncInputWindows()
        execute(keyCode)
    }.onFailure { Log.w("MinjjGesture", "Could not sync input focus before sending key", it) }.getOrDefault(-1)

    @Synchronized override fun execute(keyCode: Int): Int {
        if (keyCode !in allowedKeys) return -2
        if (keyCode == KeyEvent.KEYCODE_ALL_APPS && usesNiagaraHome()) return openNiagaraApps()
        // The shell UserService can access the same injection API used by the input tool.
        // Fall back only before a DOWN was accepted, avoiding duplicate navigation.
        var downAccepted = false
        try {
            val (manager, method) = injector
            val now = SystemClock.uptimeMillis()
            fun event(action: Int) = KeyEvent(now, SystemClock.uptimeMillis(), action, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD)
            downAccepted = method.invoke(manager, event(KeyEvent.ACTION_DOWN), 2) == true
            if (downAccepted) return if (method.invoke(manager, event(KeyEvent.ACTION_UP), 2) == true) 0 else -5
        } catch (_: Exception) { if (downAccepted) return -5 }
        return runCommand("/system/bin/input", "keyevent", keyCode.toString())
    }

    private fun usesNiagaraHome(): Boolean = runCatching {
        command("/system/bin/cmd", "package", "resolve-activity", "--brief", "--user", "current",
            "-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_HOME)
            .lineSequence().any { it.startsWith("$NIAGARA_PACKAGE/") }
    }.getOrDefault(false)

    private fun openNiagaraApps(): Int {
        val home = runCommand("/system/bin/am", "start", "-W", "-a", Intent.ACTION_MAIN,
            "-c", Intent.CATEGORY_HOME, "-p", NIAGARA_PACKAGE)
        // Niagara exposes the app list through its hardware Tab shortcut.
        return if (home == 0) runCommand("/system/bin/input", "keyevent", KeyEvent.KEYCODE_TAB.toString()) else home
    }

    @Synchronized override fun switchToPreviousApp(displayId: Int): Int = runCatching {
        PreviousApp.switch(displayId)
    }.onFailure { Log.w("MinjjGesture", "Previous app unavailable", it) }.getOrDefault(-1)

    @Synchronized override fun switchToPreviousAppExcluding(displayId: Int, excludedPackages: Array<String>): Int =
        runCatching { PreviousApp.switch(displayId, excludedPackages.toSet()) }
            .onFailure { Log.w("MinjjGesture", "Filtered previous app unavailable", it) }.getOrDefault(-1)

    @Synchronized override fun rotateDisplay(displayId: Int, rotation: Int): Int {
        if (displayId < 0 || rotation !in 0..3) return -2
        return runCommand("/system/bin/wm", "user-rotation", "-d", displayId.toString(), "lock", rotation.toString())
    }

    @Synchronized override fun setQuickToolsToggle(toggleId: Int, enabled: Boolean): Int =
        when (QuickToolsSystemToggle.entries.find { it.id == toggleId }) {
            QuickToolsSystemToggle.WIFI -> runCommand("/system/bin/cmd", "wifi", "set-wifi-enabled",
                if (enabled) "enabled" else "disabled")
            QuickToolsSystemToggle.NIGHT -> runCommand("/system/bin/cmd", "uimode", "night",
                if (enabled) "yes" else "no")
            QuickToolsSystemToggle.INVERSION -> runCommand("/system/bin/settings", "--user", "current", "put", "secure",
                Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED, if (enabled) "1" else "0")
            QuickToolsSystemToggle.AIRPLANE -> runCommand("/system/bin/cmd", "connectivity", "airplane-mode",
                if (enabled) "enable" else "disable")
            null -> -2
        }

    @Synchronized override fun setQuickToolsSoundMode(mode: Int): Boolean {
        if (mode !in AudioManager.RINGER_MODE_SILENT..AudioManager.RINGER_MODE_NORMAL) return false
        return runCatching {
            val service = audioService
            val api = Class.forName("android.media.IAudioService")
            // Use the system volume panel path so the public ringer API does not enter Zen mode.
            api.getMethod("setRingerModeInternal", Int::class.javaPrimitiveType, String::class.java)
                .invoke(service, mode, "JJ Gesture")
            api.getMethod("getRingerModeInternal").invoke(service) == mode
        }.onFailure { Log.w("MinjjGesture", "System ringer mode unavailable", it) }.getOrDefault(false)
    }

    override fun setTemporaryBrightness(displayId: Int, value: Int): Boolean {
        if (displayId < 0 || (value != -1 && value !in 1..255)) return false
        return synchronized(brightnessLock) {
            runCatching {
                val brightness = if (value == -1) Float.NaN else brightnessToFloat(value)
                invokeSetTemporaryBrightness(displayId, brightness)
                temporaryBrightnessDisplayId = if (value == -1) null else displayId
                true
            }.onFailure {
                Log.w("MinjjGesture", "Temporary brightness unavailable", it)
            }.getOrDefault(false)
        }
    }

    override fun commitBrightness(displayId: Int, value: Int): Boolean {
        if (displayId < 0 || value !in 1..255) return false
        return synchronized(brightnessLock) {
            val setter = setBrightnessApi ?: return@synchronized false
            runCatching {
                val floatVal = brightnessToFloat(value)
                runCatching { invokeSetTemporaryBrightness(displayId, floatVal) }
                setter.invoke(displayService, displayId, floatVal)
                runCatching { invokeSetTemporaryBrightness(displayId, Float.NaN) }
                temporaryBrightnessDisplayId = null
                true
            }.onFailure {
                Log.w("MinjjGesture", "Display brightness commit unavailable", it)
            }.getOrDefault(false)
        }
    }

    private fun brightnessToFloat(value: Int): Float {
        val converted = runCatching { brightnessIntToFloatApi?.invoke(null, value) as? Float }.getOrNull()
        if (converted != null && converted.isFinite() && converted in 0f..1f) return converted
        return (value - 1).coerceIn(0, 254) / 254f
    }

    private fun invokeSetTemporaryBrightness(displayId: Int, brightness: Float) {
        val method = setTemporaryBrightnessApi
        if (method.parameterCount == 2) {
            method.invoke(displayService, displayId, brightness)
        } else {
            check(displayId == Display.DEFAULT_DISPLAY) { "Display $displayId is not supported on this API level" }
            method.invoke(displayService, brightness)
        }
    }

    private fun runCommand(vararg args: String): Int = try {
        val process = ProcessBuilder(*args)
            .redirectOutput(ProcessBuilder.Redirect.to(java.io.File("/dev/null")))
            .redirectError(ProcessBuilder.Redirect.to(java.io.File("/dev/null")))
            .start()
        try {
            if (process.waitFor(2, TimeUnit.SECONDS)) process.exitValue() else -3
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    } catch (_: Exception) {
        -1
    }
    override fun destroy() {
        synchronized(brightnessLock) {
            temporaryBrightnessDisplayId?.let { id ->
                runCatching { invokeSetTemporaryBrightness(id, Float.NaN) }
                temporaryBrightnessDisplayId = null
            }
        }
        edgePolicy.recover()
        exitProcess(0)
    }

    private companion object {
        const val NIAGARA_PACKAGE = "bitpit.launcher"
    }
}
