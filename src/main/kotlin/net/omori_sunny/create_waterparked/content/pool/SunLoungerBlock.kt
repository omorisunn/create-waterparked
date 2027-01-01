package net.omori_sunny.create_waterparked.content.pool

import com.mojang.serialization.codecs.RecordCodecBuilder
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

internal enum class Backrest : StringRepresentable {
    RAISED, RECLINED, FLAT;
    override fun getSerializedName() = name.lowercase()
}

/** The flat setting also serves as a separate, recoverable extension at the foot of a chair. */
internal class SunLoungerBlock(properties: Properties, color: DyeColor) : PoolSeatBlock(properties, color, adjustable = true) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(BACKREST, Backrest.RAISED))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(BACKREST)
    }

    private fun canRaise(level: BlockGetter, pos: BlockPos): Boolean {
        val above = pos.above()
        return level.getBlockState(above).getCollisionShape(level, above).isEmpty
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val state = super.getStateForPlacement(context) ?: return null
        return if (canRaise(context.level, context.clickedPos)) state else state.setValue(BACKREST, Backrest.RECLINED)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        val result = super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return if (side == Direction.UP && state.getValue(BACKREST) == Backrest.RAISED && !canRaise(level, pos))
            result.setValue(BACKREST, Backrest.RECLINED) else result
    }

    override fun adjust(state: BlockState, level: ServerLevel, pos: BlockPos, player: Player) {
        val next = when (state.getValue(BACKREST)) {
            Backrest.RAISED -> Backrest.RECLINED
            Backrest.RECLINED -> Backrest.FLAT
            Backrest.FLAT -> if (canRaise(level, pos)) Backrest.RAISED else Backrest.RECLINED
        }
        val changed = state.setValue(BACKREST, next)
        if (!level.isUnobstructed(changed, pos, CollisionContext.empty()) || !level.setBlockAndUpdate(pos, changed)) return
        level.playSound(null, pos, SoundEvents.WOODEN_TRAPDOOR_CLOSE, SoundSource.BLOCKS, .55f, 1.25f)
        level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
    }

    override fun skipRendering(state: BlockState, neighbor: BlockState, side: Direction): Boolean =
        side.axis == state.getValue(FACING).axis && neighbor.`is`(this) && neighbor.getValue(FACING).axis == side.axis

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(BACKREST))[state.getValue(FACING)]

    companion object {
        private val CODEC = RecordCodecBuilder.mapCodec<SunLoungerBlock> { builder ->
            builder.group(propertiesCodec<SunLoungerBlock>(), DyeColor.CODEC.fieldOf("color").forGetter { it.color })
                .apply(builder, ::SunLoungerBlock)
        }
        val BACKREST: EnumProperty<Backrest> = EnumProperty.create("backrest", Backrest::class.java)
        private val SHAPES = Backrest.entries.associateWith { pose ->
            val base = box(.0, .0, .0, 16.0, 8.0, 16.0)
            val shape = when (pose) {
                Backrest.RAISED -> Shapes.or(base, box(1.0, 8.0, 13.0, 15.0, 20.0, 16.0))
                Backrest.RECLINED -> Shapes.or(base, box(1.0, 8.0, 13.0, 15.0, 14.0, 16.0))
                Backrest.FLAT -> base
            }
            VoxelShaper.forHorizontal(shape, Direction.NORTH)
        }
    }
}
