package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

internal enum class PoolSignSymbol : StringRepresentable {
    AHEAD, LEFT, RIGHT, SWIMMING, SLIDE, NO_DIVING, LIFEGUARD, DEPTH_1, DEPTH_2, DEPTH_3;

    private val key = name.lowercase()
    override fun getSerializedName() = key
    fun next() = entries[(ordinal + 1) % entries.size]

    // Left and right must indicate the same world direction from the reverse face.
    fun reflected() = when (this) {
        LEFT -> RIGHT
        RIGHT -> LEFT
        else -> this
    }
}

/** All sign data is a block state, so a mirrored schematic needs no auxiliary inventory or entity. */
internal class BrassPoolSignBlock(properties: Properties) :
    MountedPoolSignBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR).setValue(FACING, Direction.NORTH)
            .setValue(SYMBOL, PoolSignSymbol.AHEAD).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACE, FACING, SYMBOL, WATERLOGGED)
    }

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        if (mirror == Mirror.NONE) state else super.mirror(state, mirror).setValue(SYMBOL, state.getValue(SYMBOL).reflected())

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (player.isSpectator || !player.isAlive || !player.mainHandItem.isEmpty || !player.offhandItem.isEmpty)
            return InteractionResult.PASS
        val change = player.isShiftKeyDown
        if (change && (!player.mayBuild() || !level.mayInteract(player, pos))) return InteractionResult.PASS
        if (!level.isClientSide) {
            val back = seesBack(state, pos, player)
            val current = state.getValue(SYMBOL)
            var visible = if (back) current.reflected() else current
            if (change) {
                visible = visible.next()
                val symbol = if (back) visible.reflected() else visible
                if (!level.setBlockAndUpdate(pos, state.setValue(SYMBOL, symbol))) return InteractionResult.FAIL
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, .5f, 1.2f)
                level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
            } else {
                player.displayClientMessage(Component.translatable("create_waterparked.pool_sign.${visible.serializedName}"), true)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val facing = state.getValue(FACING)
        val eastWest = facing.axis == Direction.Axis.X
        return when (state.getValue(FACE)) {
            AttachFace.FLOOR -> if (eastWest) FLOOR_X else FLOOR_Z
            AttachFace.CEILING -> if (eastWest) HANGING_X else HANGING_Z
            AttachFace.WALL -> WALL.getValue(facing)
        }
    }

    companion object {
        private val CODEC = simpleCodec(::BrassPoolSignBlock)
        val SYMBOL: EnumProperty<PoolSignSymbol> = EnumProperty.create("symbol", PoolSignSymbol::class.java)
        private val BOARD_X = box(6.5, 2.0, .5, 9.5, 14.0, 15.5)
        private val BOARD_Z = box(.5, 2.0, 6.5, 15.5, 14.0, 9.5)
        private val FOOT = box(5.0, 0.0, 5.0, 11.0, 2.0, 11.0)
        private val FLOOR_X = Shapes.or(BOARD_X, FOOT)
        private val FLOOR_Z = Shapes.or(BOARD_Z, FOOT)
        private val HANGING_X = Shapes.or(BOARD_X, box(6.0, 14.0, 2.0, 10.0, 16.0, 6.0),
            box(6.0, 14.0, 10.0, 10.0, 16.0, 14.0))
        private val HANGING_Z = Shapes.or(BOARD_Z, box(2.0, 14.0, 6.0, 6.0, 16.0, 10.0),
            box(10.0, 14.0, 6.0, 14.0, 16.0, 10.0))
        private val WALL = mapOf(
            Direction.NORTH to box(.5, 2.0, 12.5, 15.5, 14.0, 16.0),
            Direction.EAST to box(.0, 2.0, .5, 3.5, 14.0, 15.5),
            Direction.SOUTH to box(.5, 2.0, .0, 15.5, 14.0, 3.5),
            Direction.WEST to box(12.5, 2.0, .5, 16.0, 14.0, 15.5)
        )
    }
}
