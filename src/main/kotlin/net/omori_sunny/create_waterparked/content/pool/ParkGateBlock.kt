package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Explosion
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SimpleWaterloggedBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import java.util.function.BiConsumer

private val ANY_ENTITY = EntityTypeTest.forClass(Entity::class.java)

/** Inspect only a closing arm or a newly clipped rope. A dropped ticket cannot prop a gate open. */
internal fun Level.hasQueueObstacle(area: AABB): Boolean {
    val occupants = ArrayList<Entity>(1)
    getEntities(ANY_ENTITY, area, { e ->
        e.isAlive && !e.isSpectator && (e is LivingEntity || e.isVehicle || e.isPushable || e.canBeCollidedWith())
    }, occupants, 1)
    return occupants.isNotEmpty()
}

internal fun LevelReader.supportsQueue(pos: BlockPos): Boolean {
    val floor = pos.below()
    return getBlockState(floor).isFaceSturdy(this, floor, Direction.UP)
}

/** The ticket arm and the swing gate share a footing and the same fence-height closing volume. */
internal abstract class ParkGateBlock(properties: Properties) :
    FenceGateBlock(properties, SoundEvents.IRON_TRAPDOOR_OPEN, SoundEvents.IRON_TRAPDOOR_CLOSE),
    SimpleWaterloggedBlock, IWrenchable {

    init {
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(WATERLOGGED)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        super.getStateForPlacement(context)?.setValue(WATERLOGGED,
            context.level.getFluidState(context.clickedPos).type == Fluids.WATER)
            ?.takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) = level.supportsQueue(pos)

    override fun getFluidState(state: BlockState): FluidState =
        if (state.getValue(WATERLOGGED)) Fluids.WATER.getSource(false) else super.getFluidState(state)

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (side == Direction.DOWN && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState()
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        return super.updateShape(state, side, neighbor, level, pos, neighborPos)
    }

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        if (!player.mayBuild() || !context.level.mayInteract(player, context.clickedPos)) return InteractionResult.FAIL
        if (!state.getValue(OPEN) && occupied(context.level, context.clickedPos, getRotatedBlockState(state, context.clickedFace)))
            return InteractionResult.FAIL
        return super<IWrenchable>.onWrenched(state, context)
    }

    // Honor destructive explosions. A wind charge must not bypass either gate's controller.
    override fun onExplosionHit(state: BlockState, level: Level, pos: BlockPos, explosion: Explosion,
                                drops: BiConsumer<ItemStack, BlockPos>) {
        if (!explosion.canTriggerBlocks()) super.onExplosionHit(state, level, pos, explosion, drops)
    }

    protected fun occupied(level: Level, pos: BlockPos, state: BlockState): Boolean {
        val arm = state.setValue(OPEN, false).getCollisionShape(level, pos).bounds().move(pos)
        return level.hasQueueObstacle(arm.inflate(.05, .0, .05))
    }

    protected fun moveGate(level: ServerLevel, pos: BlockPos, state: BlockState, open: Boolean, powered: Boolean,
                           updated: BlockState = state, source: Player? = null): Boolean {
        val next = updated.setValue(OPEN, open).setValue(POWERED, powered)
        if (next === state || !level.setBlockAndUpdate(pos, next)) return false
        if (open != state.getValue(OPEN)) {
            level.playSound(null, pos, if (open) openSound else closeSound, SoundSource.BLOCKS, .6f, 1.2f)
            level.gameEvent(source, if (open) GameEvent.BLOCK_OPEN else GameEvent.BLOCK_CLOSE, pos)
        }
        return true
    }

    companion object {
        const val RETRY_TICKS = 8
    }
}
