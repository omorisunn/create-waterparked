package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockSetType
import net.minecraft.world.level.block.state.properties.DoorHingeSide
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * The rail, tab and fabric are selectable but never obstruct traffic. Both halves report
 * whether the curtain is drawn. There is no player tracking, lock or block entity.
 */
internal class ChangingCurtainBlock(properties: Properties) : DoorBlock(BlockSetType.IRON, properties), IWrenchable {
    override fun codec() = CODEC

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val level = context.level
        val pos = context.clickedPos
        if (!level.getFluidState(pos).isEmpty || !level.getFluidState(pos.above()).isEmpty) return null
        return super.getStateForPlacement(context)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        // Vanilla accepts any DoorBlock as a matching half, including a different color or a solid door.
        val pairSide = if (state.getValue(HALF) == DoubleBlockHalf.LOWER) Direction.UP else Direction.DOWN
        if (side == pairSide && !neighbor.`is`(this)) return Blocks.AIR.defaultBlockState()
        return super.updateShape(state, side, neighbor, level, pos, neighborPos)
    }

    private fun alignedBase(level: Level, pos: BlockPos, state: BlockState): BlockPos? {
        val upper = state.getValue(HALF) == DoubleBlockHalf.UPPER
        val pair = level.getBlockState(if (upper) pos.below() else pos.above())
        if (level.getBlockState(pos) !== state || !pair.`is`(this) || pair.getValue(HALF) == state.getValue(HALF)) return null
        return if (upper) pos.below() else pos
    }

    private fun Player.canUse(level: Level, base: BlockPos): Boolean =
        isAlive && !isSpectator && level.mayInteract(this, base) && level.mayInteract(this, base.above())

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        val base = alignedBase(level, pos, state) ?: return InteractionResult.PASS
        if (!player.canUse(level, base)) return InteractionResult.PASS
        if (level is ServerLevel && !state.getValue(POWERED))
            move(level, base, player, !state.getValue(OPEN), powered = false)
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun setOpen(entity: Entity?, level: Level, state: BlockState, pos: BlockPos, open: Boolean) {
        if (level !is ServerLevel || state.getValue(POWERED)) return
        val base = alignedBase(level, pos, state) ?: return
        if (entity is Player && !entity.canUse(level, base)) return
        move(level, base, entity, open, powered = false)
    }

    private fun move(level: ServerLevel, base: BlockPos, source: Entity?, open: Boolean, powered: Boolean) {
        val state = level.getBlockState(base)
        val next = state.setValue(OPEN, open).setValue(POWERED, powered)
        if (next === state || !level.setBlockAndUpdate(base, next)) return
        // DoorBlock synchronizes the top through a shape update, which omits comparator notifications.
        level.updateNeighbourForOutputSignal(base.above(), this)
        if (open == state.getValue(OPEN)) return
        level.playSound(null, base, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, .85f, if (open) 1.2f else .8f)
        level.gameEvent(source, if (open) GameEvent.BLOCK_OPEN else GameEvent.BLOCK_CLOSE, base)
    }

    private fun powered(level: Level, base: BlockPos) =
        level.hasNeighborSignal(base) || level.hasNeighborSignal(base.above())

    private fun syncPower(level: ServerLevel, pos: BlockPos, state: BlockState) {
        val base = alignedBase(level, pos, state) ?: return
        val signal = powered(level, base)
        if (signal != state.getValue(POWERED) || signal && !state.getValue(OPEN))
            move(level, base, null, open = signal, powered = signal)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level is ServerLevel && block !== this) syncPower(level, pos, state)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        super.onPlace(state, level, pos, old, moving)
        if (level !is ServerLevel || state.getValue(HALF) != DoubleBlockHalf.LOWER) return
        // Give a schematic time to place both halves and any nearby power sources.
        if (state.getValue(POWERED) != powered(level, pos) || state.getValue(POWERED) && !state.getValue(OPEN))
            level.scheduleTick(pos, this, 1)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) =
        syncPower(level, pos, state)

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) level.updateNeighbourForOutputSignal(pos, this)
        super.onRemove(state, level, pos, replacement, moving)
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (state.getValue(OPEN)) 0 else 15

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val level = context.level
        val player = context.player ?: return InteractionResult.PASS
        val base = alignedBase(level, context.clickedPos, state) ?: return InteractionResult.FAIL
        if (!player.mayBuild() || !player.canUse(level, base)) return InteractionResult.FAIL
        if (level is ServerLevel && level.setBlockAndUpdate(base, level.getBlockState(base).cycle(HINGE))) {
            level.playSound(null, base, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, .6f, 1.35f)
            level.gameEvent(player, GameEvent.BLOCK_CHANGE, base)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val level = context.level
        val player = context.player ?: return InteractionResult.PASS
        val base = alignedBase(level, context.clickedPos, state) ?: return InteractionResult.FAIL
        if (!player.mayBuild() || !player.canUse(level, base)) return InteractionResult.FAIL
        // Only the lower half has a drop. Either half should return the same single stack.
        val hit = BlockHitResult(base.center, context.clickedFace, base, false)
        return super<IWrenchable>.onSneakWrenched(level.getBlockState(base), UseOnContext(player, context.hand, hit))
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val face = state.getValue(FACING)
        if (!state.getValue(OPEN)) return DRAWN[face]
        val index = (if (state.getValue(HALF) == DoubleBlockHalf.UPPER) 2 else 0) +
            (if (state.getValue(HINGE) == DoorHingeSide.RIGHT) 1 else 0)
        return GATHERED[index][face]
    }

    companion object {
        private val CODEC = simpleCodec(::ChangingCurtainBlock)
        private val DRAWN = VoxelShaper.forHorizontal(box(.0, .0, 5.0, 16.0, 16.0, 11.0), Direction.NORTH)
        private val GATHERED = Array(4) { index ->
            val low = if (index and 1 == 0) .0 else 11.0
            val bundle = box(low, .0, 5.0, low + 5, 16.0, 11.0)
            val shape = if (index < 2) bundle else Shapes.or(bundle, box(.0, 14.0, 5.0, 16.0, 16.0, 11.0))
            VoxelShaper.forHorizontal(shape, Direction.NORTH)
        }
    }
}
