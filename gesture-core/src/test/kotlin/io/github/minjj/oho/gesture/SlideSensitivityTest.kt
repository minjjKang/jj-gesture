package io.github.minjj.oho.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlideSensitivityTest {
    @Test fun fasterMovementAdjustsMoreOverTheSameDistanceInEitherDirection() {
        for (direction in listOf(-1, 1)) {
            fun drag(sampleIntervalMs: Long): Float {
                val sensitivity = SlideSensitivity()
                sensitivity.move(0f, 0)
                return (1..10).fold(0f) { total, step ->
                    total + sensitivity.move(direction * step * 6f, step * sampleIntervalMs)
                } * direction
            }

            val slow = drag(120)
            val medium = drag(30)
            val fast = drag(10)
            assertEquals(15f, slow, 0.001f)
            assertTrue(medium > slow)
            assertTrue(fast > medium * 1.5f)
            assertTrue(fast <= 60f)
        }
    }

    @Test fun slowCorrectionImmediatelyUsesLowerSensitivityAfterFastMovement() {
        val sensitivity = SlideSensitivity()
        assertEquals(0f, sensitivity.move(0f, 0), 0f)
        assertTrue(sensitivity.move(60f, 100) > 40f)
        assertEquals(-0.25f, sensitivity.move(59f, 120), 0.001f)
        assertEquals(0f, sensitivity.move(59f, 500), 0f)
        assertEquals(0.25f, sensitivity.move(60f, 520), 0.001f)
    }

    @Test fun staleSamplesDoNotReplaceTheLastValidPositionOrTime() {
        val sensitivity = SlideSensitivity()
        sensitivity.move(0f, 100)
        assertEquals(0.5f, sensitivity.move(2f, 140), 0.001f)
        assertEquals(0f, sensitivity.move(90f, 120), 0f)
        assertEquals(0f, sensitivity.move(91f, 140), 0f)
        assertEquals(0.5f, sensitivity.move(4f, 180), 0.001f)
    }
}
