package net.omori_sunny.create_waterparked.game.physics

import com.simibubi.create.content.kinetics.belt.BeltBlockEntity
import com.simibubi.create.content.kinetics.belt.BeltHelper
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import kotlin.math.abs

// belt ends near a slide mouth feed end-segment items into the tube (Core BeltInterception pattern)
object BeltSlideFeeder {

    private const val BELT_SCAN_RADIUS = 3
    private const val MOUTH_REFRESH_TICKS = 20L
    private const val BELT_RESCAN_TICKS = 40L
    private const val END_SEGMENT = 0.25f

    private class FeederMouth(
        val access: SlideSpaceAccess,
        val scanCenter: BlockPos,
        val localPos: Vec3,
        val localTangent: Vec3
    ) {
        var belts: List<BlockPos> = emptyList()
        var decks: List<BlockPos> = emptyList()
        var nextBeltScan: Long = 0L
    }

    private val mouths = HashMap<ResourceKey<Level>, Pair<Long, MutableList<FeederMouth>>>()

    @JvmStatic
    fun tick(level: ServerLevel) {
        val time = level.gameTime
        val cached = mouths[level.dimension()]
        val list: MutableList<FeederMouth> = when {
            cached != null && time - cached.first in 0L until MOUTH_REFRESH_TICKS &&
                (cached.second.isEmpty() || cached.second.first().access.level === level) -> cached.second
            else -> {
                val rebuilt = PlayerSlideController.allSlideMouths(level)
                    .filter {
                        !GrabBarAttachment.blocksEntry(level, it.access, it.curve, it.towardSecond, null)
                    }
                    .map { m ->
                        FeederMouth(
                            m.access,
                            // sub-level belts live at plot coords
                            BlockPos.containing(m.localPos), m.localPos, m.access.worldNormalToLocal(m.worldTangent)
                        )
                    }.toMutableList()
                mouths[level.dimension()] = time to rebuilt
                rebuilt
            }
        }
        for (mouth in list) {
            if (mouth.belts.isEmpty() && mouth.decks.isEmpty() && time < mouth.nextBeltScan) continue
            if (time >= mouth.nextBeltScan) {
                mouth.nextBeltScan = time + BELT_RESCAN_TICKS
                mouth.belts = scanBelts(mouth)
                mouth.decks = scanDecks(mouth)
            }
            feed(level, mouth)
        }
    }

    private fun scanBelts(mouth: FeederMouth): List<BlockPos> {
        val out = ArrayList<BlockPos>()
        val r = BELT_SCAN_RADIUS
        for (dx in -r..r) for (dy in -r..r) for (dz in -r..r) {
            val pos = mouth.scanCenter.offset(dx, dy, dz)
            val segment = mouth.access.getBlockEntity(pos) as? BeltBlockEntity ?: continue
            if (segment.index == 0 || segment.index == segment.beltLength - 1) out += pos.immutable()
        }
        return out
    }

    // one entry per deck run, keyed by the controller that owns its loads
    private fun scanDecks(mouth: FeederMouth): List<BlockPos> {
        val out = ArrayList<BlockPos>()
        val r = BELT_SCAN_RADIUS
        for (dx in -r..r) for (dy in -r..r) for (dz in -r..r) {
            val pos = mouth.scanCenter.offset(dx, dy, dz)
            val segment = mouth.access.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: continue
            val controller = segment.controllerPosition() ?: pos
            if (out.contains(controller)) continue
            if (mouth.access.getBlockEntity(controller) is RollerConveyorBlockEntity) {
                out += controller.immutable()
            }
        }
        return out
    }

    private fun feed(level: ServerLevel, mouth: FeederMouth) {
        for (pos in mouth.belts) {
            val segment = mouth.access.getBlockEntity(pos) as? BeltBlockEntity ?: continue
            val belt = segment.controllerBE ?: continue
            val speed = belt.directionAwareBeltMovementSpeed
            if (abs(speed) < 1.0f / 512.0f) continue
            val length = belt.beltLength
            if (length <= 0 || segment.index != (if (speed > 0) length - 1 else 0)) continue
            // Direct belt inputs own their end even when the filter rejects or the buffer is full.
            val target = pos.relative(segment.movementFacing)
            if (!level.isLoaded(target)) continue
            val port = mouth.access.getBlockEntity(target) as? net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
            if (port?.type() === net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments.SLIDE_INJECTOR) continue
            val inv = belt.inventory ?: continue
            val dir = Vec3.atLowerCornerOf(belt.beltChainDirection).normalize()
            val surface = segment.blockState.getCollisionShape(level, pos).let { if (it.isEmpty) .875 else it.max(Direction.Axis.Y) }
            val items = inv.transportedItems
            val iter = items.iterator()
            var removed = false
            while (iter.hasNext()) {
                val tis = iter.next()
                if (!atOutput(tis, speed, length)) continue
                val local = BeltHelper.getVectorForOffset(belt, tis.beltPosition).add(0.0, surface - .5, 0.0)
                if (!eject(level, mouth, tis, local, dir, speed)) continue
                if (tis.stack.isEmpty) iter.remove()
                removed = true
            }
            if (removed) {
                belt.setChanged()
                belt.notifyUpdate()
            }
        }
        for (pos in mouth.decks) feedDeck(level, mouth, pos)
    }

