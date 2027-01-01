package net.omori_sunny.create_waterparked.content.pool

import kotlin.math.abs

/** Signed distances are measured from the vertical plane through a hoop's center. */
internal class SwimPassage {
    private var side = 0
    private var previous = 0.0
    private var last = Long.MIN_VALUE

    fun expired(tick: Long) = side == 0 || tick < last || tick - last > WINDOW

    /** Arm only after the body has cleared one side. Touching or backing out never counts. */
    fun visit(tick: Long, depth: Double, across: Double, rise: Double, halfWidth: Double, halfHeight: Double): Boolean {
        if (!fits(across, rise, halfWidth, halfHeight) || !depth.isFinite() || abs(depth) > .5 + halfWidth) {
            side = 0
            return false
        }
        if (expired(tick) || abs(depth - previous) > .95) side = 0
        previous = depth
        last = tick
        val clear = halfWidth + .01
        val sample = when {
            depth <= -clear -> -1
            depth >= clear -> 1
            else -> 0
        }
        if (sample == 0) return false
        if (side == -sample) {
            side = 0
            return true
        }
        side = sample
        return false
    }

    companion object {
        const val WINDOW = 3

        /** The octagonal opening is two blocks across with clipped corners. Check the entire swim box. */
        fun fits(across: Double, rise: Double, halfWidth: Double, halfHeight: Double): Boolean {
            val x = abs(across) + halfWidth
            val y = abs(rise) + halfHeight
            return halfWidth > .0 && halfHeight > .0 && x <= .985 && y <= .985 && x + y <= 1.36
        }
    }
}
