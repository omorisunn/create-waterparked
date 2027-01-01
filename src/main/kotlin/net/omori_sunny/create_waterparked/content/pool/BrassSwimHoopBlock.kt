package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.requirement.SpecialBlockItemRequirement
import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.equipment.wrench.IWrenchable
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.content.pool.HoopFrame.PIECE
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

internal class SwimHoopItem(block: Block) : BlockItem(block, Properties()) {
    override fun placeBlock(context: BlockPlaceContext, state: BlockState): Boolean {
        val override = context.itemInHand[DataComponents.BLOCK_STATE]
        if (override != null && override.apply(state) !== state) return false
        val placed = HoopFrame.build(context.level, context.clickedPos, state, context.player)
        if (!placed && !context.level.isClientSide) ParkFeedback.error(context.player)
        return placed
    }
}

/** One physical, water-preserving frame. Only its center samples swimmers and only its foot emits power. */
internal class BrassSwimHoopBlock(properties: Properties) : RaceSignalBlock(properties),
    SimpleWaterloggedBlock, IWrenchable, SpecialBlockItemRequirement, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(PIECE, HoopPiece.BASE).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(PIECE, WATERLOGGED)
    }

    override fun rotate(state: BlockState, rotation: Rotation) =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        if (mirror == Mirror.NONE) state else state.setValue(FACING, mirror.mirror(state.getValue(FACING)))
            .setValue(PIECE, state.getValue(PIECE).reflected())

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection)
            .setValue(WATERLOGGED, context.level.getFluidState(context.clickedPos).type == Fluids.WATER)

    override fun getRequiredItems(state: BlockState, blockEntity: BlockEntity?) =
        if (state.getValue(PIECE) == HoopPiece.BASE) ItemRequirement(ItemRequirement.ItemUseType.CONSUME, asItem())
        else ItemRequirement.INVALID

    override fun filterStates(existing: BlockEntity?, requested: BlockState) = requested.setValue(TRIGGERED, false)

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        if (level !is ServerLevel || state.getValue(PIECE) != HoopPiece.BASE) return
        val dir = state.getValue(FACING)
        val foot = HoopFrame.baseState(level, pos, dir) ?: return
        // A schematicannon pays for the foot alone. Derive each helper's fluid from its actual destination.
        if (!HoopFrame.complete(level, pos, dir) && !HoopFrame.build(level, pos, foot, null, printed = true)) {
            if (level.getBlockState(pos) === foot) level.destroyBlock(pos, true)
            return
        }
        level.blockUpdated(pos, this)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        if (state.getValue(PIECE) != HoopPiece.BASE) return true
        val floor = pos.below()
        return level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
    }

    override fun getFluidState(state: BlockState) =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState()
        return state
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        HoopGeometry.shape(state.getValue(PIECE), state.getValue(FACING))

    override fun isSignalSource(state: BlockState) = state.getValue(PIECE) == HoopPiece.BASE

    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) =
        if (isSignalSource(state)) super.getSignal(state, level, pos, direction) else 0

    override fun getDirectSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) =
        if (direction == Direction.UP) getSignal(state, level, pos, direction) else 0

    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) {
        if (level !is ServerLevel || entity !is Player || state.getValue(PIECE) != HoopPiece.CENTER ||
            !state.getValue(WATERLOGGED)) return
        val base = pos.below()
        val dir = state.getValue(FACING)
        val foot = HoopFrame.baseState(level, base, dir) ?: return
        if (foot.getValue(TRIGGERED) || !HoopContacts.crosses(level, pos, this, dir, entity)) return
        if (!HoopFrame.complete(level, base, dir, wet = true) || level.blockTicks.hasScheduledTick(base, this) ||
            !pulse(level, base, foot)) return
        HoopContacts.clear(level, pos)
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 1.4f)
        level.sendParticles(ParticleTypes.BUBBLE, pos.x + .5, pos.y + .5, pos.z + .5, 16, .3, .32, .3, .03)
    }

    /** Strong power through the support needs both edges, even when the lamp sits beside the floor. */
    private fun updateFloor(level: ServerLevel, pos: BlockPos, state: BlockState) {
        if (!isSignalSource(state) || !state.getValue(TRIGGERED)) return
        if (Direction.Plane.HORIZONTAL.all { level.isLoaded(pos.relative(it)) })
            level.updateNeighborsAt(pos.below(), this)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        super.onPlace(state, level, pos, oldState, moving)
        updateFloor(level, pos, state)
        // Create clears the printed WATERLOGGED bit. Preserve an actual source at the destination,
        // while leaving dry builds dry and ordinary bucket operations untouched.
        val part = state.getValue(PIECE)
        val dir = state.getValue(FACING)
        if (part == HoopPiece.CENTER) HoopContacts.clear(level, pos)
        if (oldState.`is`(this) && oldState.getValue(PIECE) == part && oldState.getValue(FACING) == dir) return
        if (!state.getValue(WATERLOGGED) && oldState.fluidState.type == Fluids.WATER && oldState.fluidState.isSource)
            level.setBlock(pos, state.setValue(WATERLOGGED, true), HoopFrame.FLAGS)
        // Validate raw structure imports once. Normal item placement writes a complete frame, foot last.
        if (part != HoopPiece.BASE || !state.canSurvive(level, pos) || !HoopFrame.complete(level, pos, dir))
            level.scheduleTick(pos, this, 2)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val part = state.getValue(PIECE)
        val dir = state.getValue(FACING)
        val base = part.base(pos, dir)
        if (part == HoopPiece.BASE) {
            if (!state.canSurvive(level, pos) || !HoopFrame.complete(level, base, dir, allowUnloaded = true))
                level.destroyBlock(pos, true)
            else super.tick(state, level, pos, random)
            return
        }
        if (level.isLoaded(base) && HoopFrame.baseState(level, base, dir) == null) {
            level.setBlock(pos, state.fluidState.createLegacyBlock(), HoopFrame.FLAGS)
            return
        }
        if (part == HoopPiece.CENTER) HoopContacts.clean(level, pos, this)
        // Reconcile either side of a seam after a neighboring chunk was edited in isolation.
        val crown = part == HoopPiece.CROWN && HoopFrame.spansChunks(base, dir)
        if (crown && !HoopFrame.complete(level, base, dir, allowUnloaded = true)) {
            level.destroyBlock(base, true)
            return
        }
        if (crown || HoopFrame.seam(base, pos)) level.scheduleTick(pos, this, 100 + random.nextInt(20))
    }

    override fun onDestroyedByPlayer(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                     willHarvest: Boolean, fluid: FluidState): Boolean {
        val part = state.getValue(PIECE)
        if (level is ServerLevel && part != HoopPiece.BASE && (!willHarvest || player.isCreative)) {
            val dir = state.getValue(FACING)
            val base = part.base(pos, dir)
            if (HoopFrame.baseState(level, base, dir) != null) return level.destroyBlock(base, false)
        }
        return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel) {
            updateFloor(level, pos, state)
            val part = state.getValue(PIECE)
            val dir = state.getValue(FACING)
            // A reprinted hoop can turn in place, replacing the anchor without changing block type.
            if (!replacement.`is`(this) || replacement.getValue(PIECE) != part || replacement.getValue(FACING) != dir) {
                val base = part.base(pos, dir)
                if (part == HoopPiece.CENTER) HoopContacts.clear(level, pos)
                if (part == HoopPiece.BASE) HoopFrame.clear(level, base, dir)
                else if (HoopFrame.baseState(level, base, dir) != null) {
                    if (replacement.`is`(this)) level.scheduleTick(base, this, 1)
                    else level.destroyBlock(base, true)
                }
            }
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    private fun anchor(state: BlockState, context: UseOnContext): BlockPos? {
        val player = context.player ?: return null
        val level = context.level
        val dir = state.getValue(FACING)
        val base = state.getValue(PIECE).base(context.clickedPos, dir)
        return base.takeIf { level.getBlockState(context.clickedPos) === state &&
            HoopFrame.permitted(level, it, dir, player) && HoopFrame.complete(level, it, dir) }
    }

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val pos = anchor(state, context) ?: return InteractionResult.FAIL
        val level = context.level
        if (level is ServerLevel) {
            val foot = level.getBlockState(pos)
            val dir = foot.getValue(FACING)
            if (foot.getValue(TRIGGERED)) return InteractionResult.CONSUME
            if (!HoopFrame.build(level, pos, foot.setValue(FACING, dir.clockWise), context.player, dir)) {
                ParkFeedback.error(context.player)
                return InteractionResult.CONSUME
            }
            IWrenchable.playRotateSound(level, pos)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val pos = anchor(state, context) ?: return InteractionResult.FAIL
        val hit = BlockHitResult(pos.center, context.clickedFace, pos, false)
        return super<IWrenchable>.onSneakWrenched(context.level.getBlockState(pos),
            UseOnContext(player, context.hand, hit))
    }

    private companion object {
        val CODEC = simpleCodec(::BrassSwimHoopBlock)
    }
}
