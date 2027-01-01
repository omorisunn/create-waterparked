package net.omori_sunny.create_waterparked.content.court

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult

/** A persistent fifteen-point display. The comparator and tide lamps read the very same block state. */
internal abstract class ScoreCabinetBlock(properties: Properties) : HorizontalDirectionalBlock(properties), IWrenchable {
    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(POINTS, 0))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, POINTS)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun hasAnalogOutputSignal(state: BlockState) = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = state.getValue(POINTS)

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) level.updateNeighbourForOutputSignal(pos, this)
        super.onRemove(state, level, pos, replacement, moving)
    }

    protected fun award(level: ServerLevel, pos: BlockPos, state: BlockState, points: Int): Int {
        val old = state.getValue(POINTS)
        val score = minOf(LIMIT, old + points)
        if (score <= old || !level.setBlockAndUpdate(pos, state.setValue(POINTS, score))) return 0
        if (score == LIMIT) level.playSound(null, pos, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, .7f, 1.25f)
        return score - old
    }

    protected open fun canReset(state: BlockState, player: Player) = player.mayBuild()

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.isAlive || player.isSpectator || !level.mayInteract(player, pos))
            return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state) {
            if (player.isShiftKeyDown && canReset(state, player)) {
                if (level.setBlockAndUpdate(pos, state.setValue(POINTS, 0)))
                    level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, .55f, .65f)
            } else if (!player.isShiftKeyDown) {
                player.displayClientMessage(Component.translatable("$descriptionId.score", state.getValue(POINTS)), true)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        const val LIMIT = 15
        val POINTS: IntegerProperty = IntegerProperty.create("points", 0, LIMIT)
    }
}
