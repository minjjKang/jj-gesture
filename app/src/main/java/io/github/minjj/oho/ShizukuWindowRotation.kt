package io.github.minjj.oho

import android.os.IBinder
import android.util.Log
import android.view.Display
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/** Calls IWindowManager directly through ShizukuBinderWrapper without starting a UserService. */
internal object ShizukuWindowRotation {
    private const val CALLER = "JJ Gesture"
    private val lock = Any()
    private var exemptionsApplied = false
    private var cachedRawBinder: IBinder? = null
    private var cachedWindowService: Any? = null
    private var invoker: ((Any, Int, Int) -> Unit)? = null
    private var invokerResolved = false

    fun rotateDisplay(displayId: Int, rotation: Int): Boolean {
        if (displayId < 0 || rotation !in 0..3 || !ShizukuBridge.authorized()) return false
        return synchronized(lock) {
            runCatching {
                ensureInitialized()
                val invoke = invoker ?: return@synchronized false
                val service = windowService() ?: return@synchronized false
                invoke(service, displayId, rotation)
                true
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku display rotation unavailable", it)
            }.getOrDefault(false)
        }
    }

    internal fun resolveRotationInvoker(api: Class<*>): ((Any, Int, Int) -> Unit)? {
        runCatching {
            api.getMethod("freezeDisplayRotation", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
        }.getOrNull()?.let { method ->
            return { service, displayId, rotation -> method.invoke(service, displayId, rotation, CALLER) }
        }
        runCatching {
            api.getMethod("freezeDisplayRotation", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        }.getOrNull()?.let { method ->
            return { service, displayId, rotation -> method.invoke(service, displayId, rotation) }
        }
        runCatching {
            api.getMethod("freezeRotation", Int::class.javaPrimitiveType, String::class.java)
        }.getOrNull()?.let { method ->
            return { service, displayId, rotation ->
                check(displayId == Display.DEFAULT_DISPLAY) { "Display $displayId is not supported on this API level" }
                method.invoke(service, rotation, CALLER)
            }
        }
        runCatching {
            api.getMethod("freezeRotation", Int::class.javaPrimitiveType)
        }.getOrNull()?.let { method ->
            return { service, displayId, rotation ->
                check(displayId == Display.DEFAULT_DISPLAY) { "Display $displayId is not supported on this API level" }
                method.invoke(service, rotation)
            }
        }
        return null
    }

    private fun ensureInitialized() {
        if (!exemptionsApplied) {
            runCatching {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/view/IWindowManager")
            }
            exemptionsApplied = true
        }
        if (!invokerResolved) {
            invoker = resolveRotationInvoker(Class.forName("android.view.IWindowManager"))
            invokerResolved = true
        }
    }

    private fun windowService(): Any? {
        val raw = SystemServiceHelper.getSystemService("window") ?: return null
        if (!raw.isBinderAlive) {
            cachedRawBinder = null
            cachedWindowService = null
            return null
        }
        if (raw === cachedRawBinder && cachedWindowService != null) return cachedWindowService
        val proxy = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw))
        cachedRawBinder = raw
        cachedWindowService = proxy
        return proxy
    }
}
