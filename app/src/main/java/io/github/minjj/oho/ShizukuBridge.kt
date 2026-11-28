package io.github.minjj.oho

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import rikka.shizuku.Shizuku

class ShizukuBridge(context: Context, private val changed: () -> Unit) {
    companion object {
        private const val BIND_RETRY_MS = 5_000L

        fun authorized(): Boolean = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    @Volatile var remote: IInputBridge? = null
        private set
    val connected: Boolean
        get() = remote?.asBinder()?.isBinderAlive == true
    private var retryBindAt = 0L
    private var closed = false
    private var connectionRequested = false
    private val args = Shizuku.UserServiceArgs(ComponentName(context, InputUserService::class.java))
        .daemon(false).processNameSuffix("input").debuggable(false).version(16)
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (closed) return
            retryBindAt = 0L
            remote = IInputBridge.Stub.asInterface(service)
            changed()
        }
        override fun onServiceDisconnected(name: ComponentName?) { remote = null; retryBindAt = 0L; changed() }
    }
    private val received = Shizuku.OnBinderReceivedListener { if (connectionRequested) connect(); changed() }
    private val dead = Shizuku.OnBinderDeadListener { remote = null; retryBindAt = 0L; changed() }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, _ ->
        if (connectionRequested) connect()
        changed()
    }

    fun start() {
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(permission)
    }
    fun connect() {
        connectionRequested = true
        val now = SystemClock.uptimeMillis()
        if (closed || now < retryBindAt || remote?.asBinder()?.isBinderAlive == true || !authorized()) return
        remote = null
        retryBindAt = now + BIND_RETRY_MS
        runCatching { Shizuku.bindUserService(args, connection) }
            .onFailure { Log.w("MinjjGesture", "Could not bind Shizuku UserService", it) }
    }
    fun requestPermission(requestCode: Int = 1): Boolean {
        connectionRequested = true
        return runCatching { Shizuku.requestPermission(requestCode) }.isSuccess
    }
    fun close() {
        closed = true
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(permission)
        runCatching { Shizuku.unbindUserService(args, connection, false) }
        remote = null
    }
}
