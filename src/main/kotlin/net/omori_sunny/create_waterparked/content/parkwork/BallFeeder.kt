package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.CommonHooks
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.common.util.TriState
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.park.canUseParkItem
import net.omori_sunny.create_waterparked.content.pool.PoolLane
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.isRayLoaded
import java.util.concurrent.ConcurrentHashMap
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

/** A visitor can put their own ball on a fitted spout's serving mark. No
 * inventory lives in the machine, and neither water nor terrain is edited. */
internal object BallFeeder {
    private val active = ConcurrentHashMap.newKeySet<Pair<ServerLevel, BlockPos>>()

    fun load(level: Level, root: BlockPos, player: Player, hand: InteractionHand, stack: ItemStack,
             hit: BlockHitResult, slot: Int? = null): ItemInteractionResult {
        if (level is ServerLevel && level.isLoaded(root) && player !is FakePlayer && !player.isShiftKeyDown &&
            player.getItemInHand(hand) === stack && ModItems.BEACH_BALL.canUseParkItem(level,player,stack))
            offer(level,root,player,hand,stack,hit,slot)
        // Consume the click even on refusal so it cannot fall through to a normal throw.
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    private fun offer(level: ServerLevel, root: BlockPos, player: Player, hand: InteractionHand, stack: ItemStack,
                      hit: BlockHitResult, slot: Int?) {
        if (hit.isInside || hit.type != HitResult.Type.BLOCK || !level.isLoaded(hit.blockPos)) return
        val host = if (slot == null) null else level.getBlockEntity(root) as? MicroWaterparkBlockEntity ?: return
        val cell = if (host == null) null else host.grid[checkNotNull(slot)] ?: return
        val machine = if (host == null) level.machine(root) ?: return else null
        if (cell != null && cell.part != MicroPartDef.BALL_SPOUT ||
            machine != null && machine.spec.kind != WorkKind.BALL_SPOUT) return
        val face = cell?.face?.direction ?: checkNotNull(machine).facing
        val span = machine?.spec?.size?.span ?: 0
        val source = BallSpout.source(root,face,span)
        val key = level to source
        if (!active.add(key)) return
        try {
            val original = stack.copy()
            fun valid(): Boolean {
                if (player.isShiftKeyDown || player.getItemInHand(hand) !== stack || !ItemStack.matches(original,stack) ||
                    !ModItems.BEACH_BALL.canUseParkItem(level,player,stack) || !player.canInteractWithBlock(hit.blockPos,.0) ||
                    !FixtureFlow.inputsLoaded(level,source,0) || !FixtureFlow.inputsLoaded(level,root,0)) return false
                for (p in listOf(hit.blockPos,root,root.relative(face),source,source.above())) {
                    if (!level.isInWorldBounds(p) || !level.worldBorder.isWithinBounds(p) || !level.mayInteract(player,p))
                        return false
                }
                val eye = player.eyePosition
                val through = eye.lerp(hit.location,1.001)
                if (!level.isRayLoaded(eye,through)) return false
                val actual = level.clip(ClipContext(eye,through,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
                if (actual.type != HitResult.Type.BLOCK || actual.blockPos != hit.blockPos || actual.isInside ||
                    actual.direction != hit.direction || actual.location.distanceToSqr(hit.location) > 1e-5) return false
                if (host != null) return !host.readOnly && !host.isRemoved && level.getBlockEntity(root) === host &&
                    MicroEdit.selected(actual,host) == slot && host.grid[checkNotNull(slot)] === cell && cell?.face?.direction == face
                val block = level.getBlockState(root).block as? FixtureBlock ?: return false
                return level.machine(root) === machine && machine?.facing == face && block.intact(level,root)
            }
            if (!valid()) return
            val state = level.getBlockState(source)
            if (!state.`is`(Blocks.WATER) || !state.fluidState.isSource) return ParkFeedback.error(player)
            if (!level.isEmptyBlock(source.above())) return ParkFeedback.error(player)
            val mark = Vec3.atBottomCenterOf(source).add(.0,state.fluidState.getHeight(level,source).toDouble(),.0)
            val spawn = mark.add(.0,-BeachBallMotion.RADIUS,.0)
            val ball = BeachBallEntity(ModEntityTypes.BEACH_BALL,level)
            ball.setPos(spawn)

            fun clear(): Boolean {
                if (level.getBlockState(source) !== state || !level.isEmptyBlock(source.above()) ||
                    !level.noCollision(ball,ball.boundingBox)) return false
                if (PoolLane.occupied(level,ball.boundingBox) {
                        it !== ball && it.isAlive && !it.isSpectator && (it.isPickable || it.isVehicle || it.canBeCollidedWith())
                    }) return false
                if (host == null)
                    return ParkworkFlow.trace(level,root,face,checkNotNull(machine).spec.jets.single()).hit?.blockPos == source
                val stream = BallStream(MicroCoord(root.asLong(),checkNotNull(slot)),checkNotNull(cell).face)
                return BallSpout.clearStream(level,host,stream,source)
            }
            if (!clear()) return ParkFeedback.error(player)
            // The real click was on the machine. Give protection handlers the
            // same opportunity to veto use at the actual water surface.
            val event = CommonHooks.onRightClickBlock(player,hand,source,BlockHitResult(mark,Direction.UP,source,false))
            if (event.isCanceled || event.useBlock == TriState.FALSE || event.useItem == TriState.FALSE ||
                !valid() || !clear()) return
            val loaded = ball.spawnFrom(player,hand,stack) {
                valid() && clear() && ball.position() == spawn && ball.deltaMovement == Vec3.ZERO &&
                    !ball.isPassenger && !ball.isVehicle
            }
            if (!loaded) return
            level.playSound(null,source,SoundEvents.FISHING_BOBBER_SPLASH,SoundSource.BLOCKS,.5f,1.3f)
            level.gameEvent(player,GameEvent.ENTITY_PLACE,source)
        } finally {
            active.remove(key)
        }
    }
}
