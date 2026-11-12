package io.github.minjj.oho.gesture

data class AngleZones(
    val upOuter: Int = 70,
    val upInner: Int = 30,
    val downInner: Int = 30,
    val downOuter: Int = 70
) {
    val boundaries get() = listOf(-90, -upOuter, -upInner, downInner, downOuter, 90)

    /** Move one boundary without crossing the adjacent sector. */
    fun moveBoundary(index: Int, angle: Int): AngleZones = when (index) {
        1 -> copy(upOuter = (-angle).coerceIn(upInner + 5, 90))
        2 -> copy(upInner = (-angle).coerceIn(5, upOuter - 5))
        3 -> copy(downInner = angle.coerceIn(5, downOuter - 5))
        4 -> copy(downOuter = angle.coerceIn(downInner + 5, 90))
        else -> this
    }
}
