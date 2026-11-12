package io.github.minjj.oho.gesture

import org.junit.Assert.*
import org.junit.Test

class GestureEngineTest {
    @Test fun diagonalDistanceUsesDisplacementFromTouchStartOnBothEdges() {
        for (side in Side.entries) for (verticalSign in listOf(-1, 1)) {
            val sign = if (side == Side.LEFT) 1 else -1
            val direction = if (verticalSign < 0) Direction.UP else Direction.DOWN
            val engine = GestureEngine(side, threshold = 60f, longGesturesEnabled = false)
            engine.down(200f, 200f)
            assertNull(engine.move(200f + sign * 35.4f, 200f + verticalSign * 47.2f, 100))
            assertEquals(Gesture(side, direction, false),
                engine.move(200f + sign * 36f, 200f + verticalSign * 48f, 200))
            // Returning inside the radius must not count the distance already travelled.
            assertNull(engine.up(200f + sign * 30f, 200f + verticalSign * 40f, 300))
        }
    }

    @Test fun diagonalLongDistanceRequiresHoldAndRestartsAfterRadialRetreat() {
        for (side in Side.entries) for (verticalSign in listOf(-1, 1)) {
            val sign = if (side == Side.LEFT) 1 else -1
            val direction = if (verticalSign < 0) Direction.UP else Direction.DOWN
            val engine = GestureEngine(side, longThreshold = 70f)
            engine.down(200f, 200f)
            assertEquals(Gesture(side, direction, false),
                engine.move(200f + sign * 41.4f, 200f + verticalSign * 55.2f, 100))
            assertNull(engine.longGestureDeadline)
            engine.move(200f + sign * 42f, 200f + verticalSign * 56f, 200)
            assertEquals(500L, engine.longGestureDeadline)
            assertEquals(false,
                engine.move(200f + sign * 41.4f, 200f + verticalSign * 55.2f, 499)?.long)
            assertNull(engine.longGestureDeadline)
            engine.move(200f + sign * 42f, 200f + verticalSign * 56f, 500)
            assertEquals(800L, engine.longGestureDeadline)
            assertEquals(false,
                engine.move(200f + sign * 42f, 200f + verticalSign * 56f, 799)?.long)
            assertEquals(Gesture(side, direction, true),
                engine.up(200f + sign * 42f, 200f + verticalSign * 56f, 800))
        }
    }

    @Test fun steepDiagonalRemainsRecognizedWithLessThan24DpHorizontalMovement() {
        for (side in Side.entries) for (verticalSign in listOf(-1, 1)) {
            val sign = if (side == Side.LEFT) 1 else -1
            val direction = if (verticalSign < 0) Direction.UP else Direction.DOWN
            val engine = GestureEngine(side)
            engine.down(200f, 200f)
            assertEquals(Gesture(side, direction, false),
                engine.move(200f + sign * 18f, 200f + verticalSign * 48f, 100))
            assertEquals(Gesture(side, direction, true),
                engine.up(200f + sign * 18f, 200f + verticalSign * 48f, 400))
        }
    }

    @Test fun longGestureRequiresItsOwnDistanceAndHoldTimeOnBothEdges() {
        for (side in Side.entries) {
            val sign = if (side == Side.LEFT) 1 else -1
            val engine = GestureEngine(side, longThreshold = 96f)
            engine.down(0f, 0f)
            assertEquals(false, engine.move(sign * 48f, 0f, 100)?.long)
            assertEquals(false, engine.move(sign * 95f, 0f, 1000)?.long)
            assertNull(engine.longGestureDeadline)
            assertEquals(false, engine.move(sign * 96f, 0f, 1100)?.long)
            assertEquals(1400L, engine.longGestureDeadline)
            assertEquals(false, engine.move(sign * 96f, 0f, 1399)?.long)
            assertEquals(true, engine.up(sign * 96f, 0f, 1400)?.long)
        }
    }

