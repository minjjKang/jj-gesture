package io.github.minjj.oho.gesture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeConfirmationTest {
    @Test fun confirmsOnlyMatchingConsecutiveReleasesWithinOneSecond() {
        val gate = SwipeConfirmation()
        val left = Gesture(Side.LEFT, Direction.UP, false)
        assertFalse(gate.accept(0, left, 0))
        assertFalse(gate.accept(0, left, 1001))
        assertFalse(gate.accept(1, left, 1010))
        assertFalse(gate.accept(1, left.copy(side = Side.RIGHT), 1020))
        assertFalse(gate.accept(1, left, 1030))
        assertFalse(gate.accept(1, left.copy(direction = Direction.DOWN), 1040))
        assertFalse(gate.accept(1, left, 1050))
        assertTrue(gate.accept(1, left, 2050))
        assertFalse(gate.accept(1, left, 2051))
        gate.clear()
        assertFalse(gate.accept(1, left, 2052))
    }
}
