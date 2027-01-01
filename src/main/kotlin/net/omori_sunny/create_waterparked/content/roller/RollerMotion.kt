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
    // Only a successful water-level lift may use the inlet before the hull centre reaches it.
    private var boarding: Direction? = null
    private var touched = Int.MIN_VALUE
    private var moved = Int.MIN_VALUE

    private fun boardingAt(pos: BlockPos, tick: Int): Direction? =
        boarding?.takeIf { cell == pos && tick - touched in 0..1 }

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

    // Mobs are carried by block entities. A wide body may have several contacts in one tick.
    internal fun claimPassenger(tick: Int): Boolean {
        if (moved == tick) return false
        moved = tick
        return true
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
        val hit = support(entity, segment, deck, this) ?: return movement
        var result = step(movement, boat, deck.deckFacing, speed, pose, RollerMomentum.speedLimit().toDouble())
        if (entity is InflatableBoat1x2Entity && pose == null && result !== movement) {
            if (hit.centered) result = align(result, deck.deckFacing, hit.local, segment.blockPos)
            // Gravity will be clipped by the plate. Keep it intact to refresh ground contact.
            if (entity.isVehicle && !RollerShore.passengersClear(entity, Vec3(result.x, .0, result.z)))
                result = Vec3(.0, movement.y, .0)
        }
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

        // Collision can precede or follow the carrier tick. Allow at most two attempts, never stale ones.
        internal fun passengerActive(contact: Long, now: Long, attempts: Int): Boolean =
            attempts < 2 && now - contact in 0L..2L

        // Width is projected onto the moving plot's axis just as it is for hull contacts.
        internal fun overlapsRun(
            box: AABB, local: Vec3, axis: Vec3, head: BlockPos, facing: Direction, length: Int
        ): Boolean {
            val offset = .5 + (local.x - head.x - .5) * facing.stepX + (local.z - head.z - .5) * facing.stepZ
            val reach = (abs(axis.x) * box.xsize + abs(axis.z) * box.zsize) * .5
            return length > 0 && offset > -reach && offset < length + reach
        }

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
            return segment.takeIf { support(boat, it, deck, motion) != null }
        }

        internal fun waitingForBow(boat: InflatableBoat1x2Entity, segment: RollerConveyorBlockEntity): Boolean {
            val motion = (boat as Access).`waterparked$rollerMotion`()
            val direction = motion.boardingAt(segment.blockPos, boat.tickCount) ?: return false
            return RollerShore.waitingForBow(boat.position(), segment.blockPos, direction)
        }

        internal fun fromWater(boat: InflatableBoat1x2Entity, movement: Vec3, water: Double): Vec3 {
            val pos = RollerShore.inlet(boat.boundingBox, movement, water) ?: return movement
            val segment = segmentAt(boat, pos) ?: return movement
            val deck = controller(boat, segment) ?: return movement
            val direction = Direction.getNearest(movement.x, .0, movement.z)
            if (!eligible(boat) || deck.exemptFromCarry(boat) || !RollerShore.powered(segment, deck, direction)) return movement
            val raised = RollerShore.lift(boat, pos, direction, movement) ?: return movement
            val motion = (boat as Access).`waterparked$rollerMotion`()
            if (!motion.record(pos, boat.tickCount)) return movement
            motion.boarding = direction
            return raised
        }

        private fun ownsCentre(dx: Double, dz: Double) = dx >= .0 && dx < 1 && dz >= .0 && dz < 1

        internal fun contact(entity: Entity, pos: BlockPos) {
            if (!eligible(entity)) return
            val motion = (entity as Access).`waterparked$rollerMotion`()
            if (motion.touched == entity.tickCount) return
            val segment = segmentAt(entity, pos) ?: return
            // A wide hull can trigger nine cells. Only the middle cell can carry it
            // on a flat interior segment. Ends and plots still need the full support test.
            if (entity !is InflatableBoat1x2Entity || segment.index > 0 && segment.index < segment.deckLength - 1) {
                val box = entity.boundingBox
                if (!ownsCentre((box.minX + box.maxX) * .5 - pos.x, (box.minZ + box.maxZ) * .5 - pos.z) &&
                    segment.plotPose() == null) return
            }
            val deck = controller(entity, segment) ?: return
            if (deck.exemptFromCarry(entity)) return
            val hit = support(entity, segment, deck, motion) ?: return
            val boarding = if (hit.centered) null else motion.boardingAt(pos, entity.tickCount)
            if (!motion.record(pos, entity.tickCount)) return
            motion.boarding = boarding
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

        private fun support(entity: Entity, segment: RollerConveyorBlockEntity, deck: RollerConveyorBlockEntity,
                            motion: RollerMotion): Contact? {
            // Outside the run only a departing stern or this tick's actual water intake
            // may carry a boat. Another row under an overhanging bow gets no claim.
            val boat = entity is InflatableBoat1x2Entity
            val boarding = motion.boardingAt(segment.blockPos, entity.tickCount)
            val atStart = boat && segment.index == 0
            val atEnd = boat && segment.index == deck.deckLength - 1
            val speed = if (atStart || atEnd) deck.runDeckSpeed() else 0f
            val first = if (atStart && (speed < 0f || boarding == deck.deckFacing)) deck.deckFacing.opposite else null
            val last = if (atEnd && (speed > 0f || boarding == deck.deckFacing.opposite)) deck.deckFacing else null
            val hit = surface(entity.boundingBox, segment.blockPos, segment.plotPose(), first, last) ?: return null
            if (!hit.centered) {
                if (boarding != null && !RollerShore.powered(segment, deck, boarding)) return null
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
            val centered = ownsCentre(dx, dz)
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

        // A plot can point into world Y even though its local rollers are horizontal.
        internal fun landingSpeed(facing: Direction, velocity: Vec3, pose: Pose3d?): Float {
            if (pose == null) return (velocity.x * facing.stepX + velocity.z * facing.stepZ).toFloat()
            val axis = pose.transformNormal(Vec3.atLowerCornerOf(facing.normal))
            return velocity.dot(axis).toFloat()
        }

        /** A free load keeps its landing direction until the shaft or hinge takes control. */
        internal fun beltSpeed(drive: Float, driven: Boolean, carried: Float, sliding: Boolean): Float {
            val direction = if (driven || carried == 0f) Math.signum(drive) else Math.signum(carried)
            return (if (sliding) abs(drive) else maxOf(abs(drive), abs(carried))) * direction
        }

        // Create's positive axle drives the top along +Z or -X. The idle motor and Ponder already
        // specify a speed along the run, not an axle speed.
        internal fun shaftSpeed(facing: Direction, rpm: Float, assembled: Boolean, virtual: Boolean): Float {
            if (rpm == 0f) return if (assembled) 0f else 32f / 480f
            return if (virtual) rpm / 480f else alongRun(facing, rpm / 480f)
        }

        internal fun alongRun(facing: Direction, surfaceSpeed: Float): Float =
            surfaceSpeed * (facing.stepZ - facing.stepX)

        // A right-angle handoff spends the remaining distance to the centre before advancing
        // along the new row. Both components share one speed limit and one vanilla collision pass.
        internal fun align(movement: Vec3, facing: Direction, foot: Vec3, cell: BlockPos): Vec3 {
            val alongX = facing.axis == Direction.Axis.X
            val error = if (alongX) cell.z + .5 - foot.z else cell.x + .5 - foot.x
            if (abs(error) < 1e-7) return movement
            val drive = if (alongX) movement.x else movement.z
            val lateral = error.coerceIn(-abs(drive), abs(drive))
            val forward = Math.copySign(abs(drive) - abs(lateral), drive)
            return if (alongX) Vec3(forward, movement.y, lateral) else Vec3(lateral, movement.y, forward)
        }

        internal fun step(movement: Vec3, boat: Boolean, facing: Direction, speed: Double, pose: Pose3d?, limit: Double): Vec3 {
            if (speed == 0.0 || !speed.isFinite() || movement.y > 0.0) return movement
            val local = Vec3.atLowerCornerOf(facing.normal)
            val axis = pose?.transformNormal(local) ?: local
            val drive = axis.scale(speed.coerceIn(-limit, limit))
            if (!boat) return movement.add(drive)
            // The old row's inertia would otherwise fling the hull sideways after a turn.
            if (pose == null) return Vec3(drive.x, movement.y, drive.z)
            val along = axis.multiply(1.0, 0.0, 1.0).normalize()
            return movement.subtract(along.scale(movement.dot(along))).add(drive)
        }
    }
}
