package net.omori_sunny.create_waterparked.content.pool

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.shapes.CollisionContext

internal abstract class GlasshouseFixtureBlock(properties: Properties) : TerraceFixtureBlock(properties) {
    // The schematicannon clears WATERLOGGED before setting a block. Retain real destination sources.
    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        if (!level.isClientSide && !state.getValue(WATERLOGGED) && oldState.`is`(Blocks.WATER) && oldState.fluidState.isSource)
            level.setBlock(pos, state.setValue(WATERLOGGED, true), UPDATE_CLIENTS)
    }
}

/** A free-standing, glazed roof course. Clear and smoked panels share all of their joints. */
internal class BrassSkylightBlock(properties: Properties, val smoked: Boolean) : GlasshouseFixtureBlock(properties) {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(PROFILE, SkylightProfile.SINGLE).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, PROFILE, WATERLOGGED)
    }

    private fun join(state: BlockState, level: LevelAccessor, pos: BlockPos): BlockState {
        val dir = state.getValue(FACING)
        fun heading(side: Direction): Direction? {
            val at = pos.relative(side)
            if (level is Level && !level.isLoaded(at)) return null
            val neighbor = level.getBlockState(at)
            return if (neighbor.block is BrassSkylightBlock) neighbor.getValue(FACING) else null
        }
        return state.setValue(PROFILE, SkylightProfile.resolve(dir, heading(dir.counterClockWise),
            heading(dir.clockWise), heading(dir), heading(dir.opposite)))
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val dir = (context as? SkylightItem.Course)?.uphill ?: context.horizontalDirection
        return join(placementState(context).setValue(FACING, dir), context.level, context.clickedPos)
    }

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        // Printing part of a roof can leave a saved corner with no adjoining panels.
        if (level.isClientSide) return
        val current = level.getBlockState(pos)
        if (!current.`is`(this)) return
        val actual = join(current, level, pos)
        if (actual !== current) level.setBlock(pos, actual, UPDATE_CLIENTS)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        super.updateShape(state, side, neighbor, level, pos, neighborPos)
        return if (side.axis.isHorizontal) join(state, level, pos) else state
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val pos = context.clickedPos
        val level = context.level
        val rotated = join(rotate(state, Rotation.CLOCKWISE_90), level, pos)
        if (!level.isUnobstructed(rotated, pos, CollisionContext.empty())) return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun rotate(state: BlockState, rotation: Rotation) =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror) =
        if (mirror == Mirror.NONE) state else state.setValue(FACING, mirror.mirror(state.getValue(FACING)))
            .setValue(PROFILE, state.getValue(PROFILE).reflected())

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        SkylightGeometry.get(state.getValue(PROFILE), state.getValue(FACING))

    override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos) =
        !smoked && !state.getValue(WATERLOGGED)

    override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos) =
        if (smoked) level.maxLightLevel else super.getLightBlock(state, level, pos)

    companion object {
        private val CODEC = RecordCodecBuilder.mapCodec<BrassSkylightBlock> { builder ->
            builder.group(propertiesCodec<BrassSkylightBlock>(), Codec.BOOL.fieldOf("smoked").forGetter { it.smoked })
                .apply(builder, ::BrassSkylightBlock)
        }
        val PROFILE: EnumProperty<SkylightProfile> = EnumProperty.create("profile", SkylightProfile::class.java)
    }
}
