package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** Clip pool impacts and spray against the waterline in this column. */
internal open class PoolSurfaceClip(from: Vec3, to: Vec3, context: CollisionContext = CollisionContext.empty()) :
    ClipContext(from, to, Block.COLLIDER, Fluid.ANY, context) {

    private companion object {
        val surfaces = Array(9) { n ->
            Shapes.box(.0, .0, .0, 1.0, (n / 9f).toDouble(), 1.0)
        }
    }

    override fun getFluidShape(state: FluidState, level: BlockGetter, pos: BlockPos): VoxelShape {
        if (state.type !== Fluids.WATER && state.type !== Fluids.FLOWING_WATER)
            return super.getFluidShape(state, level, pos)
        // FlowingFluid caches by state. The same source state is a full block under
        // water and 8/9 high at the surface. Use the height at this particular column.
        val height = state.getHeight(level, pos)
        if (height == 1f) return Shapes.block()
        val n = state.amount
        if (n in surfaces.indices && height == n / 9f) return surfaces[n]
        return Shapes.box(.0, .0, .0, 1.0, height.toDouble(), 1.0)
    }
}
