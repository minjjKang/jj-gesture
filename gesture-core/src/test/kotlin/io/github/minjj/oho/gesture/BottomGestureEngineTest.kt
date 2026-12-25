package io.github.minjj.oho.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BottomGestureEngineTest {
    private val engine = BottomGestureEngine(48f, 96f, 300)

    @Test fun shortAndHeldUpwardStrokesCommitOnceOnRelease() {
        engine.down(0f, 200f)
        assertEquals(BottomGesture.UP, engine.up(0f, 150f, 200))
        engine.down(0f, 200f)
        engine.move(0f, 100f, 300)
        assertEquals(BottomGesture.UP, engine.move(0f, 100f, 599))
        assertEquals(BottomGesture.UP_HOLD, engine.up(0f, 100f, 600))
        assertNull(engine.up(0f, 100f, 601))
    }

    @Test fun horizontalDirectionsUsePhysicalCoordinatesAndRetreatResetsHold() {
        engine.down(100f, 200f)
        assertEquals(BottomGesture.LEFT, engine.up(50f, 199f, 5))
        engine.down(100f, 200f)
        assertEquals(BottomGesture.RIGHT, engine.up(150f, 201f, 5))
        engine.down(100f, 200f)
        engine.move(100f, 100f, 0)
        engine.move(100f, 155f, 299)
        assertEquals(BottomGesture.UP, engine.up(100f, 100f, 310))
    }

    @Test fun downwardMotionCancellationAndSubthresholdReleaseProduceNoAction() {
        engine.down(0f, 0f)
        engine.move(0f, 60f, 10)
        assertNull(engine.up(0f, -60f, 20))
        engine.down(0f, 0f)
        assertNull(engine.up(47f, 0f, 20))
        engine.down(0f, 0f)
        engine.move(0f, -100f, 20)
        engine.cancel()
        assertNull(engine.up(0f, -100f, 400))
    }
}