    @Test fun retreatingBelowLongDistanceRestartsLongHoldWithoutLosingShortGesture() {
        val engine = GestureEngine(Side.LEFT, longThreshold = 96f)
        engine.down(0f, 0f)
        engine.move(96f, 0f, 100)
        assertEquals(false, engine.move(95f, 0f, 399)?.long)
        assertNull(engine.longGestureDeadline)
        engine.move(96f, 0f, 400)
        assertEquals(700L, engine.longGestureDeadline)
        assertEquals(false, engine.up(95f, 0f, 800)?.long)
    }

    @Test fun slideStartsAtHoldDeadlineAndContinuesUntilReleaseOnBothEdges() {
        for (side in Side.entries) {
            val x = if (side == Side.LEFT) 48f else -48f
            for (vertical in listOf(-20f, 20f)) {
                val engine = GestureEngine(side, slideEnabled = true)
                engine.down(0f, 0f)
                assertEquals(Gesture(side, Direction.STRAIGHT, false), engine.move(x, 0f, 100))
                assertEquals(Gesture(side, Direction.STRAIGHT, false), engine.move(x, 0f, 399))
                assertNull(engine.slideDistance)
                assertNull(engine.move(x, 0f, 400))
                assertEquals(0f, engine.slideDistance)
                assertNull(engine.move(x, vertical, 450))
                assertEquals(-vertical, engine.slideDistance)
                assertNull(engine.longGestureDeadline)
                assertNull(engine.move(0f, -vertical, 500))
                assertEquals(vertical, engine.slideDistance)
                assertNull(engine.up(x, 0f, 600))
                assertNull(engine.slideDistance)
            }
        }
    }

    @Test fun slideUsesItsOwnRecognitionTimeOnBothEdges() {
        for (side in Side.entries) for ((hold, slideHold) in listOf(800L to 200L, 200L to 800L)) {
            val x = if (side == Side.LEFT) 96f else -96f
            val engine = GestureEngine(side, holdMs = hold, slideEnabled = true,
                longThreshold = 96f, slideHoldMs = slideHold)
            engine.down(0f, 0f)
            engine.move(x, 0f, 100)
            assertEquals(100 + slideHold, engine.longGestureDeadline)
            assertEquals(Gesture(side, Direction.STRAIGHT, false), engine.move(x, 0f, 99 + slideHold))
            assertNull(engine.slideDistance)
            assertNull(engine.move(x, 0f, 100 + slideHold))
            assertEquals(0f, engine.slideDistance)
            assertNull(engine.longGestureDeadline)
        }
    }

    @Test fun slideTimingDoesNotChangeOtherLongGestures() {
        for (side in Side.entries) for (direction in Direction.entries) {
            val x = if (side == Side.LEFT) 100f else -100f
            val y = when (direction) { Direction.UP -> -100f; Direction.DOWN -> 100f; else -> 0f }
            val engine = GestureEngine(side, holdMs = 500, slideEnabled = direction != Direction.STRAIGHT,
                slideHoldMs = 200)
            engine.down(0f, 0f)
            engine.move(x, y, 100)
            assertEquals(600L, engine.longGestureDeadline)
            assertEquals(Gesture(side, direction, false), engine.move(x, y, 599))
            assertEquals(Gesture(side, direction, true), engine.up(x, y, 600))
        }
    }

    @Test fun slideRecognitionRestartsAfterRetreatAndDirectionChange() {
        val engine = GestureEngine(Side.LEFT, holdMs = 200, slideEnabled = true,
            longThreshold = 96f, slideHoldMs = 800)
        engine.down(0f, 0f)
        engine.move(96f, 0f, 100)
        engine.move(95f, 0f, 899)
        assertNull(engine.longGestureDeadline)
        engine.move(96f, 0f, 900)
        assertEquals(1700L, engine.longGestureDeadline)
        engine.move(96f, -96f, 1000)
        assertEquals(1200L, engine.longGestureDeadline)
        assertEquals(Gesture(Side.LEFT, Direction.UP, true), engine.move(96f, -96f, 1200))
        engine.move(96f, 0f, 1300)
        assertEquals(2100L, engine.longGestureDeadline)
        assertEquals(Gesture(Side.LEFT, Direction.STRAIGHT, false), engine.move(96f, 0f, 2099))
        assertNull(engine.slideDistance)
        assertNull(engine.move(96f, 0f, 2100))
        assertEquals(0f, engine.slideDistance)
    }

