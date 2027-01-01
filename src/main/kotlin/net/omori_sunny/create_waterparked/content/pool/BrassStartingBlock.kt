package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** An opt-in racing start. One scheduled reset doubles as the redstone pulse and cooldown. */
internal class BrassStartingBlock(properties: Properties) : RaceSignalBlock(properties), IWrenchable {
    override fun codec() = CODEC

    override fun getStateForPlacement(context: BlockPlaceContext) =
        defaultBlockState().setValue(FACING, context.horizontalDirection)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty || hit.direction != Direction.UP || player.isShiftKeyDown ||
            !player.isAlive || player.isSpectator || player.isPassenger || player.isVehicle ||
            player.abilities.flying || !player.onGround() || player.blockPosition() != pos.above() ||
            player.y - pos.y !in 1.0..1.01) return InteractionResult.PASS
        if (state.getValue(TRIGGERED)) return InteractionResult.FAIL

        val facing = state.getValue(FACING)
        val forward = Vec3.atLowerCornerOf(facing.normal)
        val clearance = player.boundingBox.expandTowards(forward.scale(1.5).add(0.0, 1.0, 0.0))
        if (!level.isLoaded(pos.relative(facing, 2)) || !level.worldBorder.isWithinBounds(clearance) ||
            !level.noCollision(player, clearance))
            return InteractionResult.FAIL
        if (level is ServerLevel) {
            if (!pulse(level, pos, state)) return InteractionResult.FAIL
            ModItems.BRASS_STOPWATCH.startFromBlock(level, player, pos, facing)
            player.deltaMovement = forward.scale(.78).add(.0, .53, .0)
            player.hurtMarked = true
            level.playSound(null, pos, SoundEvents.SLIME_BLOCK_FALL, SoundSource.BLOCKS, .75f, 1.35f)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        private val CODEC = simpleCodec(::BrassStartingBlock)
    }
}
