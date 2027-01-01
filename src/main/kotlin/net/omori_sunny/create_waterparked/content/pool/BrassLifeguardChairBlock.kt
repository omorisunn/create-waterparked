package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer

/** The station reports a live Create passenger. An unoccupied chair has no scheduled work. */
internal class BrassLifeguardChairBlock(properties: Properties) : PoolSeatBlock(properties, DyeColor.RED) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(ON_DUTY, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(ON_DUTY)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        CHAIR[state.getValue(FACING)]

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) =
        if (state.getValue(ON_DUTY)) 15 else 0

    override fun onSeated(level: ServerLevel, pos: BlockPos) {
        val state = level.getBlockState(pos)
        if (state.`is`(this)) level.setBlockAndUpdate(pos, state.setValue(ON_DUTY, true))
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        super.onPlace(state, level, pos, old, moving)
        // Also clear a saved flag if a schematic copied an occupied chair without its rider.
        if (level is ServerLevel && state.getValue(ON_DUTY)) level.scheduleTick(pos, this, CHECK_TICKS)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val staffed = level.getEntitiesOfClass(SeatEntity::class.java, AABB(pos)).any { seat ->
            seat.blockPosition() == pos && seat.isAlive && seat.passengers.any {
                it is Player && it !is FakePlayer && it.isAlive && !it.isSpectator
            }
        }
        if (staffed != state.getValue(ON_DUTY)) level.setBlockAndUpdate(pos, state.setValue(ON_DUTY, staffed))
        else if (staffed) level.scheduleTick(pos, this, CHECK_TICKS)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) level.updateNeighbourForOutputSignal(pos, this)
        super.onRemove(state, level, pos, replacement, moving)
    }

    companion object {
        private const val CHECK_TICKS = 5
        private val CODEC = simpleCodec(::BrassLifeguardChairBlock)
        val ON_DUTY: BooleanProperty = BooleanProperty.create("on_duty")
        private val CHAIR = VoxelShaper.forHorizontal(Shapes.or(
            box(.0, .0, 1.0, 16.0, 8.0, 15.0),
            box(.0, 8.0, 13.0, 16.0, 16.0, 15.0),
            box(.0, 8.0, 2.0, 2.0, 12.0, 13.0),
            box(14.0, 8.0, 2.0, 16.0, 12.0, 13.0)
        ), Direction.NORTH)
    }
}
