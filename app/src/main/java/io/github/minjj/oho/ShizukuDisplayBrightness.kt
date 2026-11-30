package io.github.minjj.oho

import android.os.IBinder
import android.util.Log
import android.view.Display
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Method

/** Calls IDisplayManager directly through ShizukuBinderWrapper without starting a UserService. */
internal object ShizukuDisplayBrightness {
    private val lock = Any()
    private var exemptionsApplied = false
    private var cachedRawBinder: IBinder? = null
    private var cachedDisplayService: Any? = null
    private var temporaryBrightnessMethod: Method? = null
    private var commitBrightnessMethod: Method? = null
    private var brightnessIntToFloatMethod: Method? = null
    private var methodsResolved = false

    fun setTemporaryBrightness(displayId: Int, value: Int): Boolean {
        if (displayId < 0 || (value != -1 && value !in 1..255) || !ShizukuBridge.authorized()) return false
        return synchronized(lock) {
            runCatching {
                ensureInitialized()
                val service = displayService() ?: return@synchronized false
                val brightness = if (value == -1) Float.NaN else brightnessToFloat(value)
                invokeTemporaryBrightness(service, displayId, brightness)
                true
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku temporary brightness unavailable", it)
            }.getOrDefault(false)
        }
    }

    fun commitBrightness(displayId: Int, value: Int): Boolean {
        if (displayId < 0 || value !in 1..255 || !ShizukuBridge.authorized()) return false
        return synchronized(lock) {
            runCatching {
                ensureInitialized()
                val service = displayService() ?: return@synchronized false
                val setter = commitBrightnessMethod ?: return@synchronized false
                val floatVal = brightnessToFloat(value)
                runCatching { invokeTemporaryBrightness(service, displayId, floatVal) }
                setter.invoke(service, displayId, floatVal)
                runCatching { invokeTemporaryBrightness(service, displayId, Float.NaN) }
                true
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku brightness commit unavailable", it)
            }.getOrDefault(false)
        }
    }

    private fun ensureInitialized() {
        if (!exemptionsApplied) {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/hardware/display/IDisplayManager",
                    "Lcom/android/internal/display/BrightnessSynchronizer"
                )
            }
            exemptionsApplied = true
        }
        if (!methodsResolved) {
            val api = Class.forName("android.hardware.display.IDisplayManager")
            temporaryBrightnessMethod = runCatching {
                api.getMethod("setTemporaryBrightness", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            }.getOrNull() ?: api.getMethod("setTemporaryBrightness", Float::class.javaPrimitiveType)
            commitBrightnessMethod = runCatching {
                api.getMethod("setBrightness", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            }.getOrNull()
            brightnessIntToFloatMethod = runCatching {
                Class.forName("com.android.internal.display.BrightnessSynchronizer")
                    .getMethod("brightnessIntToFloat", Int::class.javaPrimitiveType)
            }.getOrNull()
            methodsResolved = true
        }
    }

    private fun displayService(): Any? {
        val raw = SystemServiceHelper.getSystemService("display") ?: return null
        if (!raw.isBinderAlive) {
            cachedRawBinder = null
            cachedDisplayService = null
            return null
        }
        if (raw === cachedRawBinder && cachedDisplayService != null) return cachedDisplayService
        val proxy = Class.forName("android.hardware.display.IDisplayManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw))
        cachedRawBinder = raw
        cachedDisplayService = proxy
        return proxy
    }

    private fun invokeTemporaryBrightness(service: Any, displayId: Int, brightness: Float) {
        val method = checkNotNull(temporaryBrightnessMethod)
        if (method.parameterCount == 2) {
            method.invoke(service, displayId, brightness)
        } else {
            check(displayId == Display.DEFAULT_DISPLAY) { "Display $displayId is not supported on this API level" }
            method.invoke(service, brightness)
        }
    }

    private fun brightnessToFloat(value: Int): Float {
        val converted = runCatching { brightnessIntToFloatMethod?.invoke(null, value) as? Float }.getOrNull()
        if (converted != null && converted.isFinite() && converted in 0f..1f) return converted
        return (value - 1).coerceIn(0, 254) / 254f
    }
}
