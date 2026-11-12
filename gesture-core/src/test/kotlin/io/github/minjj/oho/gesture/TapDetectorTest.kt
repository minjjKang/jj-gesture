package io.github.minjj.oho.gesture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapDetectorTest {
    private val detector = TapDetector(slop = 10f, timeoutMs = 300)

    @Test fun successiveShortTapsAllowSmallMovement() {
        detector.down(10f, 20f, 0)
        detector.move(14f, 24f)
        assertTrue(detector.up(16f, 28f, 299))
        detector.down(10f, 20f, 350)
        assertTrue(detector.up(10f, 20f, 400))
    }

    @Test fun movementBeyondSlopDisqualifiesTapEvenAfterReturning() {
        detector.down(10f, 20f, 0)
        detector.move(18f, 28f)
        assertFalse(detector.up(10f, 20f, 100))
        detector.down(10f, 20f, 110)
        assertFalse(detector.up(10f, 31f, 150))
    }

    @Test fun holdAndCancellationDisqualifyTaps() {
        detector.down(10f, 20f, 0)
        assertFalse(detector.up(10f, 20f, 300))
        detector.down(10f, 20f, 310)
        detector.cancel()
        assertFalse(detector.up(10f, 20f, 340))
    }
}
