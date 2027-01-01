package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.vehicle.DismountHelper
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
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
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer
import java.util.concurrent.ConcurrentHashMap
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

internal fun hasFurnitureSupport(level: LevelReader, pos: BlockPos): Boolean {
    val floor = pos.below()
    return level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
}

/** Create owns the rider and the dismount. Only an explicit player interaction starts a ride. */
internal abstract class PoolSeatBlock(properties: Properties, color: DyeColor, private val adjustable: Boolean = false) :
    SeatBlock(properties, color), IWrenchable {
    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(FACING)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) = hasFurnitureSupport(level, pos)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        super.getStateForPlacement(context)?.setValue(FACING, context.horizontalDirection.opposite)
            ?.takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (side == Direction.DOWN && !hasFurnitureSupport(level, pos)) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, side, neighbor, level, pos, neighborPos)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    final override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos,
                                         context: CollisionContext): VoxelShape = getShape(state, level, pos, context)

    // Avoid the base seat's mob capture, trampoline and dye-to-Create-seat replacement.
    final override fun updateEntityAfterFallOn(level: BlockGetter, entity: Entity) {
        entity.deltaMovement = entity.deltaMovement.multiply(1.0, .0, 1.0)
    }

    final override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                                 hand: InteractionHand, hit: BlockHitResult) = ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION

    final override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                      hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || player.isPassenger || player.isVehicle || player is FakePlayer ||
            !player.isAlive || player.isSpectator || !level.mayInteract(player, pos)) return InteractionResult.PASS
        if (player.isShiftKeyDown && (!adjustable || !player.mayBuild() || !player.offhandItem.isEmpty)) return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state) {
            // EntityJoinLevelEvent can re-enter before the first SeatEntity is visible to queries.
            // Reserve only this world position, and only for the synchronous interaction.
            val here = level to pos.immutable()
            if (!isSeatOccupied(level, pos) && pending.add(here)) {
                try {
                    if (player.isShiftKeyDown) adjust(state, level, pos, player) else sit(level, pos, player)
                } finally {
                    pending.remove(here)
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    protected open fun adjust(state: BlockState, level: ServerLevel, pos: BlockPos, player: Player) = Unit

    protected open fun onSeated(level: ServerLevel, pos: BlockPos) = Unit

    private fun sit(level: ServerLevel, pos: BlockPos, player: Player) {
        // SeatBlock.sitDown forces a ride even when an event vetoes spawning the seat.
        val seat = SeatEntity(level)
        seat.setPos(pos.x + .5, pos.y.toDouble(), pos.z + .5)
        val exit = seat.getDismountLocationForPassenger(player)
        if (!DismountHelper.canDismountTo(level, exit, player, Pose.STANDING) ||
            !level.getFluidState(pos.above()).isEmpty || !level.getFluidState(pos.above(2)).isEmpty) {
            ParkFeedback.error(player)
            return
        }
        if (!level.addFreshEntity(seat)) return
        fun valid() = seat.isAlive && seat.level() === level && seat.blockPosition() == pos &&
            player.isAlive && !player.isSpectator && player.level() === level &&
            level.isLoaded(pos) && level.getBlockState(pos).`is`(this)
        if (!valid() || player.isPassenger || player.isVehicle || !player.startRiding(seat) ||
            !valid() || player.vehicle !== seat) {
            if (player.vehicle === seat) player.stopRiding()
            seat.discard()
            return
        }
        onSeated(level, pos)
    }

    private fun canMove(context: UseOnContext): Boolean {
        val player = context.player ?: return false
        return player.isAlive && !player.isSpectator && player.mayBuild() &&
            context.level.mayInteract(player, context.clickedPos) && !isSeatOccupied(context.level, context.clickedPos)
    }

    final override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (!canMove(context)) return InteractionResult.FAIL
        val turned = getRotatedBlockState(state, context.clickedFace)
        if (!context.level.isUnobstructed(turned, context.clickedPos, CollisionContext.empty())) return InteractionResult.FAIL
        return super<IWrenchable>.onWrenched(state, context)
    }

    final override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult =
        if (canMove(context)) super<IWrenchable>.onSneakWrenched(state, context) else InteractionResult.FAIL

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) {
            for (seat in level.getEntitiesOfClass(SeatEntity::class.java, AABB(pos))) {
                if (seat.blockPosition() != pos) continue
                // Dismount while Create can still provide its normal exit point.
                seat.ejectPassengers()
                seat.discard()
            }
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    private companion object {
        val pending = ConcurrentHashMap.newKeySet<Pair<ServerLevel, BlockPos>>()
    }
}
