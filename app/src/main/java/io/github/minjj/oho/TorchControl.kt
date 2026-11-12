package io.github.minjj.oho

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast

internal class TorchControl(private val context: Context) {
    private val camera = context.getSystemService(CameraManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val cameraId by lazy {
        runCatching {
            camera.cameraIdList.firstOrNull { id ->
                val info = camera.getCameraCharacteristics(id)
                info.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
    }
    private var started = false
    private var receivedState = false
    private var awaitingState = false
    private var target: Boolean? = null
    var enabled: Boolean? = null
        private set
    var onChanged: (() -> Unit)? = null
    val supported get() = cameraId != null
    val pending get() = awaitingState || target != null

    private val timeout = Runnable {
        stop()
        showUnavailable()
        start()
        onChanged?.invoke()
    }
    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id == cameraId) update(enabled)
        }

        override fun onTorchModeUnavailable(id: String) {
            if (id == cameraId) update(null)
        }
    }

    fun start() {
        if (started || !supported) return
        started = runCatching { camera.registerTorchCallback(callback, handler) }.isSuccess
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(timeout)
        camera.unregisterTorchCallback(callback)
        receivedState = false
        awaitingState = false
        target = null
        enabled = null
    }

    fun toggle() {
        if (pending) return
        start()
        val id = cameraId
        if (id == null || !started) {
            showUnavailable()
            return
        }
        if (!receivedState) {
            awaitingState = true
        } else {
            val current = enabled
            if (current == null || runCatching { camera.setTorchMode(id, !current) }.isFailure) {
                showUnavailable()
                return
            }
            target = !current
        }
        handler.postDelayed(timeout, 1500)
        onChanged?.invoke()
    }

    private fun update(value: Boolean?) {
        if (!started) return
        enabled = value
        receivedState = true
        if (awaitingState) {
            awaitingState = false
            handler.removeCallbacks(timeout)
            toggle()
        } else if (target != null && (value == null || value == target)) {
            target = null
            handler.removeCallbacks(timeout)
            if (value == null) showUnavailable()
        }
        onChanged?.invoke()
    }

    private fun showUnavailable() {
        val label = if (supported) R.string.quick_tools_flash_busy else R.string.quick_tools_no_flash
        Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
    }
}
