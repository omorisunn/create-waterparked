package net.omori_sunny.create_waterparked.content.pool

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** A pass opens a short window. Redstone holds the lane open, even after the pass timer expires. */
internal class BrassTurnstileBlock(properties: Properties) : ParkGateBlock(properties) {
    override fun codec(): MapCodec<FenceGateBlock> = TURNSTILE_CODEC

    // The scanner posts stay at full height next to a wall.
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(FACING).axis == Direction.Axis.X) X_SHAPE else Z_SHAPE

    // FACING selects the scanner end of the rail. Reflect its side as well as the lane axis.
    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        if (mirror == Mirror.NONE) state else state.setValue(FACING, mirror.mirror(state.getValue(FACING)).opposite)

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos): Int = when {
        !state.getValue(OPEN) -> 0
        state.getValue(POWERED) -> 15
        else -> 8
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || !player.offhandItem.isEmpty || player.isSpectator || !player.isAlive)
            return InteractionResult.PASS
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        if (!stack.`is`(ModItems.WATERPARK_PASS)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (!player.isAlive || player.isSpectator || !level.mayInteract(player, pos)) return ItemInteractionResult.FAIL
        if (level is ServerLevel && level.getBlockState(pos) === state && !state.getValue(OPEN) &&
            !player.cooldowns.isOnCooldown(stack.item) && moveGate(level, pos, state, open = true, powered = false)) {
            player.cooldowns.addCooldown(stack.item, PASS_COOLDOWN)
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        val open = state.getValue(OPEN)
        val powered = state.getValue(POWERED)
        val sameGate = old.`is`(this)
        if (sameGate && old.getValue(OPEN) == open && old.getValue(POWERED) == powered) return

        // A paste may overwrite another turnstile without copying its timer or power source.
        // Scheduling at the transition also preserves a pending pass timer through a short bypass.
        val delay = when {
            powered != level.hasNeighborSignal(pos) || powered && !open -> 1
            !open || powered -> return
            sameGate && !old.getValue(POWERED) -> ENTRY_TICKS
            else -> RETRY_TICKS
        }
        level.scheduleTick(pos, this, delay)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, from: BlockPos,
                                 moving: Boolean) {
        if (level !is ServerLevel) return
        val powered = level.hasNeighborSignal(pos)
        if (powered == state.getValue(POWERED)) return
        moveGate(level, pos, state, open = true, powered)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (level.hasNeighborSignal(pos)) {
            moveGate(level, pos, state, open = true, powered = true)
        } else if (state.getValue(OPEN) && occupied(level, pos, state)) {
            moveGate(level, pos, state, open = true, powered = false)
            level.scheduleTick(pos, this, RETRY_TICKS)
        } else {
            moveGate(level, pos, state, open = false, powered = false)
        }
    }

    companion object {
        private val TURNSTILE_CODEC: MapCodec<FenceGateBlock> = simpleCodec(::BrassTurnstileBlock)
        private const val ENTRY_TICKS = 40
        private const val PASS_COOLDOWN = 10
    }
}