    @Test fun slideMeasuresMovementFromHoldPositionWithoutApplyingEarlierMovement() {
        val engine = GestureEngine(Side.LEFT, slideEnabled = true)
        engine.down(0f, 0f)
        engine.move(80f, 0f, 100)
        assertEquals(Gesture(Side.LEFT, Direction.STRAIGHT, false), engine.move(80f, -20f, 399))
        assertNull(engine.slideDistance)
        assertNull(engine.move(80f, -20f, 400))
        assertEquals(0f, engine.slideDistance)
        engine.move(80f, -40f, 450)
        assertEquals(20f, engine.slideDistance)
        engine.move(80f, -10f, 399)
        assertEquals(20f, engine.slideDistance)
    }

    @Test fun disablingLongGesturesAlsoDisablesSlide() {
        val engine = GestureEngine(Side.RIGHT, longGesturesEnabled = false, slideEnabled = true)
        engine.down(0f, 0f)
        engine.move(-48f, 0f, 100)
        assertNull(engine.longGestureDeadline)
        assertEquals(Gesture(Side.RIGHT, Direction.STRAIGHT, false), engine.move(-48f, 16f, 500))
        assertNull(engine.slideDistance)
        engine.cancel()
        assertNull(engine.slideDistance)
    }

    @Test fun changingDirectionResetsHoldAndDiagonalLongGestureDoesNotStartSlide() {
        val engine = GestureEngine(Side.LEFT, slideEnabled = true)
        engine.down(0f, 0f)
        engine.move(80f, 0f, 100)
        assertEquals(Gesture(Side.LEFT, Direction.UP, false), engine.move(80f, -80f, 350))
        assertEquals(Gesture(Side.LEFT, Direction.UP, true), engine.move(80f, -80f, 650))
        assertNull(engine.slideDistance)
        assertEquals(Gesture(Side.LEFT, Direction.STRAIGHT, false), engine.move(80f, 0f, 700))
        assertNull(engine.move(80f, 0f, 1000))
        assertEquals(0f, engine.slideDistance)
        engine.cancel()
        engine.down(0f, 0f)
        assertEquals(Gesture(Side.LEFT, Direction.STRAIGHT, false), engine.move(80f, 0f, 1100))
        assertNull(engine.slideDistance)
    }

    @Test fun diagonalSwipeWithoutAnInwardStartRemainsADirectionalGesture() {
        val engine = GestureEngine(Side.LEFT, slideEnabled = true)
        engine.down(0f, 0f)
        assertEquals(Gesture(Side.LEFT, Direction.UP, false), engine.move(48f, -48f, 100))
        assertEquals(Gesture(Side.LEFT, Direction.UP, false), engine.up(68f, -68f, 150))
    }

