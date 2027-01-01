package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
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
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.park.RescueAid
import net.omori_sunny.create_waterparked.game.cancelBlockTicksAfter

internal enum class ReelPhase(val ticks: Int) : StringRepresentable {
    READY(0), OUT(20), MISSED(40), REWINDING(RescueAid.COOLDOWN_TICKS);
    override fun getSerializedName() = name.lowercase()
}

/** The ring is a permanent part of the reel. The OUT tick frees copies or reloaded reels whose transient ring is gone. */
internal class BrassRescueReelBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(WATERLOGGED, false).setValue(PHASE, ReelPhase.READY))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, WATERLOGGED, PHASE)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        placementState(context).setValue(FACING, context.horizontalDirection)
            .takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) =
        canSupportCenter(level, pos.below(), Direction.UP)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.DOWN && !canSurvive(state, level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        REEL[state.getValue(FACING)]

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    private fun canWrench(context: UseOnContext): Boolean {
        val player = context.player ?: return false
        return player.isAlive && !player.isSpectator && player.mayBuild() &&
            context.level.mayInteract(player, context.clickedPos)
    }

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (!canWrench(context) ||
            !context.level.isUnobstructed(rotate(state, Rotation.CLOCKWISE_90), context.clickedPos, CollisionContext.empty()))
            return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult =
        if (canWrench(context)) super.onSneakWrenched(state, context) else InteractionResult.FAIL

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (state.getValue(PHASE) == ReelPhase.REWINDING) 15 else 0

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) {
            if (state.getValue(PHASE) == ReelPhase.OUT) ReelLine.at(level, pos)?.discard()
            // A previous miss must not unlock a new reel after two seconds or block its longer rewind.
            level.cancelBlockTicksAfter(pos, this)
            level.updateNeighbourForOutputSignal(pos, this)
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        val phase = state.getValue(PHASE)
        val previous = if (old.`is`(this)) old.getValue(PHASE) else ReelPhase.READY
        if (phase != previous) {
            if (previous != ReelPhase.READY) level.cancelBlockTicksAfter(pos, this)
            if (phase != ReelPhase.READY) level.scheduleTick(pos, this, phase.ticks)
        }
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        // A tick selected before the old reel was broken must not release its replacement.
        if (level.blockTicks.hasScheduledTick(pos, this)) return
        val phase = state.getValue(PHASE)
        if (phase == ReelPhase.OUT && ReelLine.at(level, pos) != null)
            level.scheduleTick(pos, this, phase.ticks)
        else if (phase != ReelPhase.READY)
            level.setBlockAndUpdate(pos, state.setValue(PHASE, ReelPhase.READY))
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || player.isShiftKeyDown || player is FakePlayer || !player.isAlive || player.isSpectator ||
            !level.mayInteract(player, pos)) return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state && state.getValue(PHASE) == ReelPhase.READY)
            ReelLine.take(level, pos, state, player)
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassRescueReelBlock)
        val PHASE: EnumProperty<ReelPhase> = EnumProperty.create("phase", ReelPhase::class.java)
        private val REEL = VoxelShaper.forHorizontal(Shapes.or(
            box(3.0, .0, 4.0, 13.0, 3.0, 12.0),
            box(1.0, 2.0, 1.0, 15.0, 16.0, 14.0)
        ), Direction.NORTH)

        // The north-facing line guide opens at (8, 9, 1) on the 16-pixel model.
        fun outlet(pos: BlockPos, facing: Direction): Vec3 =
            Vec3.atCenterOf(pos).add(.0, 1.0 / 16, .0).relative(facing, 7.0 / 16)
    }
}
