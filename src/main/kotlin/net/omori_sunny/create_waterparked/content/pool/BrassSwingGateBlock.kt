package net.omori_sunny.create_waterparked.content.pool

import com.mojang.serialization.MapCodec
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer

/** Power lifts the latch temporarily. HELD records the guest's setting independently of that signal. */
internal class BrassSwingGateBlock(properties: Properties) : ParkGateBlock(properties) {
    override fun codec(): MapCodec<FenceGateBlock> = GATE_CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(HELD, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(HELD)
    }

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (state.getValue(OPEN)) 15 else 0

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        (if (state.getValue(OPEN)) FOLDED else CLOSED)[state.getValue(FACING)]

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.offhandItem.isEmpty || !player.isAlive ||
            player.isSpectator || player is FakePlayer || !level.mayInteract(player, pos)) return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state && !level.hasNeighborSignal(pos)) {
            val held = !state.getValue(HELD)
            var next = state.setValue(HELD, held)
            if (!state.getValue(OPEN)) {
                val facing = state.getValue(FACING)
                val side = facing.stepX * (player.x - pos.x - .5) + facing.stepZ * (player.z - pos.z - .5)
                if (side > 0) next = next.setValue(FACING, facing.opposite)
            }
            applyGate(level, pos, state, next, false, player)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level !is ServerLevel) return
        val signal = level.hasNeighborSignal(pos)
        if (signal != state.getValue(POWERED)) applyGate(level, pos, state, state, signal)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        if (!state.getValue(WATERLOGGED) && old.`is`(Blocks.WATER) && old.fluidState.isSource)
            level.setBlock(pos, state.setValue(WATERLOGGED, true), UPDATE_CLIENTS)
        // Schematic copies have the original manual latch, but their power and occupants belong to this site.
        val requested = state.getValue(HELD) || state.getValue(POWERED)
        if (!state.canSurvive(level, pos) || state.getValue(POWERED) != level.hasNeighborSignal(pos) ||
            requested && !state.getValue(OPEN)) level.scheduleTick(pos, this, 1)
        else if (!requested && state.getValue(OPEN)) level.scheduleTick(pos, this, RETRY_TICKS)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (!state.canSurvive(level, pos)) level.destroyBlock(pos, true)
        else applyGate(level, pos, state, state, level.hasNeighborSignal(pos))
    }

    private fun applyGate(level: ServerLevel, pos: BlockPos, state: BlockState, updated: BlockState,
                          powered: Boolean, player: Player? = null) {
        val requested = powered || updated.getValue(HELD)
        val waiting = !requested && state.getValue(OPEN) && occupied(level, pos, state)
        moveGate(level, pos, state, requested || waiting, powered, updated, player)
        if (waiting) level.scheduleTick(pos, this, RETRY_TICKS)
    }

    companion object {
        private val GATE_CODEC: MapCodec<FenceGateBlock> = simpleCodec(::BrassSwingGateBlock)
        val HELD: BooleanProperty = BooleanProperty.create("held")
        private val HINGES = Shapes.or(box(.0, .0, 5.5, 3.0, 16.0, 10.5), box(13.0, .0, 5.5, 16.0, 16.0, 10.5))
        private val CLOSED = VoxelShaper.forHorizontal(
            Shapes.or(HINGES, box(3.0, 3.0, 6.5, 13.0, 14.0, 9.5)), Direction.NORTH)
        private val FOLDED = VoxelShaper.forHorizontal(Shapes.or(HINGES,
            box(.0, 3.0, 1.5, 3.0, 14.0, 5.5), box(13.0, 3.0, 1.5, 16.0, 14.0, 5.5)), Direction.NORTH)
    }
}
