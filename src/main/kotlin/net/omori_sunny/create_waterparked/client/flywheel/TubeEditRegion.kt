package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.core.BlockPos

/**
 * Rebuild any curve that touches an edited joint or one of its immediate neighbors.
 * Test membership against the original edit set while discovering neighbors, so an
 * arbitrary visual iteration order cannot expand the region along a whole slide.
 */
internal class TubeEditRegion(private val edited: Set<BlockPos>) {
    private val joints = HashSet(edited)

    fun observe(first: BlockPos, second: BlockPos) {
        if (first in edited) joints.add(second)
        if (second in edited) joints.add(first)
    }

    fun includes(pos: BlockPos): Boolean = pos in joints
}
