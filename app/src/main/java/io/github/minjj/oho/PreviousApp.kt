package io.github.minjj.oho

import android.app.ActivityManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/** Task lookup and activation run inside the Shizuku shell process or directly via ShizukuBinderWrapper. */
internal object PreviousApp {
    private const val ACTIVITY_TYPE_STANDARD = 1
    private const val TASK_LIMIT = 32
    private val directLock = Any()
    private var exemptionsApplied = false
    private var cachedRawBinder: IBinder? = null
    private var cachedTaskManager: Any? = null

    private val managerClass by lazy { Class.forName("android.app.IActivityTaskManager") }
    private val getTasks by lazy { managerClass.methods.single { it.name == "getTasks" } }
    private val startFromRecents by lazy {
        managerClass.getMethod("startActivityFromRecents", Int::class.javaPrimitiveType, Bundle::class.java)
    }
    private val taskInfo by lazy { Class.forName("android.app.TaskInfo") }
    private val displayField by lazy { taskInfo.getField("displayId") }
    private val userField by lazy { taskInfo.getField("userId") }
    private val configurationField by lazy { taskInfo.getField("configuration") }
    private val windowConfiguration by lazy { Configuration::class.java.getField("windowConfiguration") }
    private val activityType by lazy { windowConfiguration.type.getMethod("getActivityType") }

    fun switch(displayId: Int, excluded: Set<String> = emptySet()): Int {
        if (displayId < 0) return -2
        val manager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
            ?: return -1
        return switchWithManager(displayId, manager, managerClass, excluded)
    }

    fun switchDirect(displayId: Int, excluded: Set<String> = emptySet()): Int? {
        if (displayId < 0) return -2
        if (!ShizukuBridge.authorized()) return null
        return synchronized(directLock) {
            runCatching {
                ensureDirectExemptions()
                val manager = activityTaskService() ?: return@synchronized null
                switchWithManager(displayId, manager, managerClass, excluded)
            }.onFailure {
                Log.w("MinjjGesture", "Direct Shizuku previous app unavailable", it)
            }.getOrNull()
        }
    }

    internal fun switchWithManager(displayId: Int, manager: Any, api: Class<*>, excluded: Set<String> = emptySet()): Int {
        if (displayId < 0) return -2
        val getTasksMethod = if (api === managerClass) getTasks else api.methods.single { it.name == "getTasks" }
        val startMethod = if (api === managerClass) {
            startFromRecents
        } else {
            api.getMethod("startActivityFromRecents", Int::class.javaPrimitiveType, Bundle::class.java)
        }
        // getTasks acquired additional filters across Android releases.
        val result = when (getTasksMethod.parameterCount) {
            1 -> getTasksMethod.invoke(manager, TASK_LIMIT)
            2 -> getTasksMethod.invoke(manager, TASK_LIMIT, false)
            3 -> getTasksMethod.invoke(manager, TASK_LIMIT, false, false)
            4 -> getTasksMethod.invoke(manager, TASK_LIMIT, false, false, displayId)
            else -> return -1
        }
        val tasks = (result as List<*>).filterIsInstance<ActivityManager.RunningTaskInfo>()
            .filter { displayField.getInt(it) == displayId }
        val current = tasks.firstOrNull() ?: return -6
        val user = userField.getInt(current)
        val previous = tasks.drop(1).firstOrNull { task ->
            val top = task.topActivity
            top != null && top.packageName != "com.android.systemui" &&
                top.packageName !in excluded && task.baseIntent.component?.packageName !in excluded &&
                userField.getInt(task) == user &&
                activityType.invoke(windowConfiguration.get(configurationField.get(task))) == ACTIVITY_TYPE_STANDARD &&
                task.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS == 0
        } ?: return -6
        val resultCode = startMethod.invoke(manager, previous.taskId, null) as Int
        return if (resultCode in 0..3) 0 else -1
    }

    private fun ensureDirectExemptions() {
        if (exemptionsApplied) return
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/app/IActivityTaskManager",
                "Landroid/app/TaskInfo",
                "Landroid/app/WindowConfiguration",
                "Landroid/content/res/Configuration"
            )
        }
        exemptionsApplied = true
    }

    private fun activityTaskService(): Any? {
        val raw = SystemServiceHelper.getSystemService("activity_task") ?: return null
        if (!raw.isBinderAlive) {
            cachedRawBinder = null
            cachedTaskManager = null
            return null
        }
        if (raw === cachedRawBinder && cachedTaskManager != null) return cachedTaskManager
        val proxy = Class.forName("android.app.IActivityTaskManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(raw))
        cachedRawBinder = raw
        cachedTaskManager = proxy
        return proxy
    }
}
