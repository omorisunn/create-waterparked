package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.companion.math.Pose3d
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import kotlin.math.abs

/** One contact per moving entity, not per deck, segment, or side of the network. */
class RollerMotion {
    interface Access {
        fun `waterparked$rollerMotion`(): RollerMotion
    }

    private var cell: BlockPos? = null
    private var touched = Int.MIN_VALUE
    private var moved = Int.MIN_VALUE

    internal fun record(pos: BlockPos, tick: Int): Boolean {
        if (touched == tick) return false
        cell = pos.immutable() // checkInsideBlocks reuses a MutableBlockPos for the entire hull
        touched = tick
        return true
    }

    internal fun claim(tick: Int): BlockPos? {
        if (moved == tick || tick - touched != 1) return null
        moved = tick
        return cell
    }

    // A contact found by vanilla/Sable at the end of move can only affect the next SELF move.
    // The old cell must still be under the entity; jumps, removal and teleports need no cleanup.
    fun move(entity: Entity, movement: Vec3): Vec3 {
        val pos = claim(entity.tickCount) ?: return movement
        if (!eligible(entity)) return movement
        val segment = segmentAt(entity, pos) ?: return movement
        val deck = controller(entity, segment) ?: return movement
        val boat = entity is InflatableBoat1x2Entity
        val speed = deck.runDeckSpeed().toDouble()
        val pose = segment.plotPose()
        support(entity, segment, deck) ?: return movement
        val result = step(movement, boat, deck.deckFacing, speed, pose, RollerMomentum.speedLimit().toDouble())
        // Give a departing hull the same horizontal momentum it had on the deck, not a stale
        // water impulse. Vanilla still clips this against walls and applies friction afterwards.
        if (boat && result !== movement) entity.setDeltaMovement(result.x, movement.y, result.z)
        return result
    }

    internal class Contact(val face: RollerDeckFace, val local: Vec3, val centered: Boolean) {
        fun offset(pos: BlockPos, index: Int, facing: Direction): Float =
            (index + .5 + (local.x - pos.x - .5) * facing.stepX + (local.z - pos.z - .5) * facing.stepZ).toFloat()
    }