    @Test fun configuredAngleChangesMirroredGestureClassification() {
        for (side in Side.entries) {
            val x = if (side == Side.LEFT) 100f else -100f
            val narrow = GestureEngine(side, angles = AngleZones(upInner = 20, downInner = 45))
            narrow.down(0f, 0f)
            assertEquals(Direction.UP, narrow.up(x, -60f, 100)?.direction)
            val wide = GestureEngine(side, angles = AngleZones(upInner = 45, downInner = 20))
            wide.down(0f, 0f)
            assertEquals(Direction.STRAIGHT, wide.up(x, -60f, 100)?.direction)
            wide.down(0f, 0f)
            assertEquals(Direction.DOWN, wide.up(x, 60f, 100)?.direction)
        }
    }
    @Test fun outerBoundaryAndHandleDragStayOrdered() {
        val angles = AngleZones().moveBoundary(1, -40).moveBoundary(2, -75)
        assertEquals(listOf(-90, -40, -35, 30, 70, 90), angles.boundaries)
        val engine = GestureEngine(Side.LEFT, angles = angles)
        engine.down(0f, 0f)
        assertNull(engine.up(100f, -110f, 100))
        engine.down(0f, 0f)
        assertEquals(Direction.DOWN, engine.up(100f, 110f, 100)?.direction)
    }
    @Test fun mirroredEdgesAndAllDirections() {
        for (side in Side.entries) for (direction in Direction.entries) {
            val engine = GestureEngine(side)
            engine.down(200f, 200f)
            val x = if (side == Side.LEFT) 280f else 120f
            val y = when (direction) { Direction.UP -> 120f; Direction.DOWN -> 280f; else -> 200f }
            assertEquals(Gesture(side, direction, false), engine.up(x, y, 10))
            assertNull(engine.up(x, y, 20))
        }
    }
    @Test fun holdStartsAfterThresholdAndWorksWithoutMovement() {
        val engine = GestureEngine(Side.LEFT)
        engine.down(0f, 0f)
        assertNull(engine.move(20f, 0f, 1000))
        assertNull(engine.longGestureDeadline)
        assertFalse(engine.move(60f, 0f, 2000)!!.long)
        assertEquals(2300L, engine.longGestureDeadline)
        assertFalse(engine.move(60f, 0f, 2299)!!.long)
        assertTrue(engine.move(60f, 0f, 2300)!!.long)
        assertTrue(engine.up(60f, 0f, 2301)!!.long)
        assertNull(engine.longGestureDeadline)
    }
    @Test fun disabledLongGesturesStayShortAfterHold() {
        val engine = GestureEngine(Side.RIGHT, longGesturesEnabled = false)
        engine.down(100f, 0f)
        assertFalse(engine.move(40f, 0f, 100)!!.long)
        assertNull(engine.longGestureDeadline)
        assertEquals(Gesture(Side.RIGHT, Direction.STRAIGHT, false), engine.up(40f, 0f, 800))
    }
    @Test fun retreatAndCancelAreTerminal() {
        val engine = GestureEngine(Side.LEFT)
        engine.down(0f, 0f); engine.move(80f, 0f, 10)
        assertNull(engine.move(10f, 0f, 30))
        assertNull(engine.longGestureDeadline)
        assertNull(engine.up(80f, 0f, 400))
        engine.down(0f, 0f); engine.cancel()
        assertNull(engine.up(80f, 0f, 400))
    }
    @Test fun directionChangeRestartsHold() {
        val engine = GestureEngine(Side.LEFT)
        engine.down(0f, 0f); engine.move(80f, 0f, 10)
        assertFalse(engine.move(80f, -80f, 300)!!.long)
        assertEquals(600L, engine.longGestureDeadline)
        assertTrue(engine.up(80f, -80f, 600)!!.long)
    }
    @Test fun verticalOutwardAndTapDoNotExecute() {
        for ((x, y) in listOf(-60f to 0f, 50f to 200f, 4f to 2f)) {
            val engine = GestureEngine(Side.LEFT); engine.down(0f, 0f)
            assertNull(engine.up(x, y, 500))
        }
    }
    @Test fun angleHysteresisAvoidsBoundaryJitter() {
        val engine = GestureEngine(Side.LEFT); engine.down(0f, 0f)
        assertEquals(Direction.STRAIGHT, engine.move(100f, -50f, 0)!!.direction)
        assertEquals(Direction.STRAIGHT, engine.move(100f, -65f, 50)!!.direction)
        assertEquals(Direction.UP, engine.move(100f, -80f, 100)!!.direction)
        assertEquals(Direction.UP, engine.move(100f, -50f, 150)!!.direction)
    }
}
