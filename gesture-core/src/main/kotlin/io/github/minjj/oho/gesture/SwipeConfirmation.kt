package io.github.minjj.oho.gesture

/** Confirms two releases on the same physical handle within one second. */
class SwipeConfirmation {
    private var pending: Gesture? = null
    private var slot = -1
    private var firstTime = 0L

    fun accept(handleSlot: Int, gesture: Gesture, time: Long): Boolean {
        if (slot == handleSlot && pending == gesture && time - firstTime in 0..1000L) {
            clear()
            return true
        }
        slot = handleSlot
        pending = gesture
        firstTime = time
        return false
    }

    fun clear() { pending = null }
}
