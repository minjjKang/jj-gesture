package io.github.minjj.oho.gesture

import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeExclusionTest {
    @Test fun additionalHandlesKeepTheirOwnExclusion() {
        assertEquals(listOf(100, 100), allocateEdgeExclusion(listOf(180, 140), 200))
        assertEquals(listOf(50, 75, 75, 0), allocateEdgeExclusion(listOf(50, 180, 140, 0), 200))
        assertEquals(listOf(100, 80), allocateEdgeExclusion(listOf(100, 80), 200))
    }
}