    // A matched mouth owns the step even if spawning or entering failed. Otherwise
    // normal end behaviour may run. Never let the later Post scan deploy it again.
    internal fun feedRaft(level: ServerLevel, deck: RollerConveyorBlockEntity, load: TransportedItemStack,
                          movement: Float): Boolean {
        val stack = load.stack
        if (stack.item !is InflatableBoat1x2Item || stack.isEmpty || load.locked || load.lockedExternally ||
            !movement.isFinite() || movement == 0f) return false
        val forward = movement > 0f
        val remaining = if (forward) deck.deckLength - load.beltPosition else load.beltPosition
        val run = RaftLaunch.from(deck, forward)
        return PlayerSlideController.feedRaft(level, run, remaining.toDouble(), abs(movement.toDouble()), stack)
    }

    // a deck run hands its other end-segment loads to the mouth the way a belt end does
    private fun feedDeck(level: ServerLevel, mouth: FeederMouth, pos: BlockPos) {
        val deck = mouth.access.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return
        val speed = deck.directionAwareTravelSpeed
        if (abs(speed) < 1.0f / 512.0f) return
        val length = deck.deckLength
        if (length <= 0) return
        val inv = deck.inventory ?: return
        val items = inv.transportedItems
        val iter = items.iterator()
        val dirVec = Vec3.atLowerCornerOf(deck.movementFacing.normal)
        var removed = false
        while (iter.hasNext()) {
            val tis = iter.next()
            if (tis.stack.item is InflatableBoat1x2Item) continue
            if (!atOutput(tis, speed, length)) continue
            val face = inv.faceOf(tis)
            val local = deck.vectorForOffset(tis.beltPosition).add(0.0, face.surface - .5, 0.0)
            if (!eject(level, mouth, tis, local, dirVec, speed)) continue
            if (tis.stack.isEmpty) iter.remove()
            removed = true
        }
        if (removed) {
            deck.setChanged()
            deck.notifyUpdate()
        }
    }

    private fun atOutput(load: TransportedItemStack, speed: Float, length: Int): Boolean =
        !load.stack.isEmpty && !load.locked && !load.lockedExternally &&
            (if (speed > 0) length - load.beltPosition else load.beltPosition) <= END_SEGMENT

    private fun eject(level: ServerLevel, mouth: FeederMouth, load: TransportedItemStack, local: Vec3, dir: Vec3, speed: Float): Boolean {
        val offset = mouth.localPos.subtract(local)
        if (offset.lengthSqr() > BELT_SCAN_RADIUS * BELT_SCAN_RADIUS || offset.dot(dir) < -.5 || dir.dot(mouth.localTangent) <= 0) return false
        val spawn = mouth.access.toWorld(local)
        // toWorldNormal normalizes its argument; apply the actual speed afterwards.
        val direction = mouth.access.toWorldNormal(dir)
        val velocity = direction.scale(abs(speed.toDouble())).add(mouth.access.worldVelocityAt(local).scale(.05))
        val yaw = Math.toDegrees(kotlin.math.atan2(-direction.x, direction.z)).toFloat()
        val stack = load.stack
        val boat = stack.item as? InflatableBoat1x2Item
        if (boat != null) {
            if (!boat.deploy(level, stack, spawn.add(0.0, -.02, 0.0), yaw, velocity = velocity)) return false
            stack.shrink(1)
        } else {
            val entity = ItemEntity(level, spawn.x, spawn.y, spawn.z, stack.copy())
            entity.deltaMovement = velocity
            entity.yRot = yaw
            entity.xRot = Math.toDegrees(kotlin.math.atan2(-direction.y, direction.horizontalDistance())).toFloat()
            entity.setDefaultPickUpDelay()
            entity.hurtMarked = true
            if (!level.addFreshEntity(entity)) return false
            stack.count = 0
        }
        return true
    }
}
