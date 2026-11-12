package io.github.minjj.oho.gesture

class TapDetector(private val slop: Float, private val timeoutMs: Long) {
    private var eligible = false
    private var startX = 0f
    private var startY = 0f
    private var downTime = 0L

    fun down(x: Float, y: Float, time: Long) {
        startX = x
        startY = y
        downTime = time
        eligible = true
    }

    fun move(x: Float, y: Float) {
        val dx = x - startX
        val dy = y - startY
        if (dx * dx + dy * dy > slop * slop) eligible = false
    }

    fun up(x: Float, y: Float, time: Long): Boolean {
        move(x, y)
        val tap = eligible && time - downTime in 0 until timeoutMs
        cancel()
        return tap
    }

    fun cancel() { eligible = false }
}
