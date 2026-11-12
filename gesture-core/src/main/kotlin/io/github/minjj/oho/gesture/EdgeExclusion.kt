package io.github.minjj.oho.gesture

/** Divide the side's exclusion budget evenly, returning unused space from short handles. */
fun allocateEdgeExclusion(heights: List<Int>, budget: Int): List<Int> {
    val allocation = MutableList(heights.size) { 0 }
    var remaining = budget
    var pending = heights.count { it > 0 }
    for (index in heights.indices.sortedBy { heights[it] }) {
        if (heights[index] == 0) continue
        val share = minOf(heights[index], remaining / pending)
        allocation[index] = share
        remaining -= share
        pending--
    }
    return allocation
}
