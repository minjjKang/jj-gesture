package io.github.minjj.oho

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.minjj.oho.gesture.BottomGesture
import io.github.minjj.oho.gesture.BottomGestureEngine
import io.github.minjj.oho.gesture.TapDetector

@SuppressLint("ViewConstructor")
internal class BottomHandleView(
    context: Context,
    settings: GestureSettings,
    private val execute: (BottomGesture) -> Unit,
    private val relayTap: (View, Float, Float, MotionEvent) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val engine = BottomGestureEngine(settings.distance.toFloat(), settings.longDistance.toFloat(), settings.hold.toLong())
    private val tap = TapDetector(ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
        minOf(ViewConfiguration.getDoubleTapTimeout(), ViewConfiguration.getLongPressTimeout()).toLong())
    private var tracking = false
    private var startX = 0f
    private var startY = 0f

    init { contentDescription = context.getString(R.string.bottom_handle) }

    fun cancelGesture() {
        tracking = false
        engine.cancel()
        tap.cancel()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                tracking = true
                engine.down(startX / density, startY / density)
                tap.down(startX, startY, event.eventTime)
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelGesture()
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!tracking) return true
                if (event.pointerCount != 1 || event.flags and MotionEvent.FLAG_CANCELED != 0) {
                    cancelGesture()
                    return true
                }
                val offsetX = event.rawX - event.x
                val offsetY = event.rawY - event.y
                for (i in 0 until event.historySize) {
                    val x = event.getHistoricalX(i) + offsetX
                    val y = event.getHistoricalY(i) + offsetY
                    engine.move(x / density, y / density, event.getHistoricalEventTime(i))
                    tap.move(x, y)
                }
                val x = event.rawX / density
                val y = event.rawY / density
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    tracking = false
                    val gesture = engine.up(x, y, event.eventTime)
                    val tapped = tap.up(event.rawX, event.rawY, event.eventTime)
                    if (gesture != null) execute(gesture)
                    else if (tapped) {
                        performClick()
                        relayTap(this, startX, startY, event)
                    }
                } else {
                    engine.move(x, y, event.eventTime)
                    tap.move(event.rawX, event.rawY)
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDetachedFromWindow() {
        cancelGesture()
        super.onDetachedFromWindow()
    }
}
