package io.github.minjj.oho.gesture

import kotlin.math.atan2
import kotlin.math.hypot

enum class Side { LEFT, RIGHT }
enum class Direction { STRAIGHT, UP, DOWN }
data class Gesture(val side: Side, val direction: Direction, val long: Boolean)

/** Coordinates are density-independent screen coordinates; time is monotonic milliseconds. */
class GestureEngine(
    private val side: Side,
    private val threshold: Float = 48f,
    private val holdMs: Long = 300,
    private val angles: AngleZones = AngleZones(),
    private val longGesturesEnabled: Boolean = true,
    private val slideEnabled: Boolean = false,
    private val longThreshold: Float = threshold,
    private val slideHoldMs: Long = holdMs
) {
    private data class SlideOrigin(val y: Float, val time: Long)

    private var active = false
    private var startX = 0f
    private var startY = 0f
    private var readyAt: Long? = null
    private var longReadyAt: Long? = null
    private var direction: Direction? = null
    private var preview: Gesture? = null
    private var slideOrigin: SlideOrigin? = null
    var slideDistance: Float? = null
        private set

    val longGestureDeadline: Long?
        get() {
            if (!longGesturesEnabled || slideOrigin != null) return null
            val recognitionMs = if (slideEnabled && direction == Direction.STRAIGHT) slideHoldMs else holdMs
            return longReadyAt?.plus(recognitionMs)
        }

    fun down(x: Float, y: Float) {
        cancel()
        active = true
        startX = x
        startY = y
    }

    fun move(x: Float, y: Float, time: Long): Gesture? {
        if (!active) return null
        val dx = (x - startX) * if (side == Side.LEFT) 1 else -1
        val dy = y - startY
        slideOrigin?.let { origin ->
            if (time >= origin.time) slideDistance = origin.y - y
            return null
        }
        // Recognition and retreat use displacement from the touch start in every direction.
        val distance = hypot(dx, dy)
        if (dx < -12f || (readyAt != null && distance < 24f)) { cancel(); return null }
        if (distance < threshold) {
            readyAt = null
            longReadyAt = null
            direction = null
            return null
        }
        val angle = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        if (angle > angles.upOuter || angle < -angles.downOuter) { cancel(); return null }
        val next = when {
            direction == Direction.UP && angle > angles.upInner - 5 -> Direction.UP
            direction == Direction.DOWN && angle < -(angles.downInner - 5) -> Direction.DOWN
            direction == Direction.STRAIGHT && angle in -(angles.downInner + 5).toDouble()..(angles.upInner + 5).toDouble() -> Direction.STRAIGHT
            angle > angles.upInner -> Direction.UP
            angle < -angles.downInner -> Direction.DOWN
            else -> Direction.STRAIGHT
        }
        if (distance < longThreshold) {
            longReadyAt = null
        } else if (next != direction || longReadyAt == null) {
            longReadyAt = time
        }
        if (next != direction || readyAt == null) readyAt = time
        direction = next
        val long = longGestureDeadline?.let { time >= it } ?: false
        if (slideEnabled && long && next == Direction.STRAIGHT) {
            slideOrigin = SlideOrigin(y, time)
            slideDistance = 0f
            return null
        }
        val current = preview
        if (current != null && current.direction == next && current.long == long) return current
        return Gesture(side, next, long).also { preview = it }
    }

    fun up(x: Float, y: Float, time: Long): Gesture? {
        val result = move(x, y, time)
        cancel()
        return result
    }

    fun cancel() {
        active = false
        readyAt = null
        longReadyAt = null
        direction = null
        preview = null
        slideOrigin = null
        slideDistance = null
    }
}