    companion object {
        // A player reports its own absolute position; a deployed raft is simulated by the server,
        // even when its first passenger is the local player. Never apply both forms of movement.
        internal fun controls(client: Boolean, player: Boolean, local: Boolean) =
            if (player) client && local else !client

        private fun eligible(entity: Entity): Boolean {
            if (!controls(entity.level().isClientSide, entity is Player, entity is Player && entity.isLocalPlayer)) return false
            if (!entity.isAlive || entity.isPassenger || entity.isSpectator || entity.noPhysics || entity.pose == Pose.SITTING) return false
            return when (entity) {
                is Player -> entity.onGround() && !entity.abilities.flying && !entity.isFallFlying
                is InflatableBoat1x2Entity -> entity.slidePose == null
                else -> false
            }
        }

        private fun segmentAt(entity: Entity, pos: BlockPos): RollerConveyorBlockEntity? {
            val level = entity.level()
            if (!level.isLoaded(pos)) return null
            return level.getBlockEntity(pos) as? RollerConveyorBlockEntity
        }

        private fun controller(entity: Entity, segment: RollerConveyorBlockEntity): RollerConveyorBlockEntity? {
            val head = segment.controllerPosition() ?: return null
            return if (head == segment.blockPos) segment else segmentAt(entity, head)
        }

        // Steering runs both before travel (driver input) and after travel (hull yaw). Use the
        // actual plot cell from contact instead of looking up a block at the boat's world origin.
        internal fun steeringDeck(boat: InflatableBoat1x2Entity): RollerConveyorBlockEntity? {
            val motion = (boat as Access).`waterparked$rollerMotion`()
            val now = boat.tickCount
            if (motion.touched != now && (motion.touched != now - 1 || motion.moved == now)) return null
            val segment = segmentAt(boat, motion.cell ?: return null) ?: return null
            val deck = controller(boat, segment) ?: return null
            return segment.takeIf { support(boat, it, deck) != null }
        }

        internal fun contact(entity: Entity, pos: BlockPos) {
            if (!eligible(entity)) return
            val segment = segmentAt(entity, pos) ?: return
            val deck = controller(entity, segment) ?: return
            if (deck.exemptFromCarry(entity)) return
            val hit = support(entity, segment, deck) ?: return
            val motion = (entity as Access).`waterparked$rollerMotion`()
            if (!motion.record(pos, entity.tickCount)) return
            if (entity !is InflatableBoat1x2Entity || !hit.centered || !entity.canPack()) return

            // Keep the deployment grace period, but never use PackageEntity's attraction to
            // a block centre: every cell under a long hull would pull it in a different direction.
            if (!entity.decreaseInsertionTimer(null)) return
            val offset = hit.offset(pos, segment.index, deck.deckFacing)
            val inventory = deck.inventory ?: return
            // Never turn a departing hull back into a load while its bow is over the edge.
            // Post must also see crossings of an extended mouth further up the run.
            if (hit.face == RollerDeckFace.UPPER) {
                val speed = deck.runDeckSpeed()
                if (speed > 0 && deck.deckLength - offset <= 1f || speed < 0 && offset <= 1f ||
                    PlayerSlideController.crossedRaftMouth(entity)) return
            }
            if (inventory.insertOn(hit.face, segment.index, entity.createItemStack(), hit.face.side, offset).isEmpty) {
                entity.discard()
            }
        }

        private fun support(entity: Entity, segment: RollerConveyorBlockEntity, deck: RollerConveyorBlockEntity): Contact? {
            // Only the trailing end may still be carried outside the run. An opposite drive
            // under an overhanging bow (or a reversal behind the stern) must not pull it back.
            val boat = entity is InflatableBoat1x2Entity
            val first = if (boat && segment.index == 0 && deck.runDeckSpeed() < 0f) deck.deckFacing.opposite else null
            val last = if (boat && segment.index == deck.deckLength - 1 && deck.runDeckSpeed() > 0f) deck.deckFacing else null
            val hit = surface(entity.boundingBox, segment.blockPos, segment.plotPose(), first, last) ?: return null
            if (!hit.centered) {
                val center = BlockPos.containing(hit.local.x, segment.blockPos.y.toDouble(), hit.local.z)
                if (segmentAt(entity, center) != null) return null
            }
            return hit
        }

        internal fun surface(box: AABB, pos: BlockPos, pose: Pose3d?, first: Direction? = null, last: Direction? = null): Contact? {
            val up = pose?.transformNormal(Vec3(0.0, 1.0, 0.0)) ?: Vec3(0.0, 1.0, 0.0)
            if (abs(up.y) < .5) return null
            val center = box.center
            val foot = Vec3(center.x, box.minY, center.z)
            val local = pose?.transformPositionInverse(foot) ?: foot
            // A world-axis box touches an incline at its uphill edge, not at its bottom centre.
            val reach = (abs(up.x) * box.xsize + abs(up.z) * box.zsize) * .5
            val face = if (up.y > 0) RollerDeckFace.UPPER else RollerDeckFace.LOWER
            val height = if (up.y > 0) face.surface + reach else -reach // the solid plate spans 0..3/16
            if (abs(local.y - pos.y - height) > 1.0 / 16) return null
            val dx = local.x - pos.x
            val dz = local.z - pos.z
            val centered = dx >= 0 && dx < 1 && dz >= 0 && dz < 1
            fun overlaps(end: Direction?): Boolean {
                if (end == null) return false
                val along = (dx - .5) * end.stepX + (dz - .5) * end.stepZ
                val across = (dz - .5) * end.stepX - (dx - .5) * end.stepZ
                val axis = Vec3.atLowerCornerOf(end.normal)
                val world = pose?.transformNormal(axis) ?: axis
                val length = (abs(world.x) * box.xsize + abs(world.z) * box.zsize) * .5
                return along >= .5 && along < .5 + length && abs(across) <= .5
            }
            if (!centered && !overlaps(first) && !overlaps(last)) return null
            return Contact(face, local, centered)
        }

        // Create's positive axle drives the top along +Z or -X. The idle motor and Ponder already
        // specify a speed along the run, not an axle speed.
        internal fun shaftSpeed(facing: Direction, rpm: Float, assembled: Boolean, virtual: Boolean): Float {
            if (rpm == 0f) return if (assembled) 0f else 32f / 480f
            return if (virtual) rpm / 480f else alongRun(facing, rpm / 480f)
        }

        internal fun alongRun(facing: Direction, surfaceSpeed: Float): Float =
            surfaceSpeed * (facing.stepZ - facing.stepX)

        internal fun step(movement: Vec3, boat: Boolean, facing: Direction, speed: Double, pose: Pose3d?, limit: Double): Vec3 {
            if (speed == 0.0 || !speed.isFinite() || movement.y > 0.0) return movement
            val local = Vec3.atLowerCornerOf(facing.normal)
            val axis = pose?.transformNormal(local) ?: local
            val drive = axis.scale(speed.coerceIn(-limit, limit))
            if (!boat) return movement.add(drive)
            val along = axis.multiply(1.0, 0.0, 1.0).normalize()
            return movement.subtract(along.scale(movement.dot(along))).add(drive)
        }
    }
}
