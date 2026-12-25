package io.github.minjj.oho.gesture

import kotlin.math.abs

enum class BottomGesture { UP, UP_HOLD, LEFT, RIGHT }

/** Distances are in dp. Only releasing the finger commits an action. */
class BottomGestureEngine(
    private val distance: Float,
    private val longDistance: Float,
    private val holdMs: Long
) {
    private var active = false
    private var originX = 0f
    private var originY = 0f
    private var holdStart: Long? = null

    fun down(x: Float, y: Float) {
        active = true
        originX = x
        originY = y
        holdStart = null
    }

    fun move(x: Float, y: Float, time: Long): BottomGesture? {
        if (!active) return null
        val dx = x - originX
        val rise = originY - y
        val horizontal = abs(dx)
        if (rise < -distance && -rise >= horizontal) {
            cancel()
            return null
        }
        if (rise >= maxOf(horizontal, distance)) {
            if (rise >= longDistance) {
                val start = holdStart ?: time
                holdStart = start
                if (time - start >= holdMs) return BottomGesture.UP_HOLD
            } else {
                holdStart = null
            }
            return BottomGesture.UP
        }
        holdStart = null
        if (horizontal < distance) return null
        return if (dx < 0) BottomGesture.LEFT else BottomGesture.RIGHT
    }

    fun up(x: Float, y: Float, time: Long): BottomGesture? =
        move(x, y, time).also { cancel() }

    fun cancel() {
        active = false
        holdStart = null
    }
}
