package net.omori_sunny.create_waterparked.content.river

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.gallery.WaterTarget

/** The entire front plate counts. A moving raft should not have to hit an individual pixel. */
internal class BrassRiverSprintTargetBlock(properties: Properties) : HorizontalDirectionalBlock(properties),
    EntityBlock, WaterTarget, IWrenchable, SchematicStateFilter {

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(PHASE, SprintPhase.IDLE))
    }

    override fun codec() = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, PHASE)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = RiverSprintBlockEntity(pos, state)
    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        SHAPE[state.getValue(FACING)]

    override fun rotate(state: BlockState, rotation: Rotation) =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING))).setValue(PHASE, SprintPhase.IDLE)

    override fun mirror(state: BlockState, mirror: Mirror) =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING))).setValue(PHASE, SprintPhase.IDLE)

    override fun filterStates(existing: BlockEntity?, requested: BlockState) = requested.setValue(PHASE, SprintPhase.IDLE)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) = rotate(state, Rotation.CLOCKWISE_90)

    private fun canWrench(state: BlockState, context: UseOnContext): Boolean {
        val player = context.player ?: return false
        return state.getValue(PHASE) == SprintPhase.IDLE && player.mayBuild() && player.isAlive &&
            !player.isSpectator && player !is FakePlayer && context.level.mayInteract(player, context.clickedPos)
    }

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult =
        if (canWrench(state, context)) super.onWrenched(state, context) else InteractionResult.FAIL

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult =
        if (canWrench(state, context)) super.onSneakWrenched(state, context) else InteractionResult.FAIL

    private fun target(level: BlockGetter, pos: BlockPos) = level.getBlockEntity(pos) as? RiverSprintBlockEntity

    override fun score(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player, x: Int, y: Int): Int {
        val pos = hit.blockPos
        if (!level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos) || player.isSpectator ||
            !level.mayInteract(player, pos) || state !== level.getBlockState(pos)) return 0
        return target(level, pos)?.strike(level, player) ?: 0
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        target(level, pos)?.sample(level)
    }

    private fun progress(state: BlockState, level: BlockGetter, pos: BlockPos): Int {
        val phase = state.getValue(PHASE)
        if (phase == SprintPhase.IDLE) return 0
        // Copied states and unloaded rafts cannot restore a finish pulse.
        if (level is ServerLevel && (!level.isLoaded(pos) || target(level, pos)?.live(phase, level.gameTime) != true))
            return 0
        return phase.progress
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = progress(state, level, pos)
    override fun isSignalSource(state: BlockState) = true

    // A tide lamp above reports the full run. Side wiring only fires on the final hit.
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction): Int =
        if (direction == Direction.DOWN || state.getValue(PHASE).won) progress(state, level, pos) else 0

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        super.onRemove(state, level, pos, replacement, moving)
        if (level is ServerLevel && !replacement.`is`(this) && state.getValue(PHASE) != SprintPhase.IDLE) {
            level.updateNeighborsAt(pos, this)
            level.updateNeighbourForOutputSignal(pos, this)
        }
    }

    companion object {
        private val CODEC = simpleCodec(::BrassRiverSprintTargetBlock)
        val PHASE: EnumProperty<SprintPhase> = EnumProperty.create("phase", SprintPhase::class.java)
        fun light(state: BlockState) = state.getValue(PHASE).progress.coerceAtMost(10)

        private val SHAPE = VoxelShaper.forHorizontal(Shapes.or(
            box(.0, .0, .0, 16.0, 16.0, 2.0),
            box(2.0, .0, 2.0, 14.0, 2.0, 14.0),
            box(5.0, 2.0, 2.0, 11.0, 14.0, 10.0),
            box(4.0, 4.0, 10.0, 12.0, 12.0, 12.0),
            box(4.0, 14.0, 2.0, 12.0, 16.0, 12.0)
        ), Direction.NORTH)
    }
}
