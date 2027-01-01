package net.omori_sunny.create_waterparked.content.attachment.refill

import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract

/** Quantities are in mB. The charge quota applies to each player, once per crossing. */
internal enum class RefillSize(val capacity: Int, val quota: Int, val outlets: Int) {
    MICRO(250, 25, 1),
    MEDIUM(1000, 100, 2),
    LARGE(2000, 250, 3),
    JUMBO(4000, 500, 5);

    val id = "slide_refill_${name.lowercase()}"
    val rinseCost = outlets * 25
    // The model origin is on the outer wall. Seat the nozzle slightly
    // inside the liner even on a profiled tube. Outlets run along its axis.
    fun inset(ctx: SlideAttachmentModelContext): Double {
        val profile = ctx.radius.toDouble() / ctx.baseRadius
        val position = (ctx.radius + ctx.wallThickness - .1f).toDouble()
        return position - SlideAnchorLiftContract.innerRadius(ctx.baseRadius.toDouble(),profile) +
            (if (this == MICRO) 1.0 else 2.0) / 16
    }
    fun outlet(i: Int) = (i - (outlets-1)*.5) * (if (this == MEDIUM) 4.0 else 5.0) / 16

    fun signal(stored: Int) = if (stored <= 0) 0 else 1 + 14 * minOf(stored, capacity) / capacity

    companion object {
        private val sizes = entries.associateBy { it.id }
        fun byId(id: String) = sizes[id]

        /** Share a shortage equally, returning the unused part of a nearly full
         * blaster to the pool. Rounding ties follow the raft's seat order. */
        fun distribute(available: Int, needs: IntArray): IntArray {
            val shares = IntArray(needs.size)
            var left = available
            while (left > 0) {
                val pending = needs.indices.count { shares[it] < needs[it] }
                if (pending == 0) break
                val slice = maxOf(1, left / pending)
                for (i in needs.indices) {
                    if (shares[i] >= needs[i]) continue
                    val moved = minOf(left, slice, needs[i] - shares[i])
                    shares[i] += moved
                    left -= moved
                    if (left == 0) break
                }
            }
            return shares
        }
    }
}
