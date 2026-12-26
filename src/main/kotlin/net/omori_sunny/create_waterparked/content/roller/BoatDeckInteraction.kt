package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.kinetics.belt.BeltHelper
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import kotlin.math.abs
import kotlin.math.atan2

object BoatDeckInteraction {
    private const val REACH = .55f

    @JvmStatic
    fun takeBelt(level: Level, pos: BlockPos, player: Player): Boolean {
        val segment = BeltHelper.getSegmentBE(level, pos) ?: return false
        val head = segment.controllerBE ?: return false
        val center = segment.index + .5f
        val inv = head.inventory ?: return false
        val load = nearest(inv.transportedItems, center) ?: return false
        val surface = level.getBlockState(pos).getCollisionShape(level, pos).let { if (it.isEmpty) .875 else it.max(Direction.Axis.Y) }
        val at = BeltHelper.getVectorForOffset(head, load.beltPosition).add(0.0, surface - .5, 0.0)
        inv.applyToEachWithin(center, REACH) {
            if (it !== load) null else take(level, player, pos, it, at, head.movementFacing, 1.0)
        }
        return true
    }

    fun takeBoat(level: Level, pos: BlockPos, player: Player, side: Direction): Boolean {
        val segment = level.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return false
        val head = level.getBlockEntity(segment.controllerPosition() ?: pos) as? RollerConveyorBlockEntity ?: return false
        val inv = head.inventory ?: return false
        val center = segment.index + .5f
        val face = RollerDeckFace.of(side)
        val load = nearest(inv.transportedItems.filter { inv.faceOf(it) == face }, center) ?: return false
        val at = head.vectorForOffset(load.beltPosition).add(0.0, face.surface - .5, 0.0)
        inv.applyToEachWithin(center, REACH) {
            if (it !== load) null else take(level, player, pos, it, at, head.movementFacing, face.lift)
        }
        return true
    }

    private fun nearest(loads: List<TransportedItemStack>, center: Float) = loads.asSequence()
        .filter { !it.locked && !it.lockedExternally && !it.stack.isEmpty && it.stack.item is InflatableBoat1x2Item && abs(it.beltPosition - center) < REACH }
        .minByOrNull { abs(it.beltPosition - center) }

    private fun take(level: Level, player: Player, pos: BlockPos, load: TransportedItemStack, at: Vec3, facing: Direction, lift: Double): TransportedResult? {
        if (level.isClientSide || player.isSpectator || !player.mayBuild() || !player.mainHandItem.isEmpty || !level.mayInteract(player, pos)) return null
        val pose = Sable.HELPER.getContaining(level, pos)?.logicalPose()
        val world = pose?.transformPosition(at) ?: at
        val stack = load.stack
        val item = stack.item as? InflatableBoat1x2Item ?: return null
        if (player.isShiftKeyDown) {
            val copy = stack.copy()
            if (player.abilities.instabuild && player.inventory.freeSlot < 0) return null
            player.inventory.add(copy)
            if (copy.count == stack.count) return null
            stack.shrink(stack.count - copy.count)
        } else {
            val normal = Vec3(0.0, lift, 0.0)
            if ((pose?.transformNormal(normal) ?: normal).y < .7) return null
            val axis = Vec3.atLowerCornerOf(facing.normal)
            val dir = pose?.transformNormal(axis) ?: axis
            val yaw = Math.toDegrees(atan2(-dir.x, dir.z)).toFloat()
            if (!item.deploy(level, stack, world.add(0.0, -.02, 0.0), yaw, player)) return null
            stack.shrink(1)
        }
        level.playSound(null, BlockPos.containing(world), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, .2f, 1f + level.random.nextFloat())
        if (stack.isEmpty) return TransportedResult.removeItem()
        return TransportedResult.convertTo(load.copy().also {
            it.locked = load.locked
            it.lockedExternally = load.lockedExternally
        })
    }
}
