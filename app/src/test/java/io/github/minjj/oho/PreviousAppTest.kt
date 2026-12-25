package io.github.minjj.oho

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PreviousAppTest {
    private class FakeTaskManager(private val tasks: List<ActivityManager.RunningTaskInfo>) {
        var startedTaskId: Int? = null
        var requestedDisplayId: Int? = null
        var startResult = 0

        @Suppress("unused")
        fun getTasks(
            maxNum: Int,
            filterOnlyVisibleRecents: Boolean,
            keepIntentExtra: Boolean,
            displayId: Int
        ): List<ActivityManager.RunningTaskInfo> {
            requestedDisplayId = displayId
            return tasks.take(maxNum)
        }

        @Suppress("unused")
        fun startActivityFromRecents(taskId: Int, options: Bundle?): Int {
            startedTaskId = taskId
            return startResult
        }
    }

    private fun task(
        taskId: Int,
        pkg: String,
        displayId: Int = 0,
        userId: Int = 0,
        activityType: Int = 1,
        excluded: Boolean = false
    ): ActivityManager.RunningTaskInfo = ActivityManager.RunningTaskInfo().apply {
        this.taskId = taskId
        topActivity = ComponentName(pkg, "$pkg.MainActivity")
        baseIntent = Intent(Intent.ACTION_MAIN).apply {
            if (excluded) addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        val taskInfo = Class.forName("android.app.TaskInfo")
        taskInfo.getField("displayId").setInt(this, displayId)
        taskInfo.getField("userId").setInt(this, userId)
        val config = taskInfo.getField("configuration").get(this) as Configuration
        val windowConfig = Configuration::class.java.getField("windowConfiguration").get(config)
        windowConfig.javaClass.getMethod("setActivityType", Int::class.javaPrimitiveType)
            .invoke(windowConfig, activityType)
    }

    @Test fun switchesToFirstEligibleStandardTaskOnSameDisplayAndUser() {
        val manager = FakeTaskManager(
            listOf(
                task(taskId = 10, pkg = "com.example.current"),
                task(taskId = 11, pkg = "com.android.systemui"),
                task(taskId = 12, pkg = "com.example.otherdisplay", displayId = 1),
                task(taskId = 13, pkg = "com.example.otheruser", userId = 10),
                task(taskId = 14, pkg = "com.example.home", activityType = 2),
                task(taskId = 15, pkg = "com.example.excluded", excluded = true),
                task(taskId = 16, pkg = "com.example.previous")
            )
        )

        val code = PreviousApp.switchWithManager(0, manager, FakeTaskManager::class.java)

        assertEquals(0, code)
        assertEquals(0, manager.requestedDisplayId)
        assertEquals(16, manager.startedTaskId)
    }

    @Test fun returnsNoPreviousTaskWhenOnlyCurrentOrIneligibleTasksExist() {
        val manager = FakeTaskManager(
            listOf(
                task(taskId = 10, pkg = "com.example.current"),
                task(taskId = 11, pkg = "com.android.systemui"),
                task(taskId = 12, pkg = "com.example.excluded", excluded = true)
            )
        )

        val code = PreviousApp.switchWithManager(0, manager, FakeTaskManager::class.java)

        assertEquals(-6, code)
        assertNull(manager.startedTaskId)
    }

    @Test fun rejectsNegativeDisplayId() {
        val manager = FakeTaskManager(emptyList())
        assertEquals(-2, PreviousApp.switchWithManager(-1, manager, FakeTaskManager::class.java))
        assertEquals(-2, PreviousApp.switchDirect(-1))
    }

    @Test fun skipsExcludedPackageAndReturnsNoCandidateWhenEveryPreviousTaskIsExcluded() {
        val manager = FakeTaskManager(listOf(task(1, "example.current"), task(2, "example.auth"), task(3, "example.a")))
        assertEquals(0, PreviousApp.switchWithManager(0, manager, FakeTaskManager::class.java, setOf("example.auth")))
        assertEquals(3, manager.startedTaskId)
        manager.startedTaskId = null
        assertEquals(-6, PreviousApp.switchWithManager(0, manager, FakeTaskManager::class.java, setOf("example.auth", "example.a")))
        assertNull(manager.startedTaskId)
    }
}
