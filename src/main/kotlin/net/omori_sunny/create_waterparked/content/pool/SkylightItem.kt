package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayer

/** A click on an existing roof continues one course. Sneaking always uses ordinary adjacent placement. */
internal class SkylightItem(block: Block) : BlockItem(block, Properties()) {
    internal class Course(context: BlockPlaceContext, pos: BlockPos, val uphill: Direction) :
        BlockPlaceContext(context.level, context.player, context.hand, context.itemInHand,
            BlockHitResult(pos.center, context.clickedFace, pos, false))

    override fun updatePlacementContext(context: BlockPlaceContext): BlockPlaceContext? {
        val player = context.player ?: return context
        if (context.replacingClickedOnBlock() || context.isSecondaryUseActive || player is FakePlayer) return context
        val side = context.clickedFace
        val source = context.clickedPos.relative(side.opposite)
        val level = context.level
        if (!level.isLoaded(source)) return null
        val prior = level.getBlockState(source)
        if (prior.block !is BrassSkylightBlock) return context
        val dir = prior.getValue(FACING)
        val offset = context.clickLocation.subtract(source.center)
        val high = offset.x * dir.stepX + offset.z * dir.stepZ >= .0
        val dest = when {
            side.axis.isHorizontal && side.axis != dir.axis -> context.clickedPos
            side == dir || side.axis.isVertical && high -> source.above().relative(dir)
            else -> source.below().relative(dir.opposite)
        }
        // Diagonal extension can target a different claim, chunk or reach than the original hit.
        if (!player.isAlive || player.isSpectator || !player.mayBuild() || !level.isLoaded(dest) ||
            !level.worldBorder.isWithinBounds(dest) || !player.canInteractWithBlock(dest, .0) ||
            !level.mayInteract(player, dest) || !player.mayUseItemAt(dest, side, context.itemInHand)) return null
        val state = level.getBlockState(dest)
        if (!state.isAir && !(state.`is`(Blocks.WATER) && state.fluidState.isSource)) return null
        return Course(context, dest, dir).takeIf { it.clickedPos == dest && it.canPlace() }
    }
}
