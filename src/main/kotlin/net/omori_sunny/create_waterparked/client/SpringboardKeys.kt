package net.omori_sunny.create_waterparked.client

/**
 * A toggle belongs to a physical press. In toggle-crouch mode the mapped
 * value can change repeatedly before the corresponding key-up event.
 * Keep real taps even when both events arrive between movement ticks.
 */
internal class SpringboardKeys {
    private var physicalShift = false
    private var pendingShift = false
    private var pendingForward = false
    private var lastShift = false
    var ownsShift = false
        private set
    var blockForward = false
        private set
    var forward = false
        private set

    fun pressShift() {
        if (physicalShift) return
        physicalShift = true
        pendingShift = true
        // A W tap before Shift belongs to walking onto the deck.
        pendingForward = false
    }

    fun releaseShift() { physicalShift = false }
    fun pressForward() { pendingForward = true }

    /** Mapped-only controls (such as controllers) can supply a rising edge
     * when no keyboard or mouse press owns the current hold. */
    fun sample(shift: Boolean, up: Boolean): Boolean {
        if (pendingShift || !physicalShift && !shift) ownsShift = false
        val toggle = pendingShift || (!physicalShift && !ownsShift && shift && !lastShift)
        if (!up || pendingForward) blockForward = false
        forward = pendingForward || (!toggle && up && !blockForward)
        lastShift = shift
        pendingShift = false
        pendingForward = false
        return toggle
    }

    fun capture(enter: Boolean, up: Boolean) {
        ownsShift = true
        // Ignore W carried in from walking, but accept a new W pressed
        // after Shift in the same tick. Cancelling takes precedence over W.
        if (up && (!enter || !forward)) blockForward = true
    }

    fun end() {
        blockForward = true
        pendingForward = false
    }

    fun cancel() {
        pendingShift = false
        pendingForward = false
        if (physicalShift) lastShift = true
        physicalShift = false
    }
}
