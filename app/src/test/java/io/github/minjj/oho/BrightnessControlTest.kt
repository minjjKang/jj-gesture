package io.github.minjj.oho

import android.app.Activity
import android.app.AppOpsManager
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.ArrayDeque
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@LooperMode(LooperMode.Mode.PAUSED)
class BrightnessControlTest {
    private class QueuedExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        fun runAll() {
            while (queue.isNotEmpty()) {
                queue.removeFirst().run()
            }
        }
    }

    private class FakeBackend : BrightnessControl.Backend {
        val events = mutableListOf<String>()
        var tempResult = true
        var commitResult = true
        var systemBrightness: Int? = 100
        var writeResult = true

        override fun setTemporaryBrightness(displayId: Int, value: Int): Boolean {
            events += "temp:$displayId:$value"
            return tempResult
        }

        override fun commitBrightness(displayId: Int, value: Int): Boolean {
            events += "commit:$displayId:$value"
            return commitResult
        }

        override fun clearTemporaryBrightness(displayId: Int) {
            events += "clear:$displayId"
        }

        override fun readSystemBrightness(): Int? = systemBrightness

        override fun writeSystemBrightness(value: Int): Boolean {
            events += "write:$value"
            if (writeResult) systemBrightness = value
            return writeResult
        }
    }

    @Test fun previewCoalescesRapidUpdatesAndSkipsSystemSettingsWhenTemporarySucceeds() {
        val backend = FakeBackend()
        val executor = QueuedExecutor()
        val main = Handler(Looper.getMainLooper())
        val control = BrightnessControl(backend, executor, { main.post(it) })

        control.preview(0, 80)
        control.preview(0, 120)
        control.preview(0, 180)
        executor.runAll()

        assertEquals(listOf("temp:0:180"), backend.events)
    }

    @Test fun commitPersistsViaCommitBrightnessAndKeepsRecentValueWithinSettleWindow() {
        val backend = FakeBackend()
        val executor = QueuedExecutor()
        val main = Handler(Looper.getMainLooper())
        var now = 1_000L
        val control = BrightnessControl(backend, executor, { main.post(it) }, clock = { now })

        var settled: Boolean? = null
        control.commit(0, 200) { settled = it }
        assertEquals(200, control.currentBrightness(0))

        executor.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(true, settled)
        assertEquals(listOf("commit:0:200"), backend.events)
        assertEquals(200, control.currentBrightness(0))

        now += 400L
        assertEquals(100, control.currentBrightness(0))
    }

    @Test fun commitFallsBackToSystemSettingsBeforeClearingTemporaryBrightness() {
        val backend = FakeBackend().apply {
            tempResult = true
            commitResult = false
        }
        val executor = QueuedExecutor()
        val main = Handler(Looper.getMainLooper())
        val control = BrightnessControl(backend, executor, { main.post(it) })

        control.preview(0, 150)
        executor.runAll()

        var settled: Boolean? = null
        control.commit(0, 150) { settled = it }
        executor.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(true, settled)
        assertEquals(listOf("temp:0:150", "commit:0:150", "write:150", "clear:0"), backend.events)
    }

    @Test fun previewFallsBackToCoalescedSystemSettingsWhenShizukuUnavailable() {
        val backend = FakeBackend().apply { tempResult = false }
        val executor = QueuedExecutor()
        val main = Handler(Looper.getMainLooper())
        val control = BrightnessControl(backend, executor, { main.post(it) })

        control.preview(0, 90)
        control.preview(0, 140)
        executor.runAll()

        assertEquals(listOf("temp:0:140", "write:140"), backend.events)
    }

    @Test fun handleViewSlideSessionBatchesHistoricalSamplesAndFinishesOnce() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("gesture", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = GestureSettings(context).apply {
            slideHold = 200
            val id = HandleId(Side.LEFT, 0)
            setAction(id, Gesture(Side.LEFT, Direction.STRAIGHT, true), Action.SLIDE)
            setSlideAction(id, SlideAction.BRIGHTNESS)
        }
        val moves = mutableListOf<Boolean>()
        var finishes = 0
        val session = SlideSession(
            onMove = { _, _, flush -> moves += flush },
            onFinish = { finishes++ }
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val handle = HandleView(
            context, HandleId(Side.LEFT, 0), settings, 0,
            feedback = { _, _ -> }, relayTap = { _, _, _, _ -> },
            beginSwipe = { _, _, _ -> false },
            beginSlide = { _, _, _, _ -> session },
            execute = { _, _, _, _, _ -> }
        )
        activity.get().setContentView(handle)
        val density = context.resources.displayMetrics.density
        try {
            val t0 = SystemClock.uptimeMillis()
            MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 0f, 100f * density, 0).let {
                handle.onTouchEvent(it)
                it.recycle()
            }
            MotionEvent.obtain(t0, t0 + 10, MotionEvent.ACTION_MOVE, 110f * density, 100f * density, 0).let {
                handle.onTouchEvent(it)
                it.recycle()
            }
            MotionEvent.obtain(t0, t0 + 220, MotionEvent.ACTION_MOVE, 110f * density, 100f * density, 0).let {
                handle.onTouchEvent(it)
                it.recycle()
            }
            moves.clear()
            val move = MotionEvent.obtain(t0, t0 + 230, MotionEvent.ACTION_MOVE, 110f * density, 90f * density, 0)
            move.addBatch(t0 + 240, 110f * density, 80f * density, 1f, 1f, 0)
            move.addBatch(t0 + 250, 110f * density, 70f * density, 1f, 1f, 0)
            handle.onTouchEvent(move)
            move.recycle()

            assertEquals(listOf(false, false, true), moves)

            MotionEvent.obtain(t0, t0 + 260, MotionEvent.ACTION_CANCEL, 110f * density, 70f * density, 0).let {
                handle.onTouchEvent(it)
                it.recycle()
            }
            handle.cancelGesture()
            assertEquals(1, finishes)
        } finally {
            handle.cancelGesture()
            activity.pause().stop().destroy()
        }
    }

    @Test fun quickToolsControlsPreviewSkipsRepublishAndStopCommitsActiveDrag() {
        val app: Application = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.WRITE_SETTINGS)
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_WRITE_SETTINGS,
            Process.myUid(),
            app.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 100)
        val states = mutableListOf<QuickToolsControls.State>()
        val previews = mutableListOf<Int>()
        val commits = mutableListOf<Int>()
        val controls = QuickToolsControls(
            context = app,
            config = QuickToolsConfig(tools = emptyList(), brightness = true, volume = false),
            openWriteAccess = {},
            setSoundMode = { _, _ -> false },
            sharedTorch = null,
            onState = { states += it },
            readBrightness = { 100 },
            previewBrightness = { previews += it },
            commitBrightness = { value, settled ->
                commits += value
                settled(true)
            }
        )

        controls.start()
        val initialPublishes = states.size

        controls.previewBrightness(175)
        assertEquals(listOf(175), previews)
        assertEquals(initialPublishes, states.size)

        controls.stop()
        assertEquals(listOf(175), commits)
    }
}
