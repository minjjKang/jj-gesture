package io.github.minjj.oho

import android.content.Context
import android.os.Vibrator
import android.view.MotionEvent
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class HandleViewHapticsTest {
    private lateinit var settings: GestureSettings
    private lateinit var handle: HandleView
    private lateinit var vibrator: Vibrator
    private var executions = 0
    private var density = 1f

    @Before fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("gesture", Context.MODE_PRIVATE).edit().clear().commit()
        settings = GestureSettings(context)
        settings.fastVibration = true
        val id = HandleId(Side.LEFT, 0)
        settings.setAction(id, Gesture(Side.LEFT, Direction.STRAIGHT, false), Action.BACK)
        settings.setAction(id, Gesture(Side.LEFT, Direction.STRAIGHT, true), Action.HOME)
        vibrator = context.getSystemService(Vibrator::class.java)
        shadowOf(vibrator).setHasVibrator(true)
        density = context.resources.displayMetrics.density
        handle = HandleView(context, id, settings, 0,
            feedback = { _, _ -> }, relayTap = { _, _, _, _ -> },
            beginSwipe = { _, _, _ -> false }, beginSlide = { _, _, _, _ -> null },
            execute = { view, _, _, _, _ -> executions++; view.performActionHaptic() })
    }

    @Test fun vibratesOnRecognitionWithoutExecutingOrRepeatingOnRelease() {
        touch(MotionEvent.ACTION_DOWN, 0f, 0)
        touch(MotionEvent.ACTION_MOVE, 60f, 10)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(0, executions)

        vibrator.cancel()
        touch(MotionEvent.ACTION_MOVE, 65f, 20)
        assertFalse(shadowOf(vibrator).isVibrating)
        touch(MotionEvent.ACTION_UP, 65f, 30)
        assertFalse(shadowOf(vibrator).isVibrating)
        assertEquals(1, executions)

        touch(MotionEvent.ACTION_DOWN, 0f, 40)
        touch(MotionEvent.ACTION_MOVE, 60f, 50)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun disabledFastVibrationKeepsReleaseFeedback() {
        settings.fastVibration = false
        touch(MotionEvent.ACTION_DOWN, 0f, 0)
        touch(MotionEvent.ACTION_MOVE, 60f, 10)
        assertFalse(shadowOf(vibrator).isVibrating)
        touch(MotionEvent.ACTION_UP, 60f, 20)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(1, executions)
    }

    @Test fun longGestureRecognitionProvidesNewFeedbackBeforeRelease() {
        touch(MotionEvent.ACTION_DOWN, 0f, 0)
        touch(MotionEvent.ACTION_MOVE, 110f, 10)
        vibrator.cancel()
        touch(MotionEvent.ACTION_MOVE, 110f, 310)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(0, executions)
        vibrator.cancel()
        touch(MotionEvent.ACTION_UP, 110f, 320)
        assertFalse(shadowOf(vibrator).isVibrating)
        assertEquals(1, executions)
    }

    @Test fun disablingHapticsSuppressesRecognitionAndReleaseFeedback() {
        settings.haptics = false
        touch(MotionEvent.ACTION_DOWN, 0f, 0)
        touch(MotionEvent.ACTION_MOVE, 60f, 10)
        assertFalse(shadowOf(vibrator).isVibrating)
        touch(MotionEvent.ACTION_UP, 60f, 20)
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    @Test fun cancelledGestureDoesNotExecuteAndNextGestureCanVibrate() {
        touch(MotionEvent.ACTION_DOWN, 0f, 0)
        touch(MotionEvent.ACTION_MOVE, 60f, 10)
        touch(MotionEvent.ACTION_CANCEL, 60f, 20)
        assertEquals(0, executions)
        vibrator.cancel()
        touch(MotionEvent.ACTION_DOWN, 0f, 30)
        touch(MotionEvent.ACTION_MOVE, 60f, 40)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    private fun touch(action: Int, x: Float, time: Long) {
        val event = MotionEvent.obtain(0, time, action, x * density, 100f * density, 0)
        try {
            handle.onTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
