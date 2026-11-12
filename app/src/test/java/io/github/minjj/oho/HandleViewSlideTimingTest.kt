package io.github.minjj.oho

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@LooperMode(LooperMode.Mode.PAUSED)
class HandleViewSlideTimingTest {
    @Test fun recognizesStationarySlideAtItsOwnDeadlineRegardlessOfInstantExecution() {
        val context: Context = RuntimeEnvironment.getApplication()
        for (instant in listOf(false, true)) for (slideHold in listOf(200, 800)) {
            context.getSharedPreferences("gesture", Context.MODE_PRIVATE).edit().clear().commit()
            val settings = GestureSettings(context)
            settings.hold = if (slideHold == 200) 800 else 200
            settings.slideHold = slideHold
            settings.instantLongGesture = instant
            val id = HandleId(Side.LEFT, 0)
            settings.setAction(id, Gesture(id.side, Direction.STRAIGHT, true), Action.SLIDE)
            var slides = 0
            var executions = 0
            val activity = Robolectric.buildActivity(Activity::class.java).setup().visible()
            val handle = HandleView(context, id, settings, 0,
                feedback = { _, _ -> }, relayTap = { _, _, _, _ -> },
                beginSwipe = { _, _, _ -> false },
                beginSlide = { _, _, _, _ -> slides++; null },
                execute = { _, _, _, _, _ -> executions++ })
            activity.get().setContentView(handle)
            val density = context.resources.displayMetrics.density
            fun touch(action: Int, x: Float) {
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, action, x * density, 100f * density, 0)
                try {
                    handle.onTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
            try {
                touch(MotionEvent.ACTION_DOWN, 0f)
                touch(MotionEvent.ACTION_MOVE, 110f)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(slideHold.toLong() - 1))
                assertEquals(0, slides)
                assertEquals(0, executions)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1))
                assertEquals(1, slides)
                assertEquals(0, executions)
                touch(MotionEvent.ACTION_UP, 110f)
                assertEquals(1, slides)
                assertEquals(0, executions)
            } finally {
                handle.cancelGesture()
                activity.pause().stop().destroy()
            }
        }
    }
}
