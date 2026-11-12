package io.github.minjj.oho

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/** Optional public navigation and tap APIs; never retrieves windows or screen content. */
class HandleAccessibilityService : AccessibilityService() {
    companion object {
        // Accessed by the activity and services on the main thread.
        private var connectedService: HandleAccessibilityService? = null

        val connected: Boolean get() = connectedService != null
        val overlayWindows: WindowManager?
            get() = connectedService?.getSystemService(WindowManager::class.java)

        internal fun execute(action: Action): Boolean {
            val service = connectedService ?: return false
            val globalAction = when (action) {
                Action.BACK -> GLOBAL_ACTION_BACK
                Action.RECENTS -> GLOBAL_ACTION_RECENTS
                Action.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
                Action.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
                Action.SCREENSHOT -> GLOBAL_ACTION_TAKE_SCREENSHOT
                Action.ALL_APPS -> if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS else return false
                Action.MENU -> if (Build.VERSION.SDK_INT >= 36) GLOBAL_ACTION_MENU else return false
                else -> return false
            }
            return runCatching { service.performGlobalAction(globalAction) }.getOrDefault(false)
        }

        internal fun tap(displayId: Int, x: Float, y: Float, onFinished: () -> Unit): Boolean {
            val service = connectedService ?: return false
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder().setDisplayId(displayId)
                .addStroke(GestureDescription.StrokeDescription(path, 0, 50)).build()
            return runCatching {
                service.dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) = onFinished()
                    override fun onCancelled(gestureDescription: GestureDescription) = onFinished()
                }, null)
            }.getOrDefault(false)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connectedService = this
        OverlayService.onAccessibilityConnectionChanged(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (connectedService !== this) return
        connectedService = null
        OverlayService.onAccessibilityConnectionChanged(this)
    }
}
