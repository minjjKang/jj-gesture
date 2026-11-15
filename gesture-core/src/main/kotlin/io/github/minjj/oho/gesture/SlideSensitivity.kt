package io.github.minjj.oho.gesture

import kotlin.math.abs

/** Converts slide samples in dp and monotonic milliseconds to sensitivity-adjusted deltas. */
class SlideSensitivity {
    private var previousTime: Long? = null
    private var previousDistance = 0f
    private var speed = 0f

    fun move(distance: Float, time: Long): Float {
        val lastTime = previousTime
        if (lastTime == null) {
            previousTime = time
            previousDistance = distance
            return 0f
        }
        val elapsedMs = time - lastTime
        if (elapsedMs <= 0) return 0f

        val delta = distance - previousDistance
        previousTime = time
        previousDistance = distance

        val speedDpPerSecond = (abs(delta) * 1_000f / elapsedMs).coerceAtMost(FAST_SPEED_DP_PER_SECOND)
        // Smooth acceleration while letting slow corrections reduce sensitivity immediately.
        speed = minOf(speedDpPerSecond, speed + (speedDpPerSecond - speed) *
            (elapsedMs / (elapsedMs + ACCELERATION_SMOOTHING_MS)))
        val speedFraction = ((speed - SLOW_SPEED_DP_PER_SECOND) /
            (FAST_SPEED_DP_PER_SECOND - SLOW_SPEED_DP_PER_SECOND)).coerceIn(0f, 1f)
        return delta * (SLOW_SENSITIVITY + (1f - SLOW_SENSITIVITY) * speedFraction)
    }

    private companion object {
        const val SLOW_SPEED_DP_PER_SECOND = 60f
        const val FAST_SPEED_DP_PER_SECOND = 500f
        const val SLOW_SENSITIVITY = 0.25f
        const val ACCELERATION_SMOOTHING_MS = 24f
    }
}
