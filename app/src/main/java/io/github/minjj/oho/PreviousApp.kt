package io.github.minjj.oho

import android.app.ActivityManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle

/** Task lookup and activation run inside the Shizuku shell process. */
internal object PreviousApp {
    private const val ACTIVITY_TYPE_STANDARD = 1
    private const val TASK_LIMIT = 32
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

    fun switch(displayId: Int): Int {
        if (displayId < 0) return -2
        val manager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
        // getTasks acquired additional filters across Android releases.
        val result = when (getTasks.parameterCount) {
            1 -> getTasks.invoke(manager, TASK_LIMIT)
            2 -> getTasks.invoke(manager, TASK_LIMIT, false)
            3 -> getTasks.invoke(manager, TASK_LIMIT, false, false)
            4 -> getTasks.invoke(manager, TASK_LIMIT, false, false, displayId)
            else -> return -1
        }
        val tasks = (result as List<*>).filterIsInstance<ActivityManager.RunningTaskInfo>()
            .filter { displayField.getInt(it) == displayId }
        val current = tasks.firstOrNull() ?: return -6
        val user = userField.getInt(current)
        val previous = tasks.drop(1).firstOrNull { task ->
            val top = task.topActivity
            top != null && top.packageName != "com.android.systemui" &&
                userField.getInt(task) == user &&
                activityType.invoke(windowConfiguration.get(configurationField.get(task))) == ACTIVITY_TYPE_STANDARD &&
                task.baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS == 0
        } ?: return -6
        val resultCode = startFromRecents.invoke(manager, previous.taskId, null) as Int
        return if (resultCode in 0..3) 0 else -1
    }
}
