package net.omori_sunny.create_waterparked.content.gallery

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext

/** A pulse long enough for adjacent counters to see, with a gap before the next full-pressure shot. */
internal class BrassSplashTargetBlock(properties: Properties) : HorizontalDirectionalBlock(properties),
    WaterTarget, IWrenchable, SchematicStateFilter {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(RING, 0))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, RING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        WaterTarget.TARGET_CASE[state.getValue(FACING)]

    override fun filterStates(existing: BlockEntity?, requested: BlockState) = requested.setValue(RING, 0)
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) = power(state)

    override fun score(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player, x: Int, y: Int): Int {
        if (state.getValue(RING) != 0) return 0
        val ring = GalleryArt.ring(x, y)
        if (ring == 0 || !level.setBlockAndUpdate(hit.blockPos, state.setValue(RING, ring))) return 0
        level.scheduleTick(hit.blockPos, this, PULSE)
        return ring
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level is ServerLevel && !old.`is`(this) && power(state) > 0) level.scheduleTick(pos, this, PULSE)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (power(state) > 0) level.setBlockAndUpdate(pos, state.setValue(RING, 0))
    }

    companion object {
        private val CODEC = simpleCodec(::BrassSplashTargetBlock)
        private const val PULSE = 8
        val RING: IntegerProperty = IntegerProperty.create("ring", 0, 3)
        fun power(state: BlockState) = state.getValue(RING) * 5
    }
}
