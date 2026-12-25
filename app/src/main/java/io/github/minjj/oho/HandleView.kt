package io.github.minjj.oho

import android.content.Context
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import io.github.minjj.oho.gesture.*

internal fun WindowInsets.handleAreaInsets(): Insets {
    val safe = getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
    val mandatory = getInsets(WindowInsets.Type.mandatorySystemGestures())
    return Insets.of(safe.left, maxOf(safe.top, mandatory.top), safe.right, maxOf(safe.bottom, mandatory.bottom))
}

// WindowManager constructs this input-only view with an explicit physical side, never from XML.
@SuppressLint("ViewConstructor")
class HandleView(
    context: Context,
    val id: HandleId,
    private val settings: GestureSettings,
    exclusionHeight: Int,
    private val feedback: (HandleView, CurveFrame?) -> Unit,
    private val relayTap: (HandleView, Float, Float, MotionEvent) -> Unit,
    private val beginSwipe: (HandleView, startX: Float, startY: Float) -> Boolean,
    private val beginSlide: (HandleView, SlideAction, startX: Float, startY: Float) -> SlideSession?,
    private val execute: (HandleView, Gesture, startX: Float, startY: Float, dismissedPanel: Boolean) -> Unit
) : View(context) {
    internal var onInputCancelled: (() -> Unit)? = null
    private val instantLongGesture = settings.instantLongGesture
    private val slideAction = if (settings.longGesturesEnabled(id) &&
        settings.action(id, Gesture(id.side, Direction.STRAIGHT, true)) == Action.SLIDE) {
        settings.slideAction(id)
    } else SlideAction.NONE
    private val engine = GestureEngine(
        id.side, settings.distance.toFloat(), settings.hold.toLong(), settings.angles(id.side),
        longGesturesEnabled = settings.longGesturesEnabled(id),
        slideEnabled = slideAction != SlideAction.NONE,
        longThreshold = settings.longDistance.toFloat(),
        slideHoldMs = settings.slideHold.toLong()
    )
    private val tapDetector = TapDetector(
        ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
        minOf(ViewConfiguration.getDoubleTapTimeout(), ViewConfiguration.getLongPressTimeout()).toLong()
    )
    private val density = resources.displayMetrics.density
    private var exclusionHeight = exclusionHeight
    private var x = 0f
    private var y = 0f
    private var startX = 0f
    private var startY = 0f
    private var pointer = -1
    private var swipeStarted = false
    private var dismissedPanel = false
    private var adjustSlide: SlideSession? = null
    private var hapticGesture: Gesture? = null
    private var recognitionHapticPlayed = false
    private val checkHold = Runnable {
        if (pointer >= 0) trackGesture(SystemClock.uptimeMillis())
    }
    init {
        contentDescription = id.title
    }

    internal fun updateAppearance(showHandle: Boolean) {
        setBackgroundColor(if (showHandle) id.overlayColor else Color.TRANSPARENT)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        updateExclusionRects(w, h)
    }

    fun updateExclusionHeight(value: Int) {
        if (exclusionHeight == value) return
        exclusionHeight = value
        updateExclusionRects(width, height)
    }

    private fun updateExclusionRects(w: Int, h: Int) {
        val exclusion = exclusionHeight.coerceAtMost(h)
        systemGestureExclusionRects = if (exclusion > 0) {
            val top = (h - exclusion) / 2
            listOf(Rect(0, top, w, top + exclusion))
        } else emptyList()
    }
    private fun inwardPull() = (x - startX) * if (id.side == Side.LEFT) 1 else -1

    private fun startSwipe() {
        if (swipeStarted) return
        swipeStarted = true
        dismissedPanel = beginSwipe(this, startX * density, startY * density)
    }

    private fun update(next: Gesture?) {
        val pull = inwardPull()
        val sliding = engine.slideDistance != null
        if (pointer >= 0 && (pull > 8f || sliding)) {
            feedback(this, CurveFrame(startY * density, (y - startY) * density, pull.coerceAtLeast(8f), next,
                slideAction.takeIf { sliding }))
        } else {
            feedback(this, null)
        }
    }
    private fun trackGesture(time: Long, flushSlide: Boolean = true) {
        val next = moveGesture(time, flushSlide)
        if (inwardPull() > 8f || next != null) startSwipe()
        if (settings.fastVibration && next != null && next != hapticGesture &&
            settings.action(id, next) != Action.NONE) {
            playHaptic()
            recognitionHapticPlayed = true
        }
        hapticGesture = next
        if (next?.long == true && instantLongGesture) {
            finishGesture(next)
            return
        }
        update(next)
        removeCallbacks(checkHold)
        val deadline = engine.longGestureDeadline
        if (deadline != null && next?.long == false) {
            postDelayed(checkHold, (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0))
        }
    }
    private fun moveGesture(time: Long, flushSlide: Boolean = true): Gesture? {
        val wasSliding = engine.slideDistance != null
        val next = engine.move(x, y, time)
        engine.slideDistance?.let { distance ->
            if (!wasSliding) {
                startSwipe()
                adjustSlide = beginSlide(this, slideAction, startX * density, startY * density)
            }
            adjustSlide?.move(distance, time, flushSlide)
        }
        return next
    }
    private fun finishGesture(result: Gesture?) {
        if (result != null) startSwipe()
        val panelWasDismissed = dismissedPanel
        cancelGesture()
        if (result != null) execute(this, result, startX * density, startY * density, panelWasDismissed)
    }
    internal fun performActionHaptic() {
        if (settings.fastVibration && recognitionHapticPlayed) return
        playHaptic()
    }
    private fun playHaptic() {
        if (!settings.haptics) return
        GestureHaptics.play(context, settings.vibrationStrength)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelGesture()
                hapticGesture = null
                recognitionHapticPlayed = false
                pointer = event.getPointerId(0)
                x = event.rawX / density; y = event.rawY / density
                startX = x; startY = y
                engine.down(x, y)
                tapDetector.down(event.rawX, event.rawY, event.eventTime)
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                onInputCancelled?.invoke()
                cancelGesture()
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (pointer < 0 || event.pointerCount != 1 || event.getPointerId(0) != pointer) {
                    onInputCancelled?.invoke()
                    cancelGesture(); return true
                }
                if (event.actionMasked == MotionEvent.ACTION_UP && event.flags and MotionEvent.FLAG_CANCELED != 0) {
                    onInputCancelled?.invoke()
                    cancelGesture()
                    return true
                }
                // Batched samples can include an excursion even if the finger has returned.
                val offsetX = event.rawX - event.x
                val offsetY = event.rawY - event.y
                for (i in 0 until event.historySize) {
                    val historicalX = event.getHistoricalX(i) + offsetX
                    val historicalY = event.getHistoricalY(i) + offsetY
                    tapDetector.move(historicalX, historicalY)
                    if (slideAction != SlideAction.NONE) {
                        x = historicalX / density
                        y = historicalY / density
                        trackGesture(event.getHistoricalEventTime(i), flushSlide = false)
                        if (pointer < 0) return true
                    }
                }
                x = event.rawX / density; y = event.rawY / density
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val result = moveGesture(event.eventTime, flushSlide = true)
                    val tap = tapDetector.up(event.rawX, event.rawY, event.eventTime) &&
                        !dismissedPanel && engine.slideDistance == null
                    finishGesture(result)
                    if (result == null) onInputCancelled?.invoke()
                    if (result == null && tap) {
                        relayTap(this, startX * density, startY * density, event)
                    }
                    performClick()
                } else {
                    tapDetector.move(event.rawX, event.rawY)
                    trackGesture(event.eventTime, flushSlide = true)
                }
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    fun cancelGesture() {
        pointer = -1
        swipeStarted = false
        dismissedPanel = false
        val session = adjustSlide
        adjustSlide = null
        session?.finish()
        engine.cancel()
        tapDetector.cancel()
        removeCallbacks(checkHold)
        update(null)
    }
    override fun onDetachedFromWindow() { cancelGesture(); super.onDetachedFromWindow() }
}
