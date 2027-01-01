package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerMotion
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot

/** All coordinates are relative to the slide's own space, including last tick's hull centre. */
internal object RaftSlideEntry {
    // A deck can deploy a boat with its centre already past the lip. Never reach upstream for it.
    const val OVERLAP = .25
    data class Hit(val fraction: Double, val point: Vec3, val speed: Double, val clearance: Double)

    fun hit(frame: Frame, inward: Vec3, start: Vec3, end: Vec3, pose: RaftPose, halfWidth: Double,
            launch: RaftLaunch? = null, airborne: Boolean = false, blocked: () -> Boolean = { false }): Hit? {
        val move = end.subtract(start)
        // A roller is capped at one block per tick. Never bridge a teleport or a missed tick.
        if (launch != null && move.dot(launch.axis) !in 1e-6..1.000001) return null
        val advance = move.dot(inward)
        val a = start.subtract(frame.center).dot(inward)
        val b = end.subtract(frame.center).dot(inward)
        if (launch?.projected == true && (a > .0 || launch.axis.dot(inward) <= 1e-6 || move.lengthSqr() > 1.000002)) return null
        if (!advance.isFinite() || advance <= 1e-6 || !a.isFinite() || !b.isFinite() ||
            b < .0 || a > .0 && (airborne || b > OVERLAP && (launch == null || !launch.straddles(frame, inward, start, end)))) return null

        // Ignore heave when comparing the heading and the approach. A vertical drop has no yaw.
        val vertical = inward.dot(pose.up)
        val along = inward.subtract(pose.up.scale(vertical))
        // A driven hull may still face the old way on the first move after reversal.
        // Its long axis is symmetric; a free boat still has to enter bow first.
        val forward = if (launch != null && launch.axis.dot(inward) > .0 && pose.forward.dot(launch.axis) < .0)
            pose.forward.reverse() else pose.forward
        val facing = forward.dot(inward)
        if (along.lengthSqr() <= 1e-8) {
            if (advance * advance <= .5 * move.lengthSqr()) return null
        } else if (facing <= abs(pose.right.dot(inward)) || move.dot(forward) <= .0 ||
            move.dot(along) <= abs(move.dot(pose.up.cross(along)))) return null

        val fraction = if (a <= .0) (-a / advance).coerceIn(.0, 1.0) else 1.0
        val point = start.lerp(end, fraction)
        val radial = point.subtract(frame.center)
        if (along.lengthSqr() > 1e-8 && abs(radial.dot(pose.up.cross(along).normalize())) >= .5) return null
        if (hypot(radial.dot(frame.lateral), radial.dot(frame.up)) > frame.radius * frame.maxMultiplier) return null
        var margin = frame.radius - SLIDE_WALL_THICKNESS - RaftClearance.minimumRadius(halfWidth)
        // Intersect along the larger projected half-extent. A vertical shaft must
        // admit the whole horizontal bow and stern, not just the 3/16-high deck.
        val steep = abs(vertical) * RaftClearance.HALF_HEIGHT > facing
        val axis = if (steep) pose.up else forward
        val projection = if (steep) vertical else facing
        val depth = if (steep) RaftClearance.HALF_HEIGHT else 1.0
        val span = if (steep) pose.forward else pose.up.scale(RaftClearance.HALF_HEIGHT)
        // A shaped wall can also cut into a long, flat edge between two clear corners.
        val steps = if (frame.profile == null) 1 else 16
        for (i in 0..steps) for (side in -1..1) {
            if (side == 0 && (frame.profile == null || i != 0 && i != steps)) continue
            val x = halfWidth * (2.0 * i / steps - 1.0)
            val p = radial.add(pose.right.scale(x)).add(span.scale(side.toDouble()))
            val edge = p.add(axis.scale((-p.dot(inward) / projection).coerceIn(-depth, depth)))
            val u = edge.dot(frame.lateral)
            val v = edge.dot(frame.up)
            margin = minOf(margin, frame.wall(atan2(v, u)) - hypot(u, v))
        }
        if (blocked()) return null
        return Hit(fraction, point, advance * 20.0, margin)
    }

    // A radial crossing near the end is not an axial bypass. Check every nearby
    // free end for a live bar, then require the entire width to pass the open arc.
    fun topEntry(edge: FrozenEdge, arc: Double, point: Vec3, move: Vec3, pose: RaftPose,
                 halfWidth: Double, blocked: (Boolean) -> Boolean): Boolean {
        fun reachesBar(distance: Double, axis: Vec3): Boolean {
            // Project the oriented hull onto the lip normal. GrabBarProvider's bar is .15 thick.
            val reach = abs(pose.forward.dot(axis)) + halfWidth * abs(pose.right.dot(axis)) +
                RaftClearance.HALF_HEIGHT * abs(pose.up.dot(axis))
            return distance <= reach + .075
        }
        val first = edge.openStart && reachesBar(arc, edge.frames.first().tangent)
        val last = edge.openEnd && reachesBar(edge.length - arc, edge.frames.last().tangent)
        if (!first && !last) return true // Ordinary side crossing away from either mouth.
        if (first && blocked(true) || last && blocked(false)) return false
        val frame = edge.frame(arc)
        val up = edge.gravity.normalize().reverse()
        val across = up.cross(frame.tangent).normalize()
        val above = frame.tangent.cross(across)
        val offset = point.subtract(frame.center)
        val x = offset.dot(across)
        val fall = -move.dot(up)
        if (above.lengthSqr() < .5 || offset.dot(above) <= .0 || abs(x) >= .5 ||
            fall <= 1e-6 || fall * fall <= .5 * move.lengthSqr()) return false
        val span = abs(across.dot(pose.right)) * halfWidth + abs(across.dot(pose.forward))
        val inner = (frame.radius - SLIDE_WALL_THICKNESS) * (frame.profile?.minOrNull() ?: 1f)
        if (inner < RaftClearance.minimumRadius(halfWidth) || abs(x) + span >= inner) return false
        val top = atan2(above.dot(frame.up), above.dot(frame.lateral))
        val lo = Math.toDegrees(top - asin((x + span) / inner)).toFloat()
        val hi = Math.toDegrees(top - asin((x - span) / inner)).toFloat()
        if (WaterslideSectorLayout.sectorAt(edge.placed, lo)?.sector?.material != SectorMaterial.OPEN) return false
        return edge.placed.none { it.sector.material != SectorMaterial.OPEN && it.endAngle > it.startAngle &&
            WaterslideSectorLayout.normalize(it.startAngle - lo) <= hi - lo }
    }

    inline fun handoff(add: () -> Boolean, enter: () -> Boolean, discard: () -> Unit, consume: () -> Unit): Boolean {
        if (!add()) return false
        if (!enter()) {
            discard()
            return false
        }
        consume()
        return true
    }
}

/** No Level references survive Post. Null means no scan yet; empty means the deck may eject. */
internal class RaftMouths {
    private val spaces = HashMap<FlowSpaceKey, SlideColumns<Pair<FrozenEdge, Boolean>>>()
    fun clear() = spaces.clear()
    fun unload(dimension: net.minecraft.resources.ResourceLocation) {
        spaces.keys.removeIf { (it as? FlowSpaceKey.World)?.dimension == dimension }
    }
    // A known empty scan permits ejection. An absent key keeps a raft on the deck.
    private val empty = SlideColumns<Pair<FrozenEdge, Boolean>>()
    fun scanned(key: FlowSpaceKey) { spaces[key] = empty }
    fun nearby(key: FlowSpaceKey, point: Vec3) = spaces[key]?.nearby(point)

    fun add(shape: FrozenEdge) {
        if (!shape.openStart && !shape.openEnd) return
        val key = shape.key.space
        val current = spaces.getValue(key)
        val columns = if (current !== empty) current else SlideColumns<Pair<FrozenEdge, Boolean>>().also { spaces[key] = it }
        fun addEnd(frame: Frame, first: Boolean) {
            val box = AABB(frame.center, frame.center).inflate(frame.radius * frame.maxMultiplier + 1.001)
            columns.add(box, shape to first)
        }
        if (shape.openStart) addEnd(shape.frames.first(), true)
        if (shape.openEnd) addEnd(shape.frames.last(), false)
    }
}

/** The measured upper face of one run in slide-local coordinates, not a grace timer. */
class RaftLaunch internal constructor(val space: SlideSpace, private val last: BlockPos,
                                      private val travel: Direction, private val length: Int,
                                      internal val axis: Vec3 = Vec3.atLowerCornerOf(travel.normal),
                                      projectedExit: Vec3? = null) {
    internal val projected = projectedExit != null
    private val top = last.y + RollerDeckFace.UPPER.surface
    internal val exit = projectedExit ?: Vec3.atBottomCenterOf(last).relative(travel, .5)
        .add(.0, RollerDeckFace.UPPER.surface + RaftClearance.HALF_HEIGHT, .0)

    // Carry only the measured horizontal support into the world, never plot block IDs
    // as collision exemptions, predictive item sweeps, or a grace period behind the lip.
    internal fun onMain(center: Vec3, direction: Vec3, up: Vec3): RaftLaunch? {
        if (space !is SlideSpace.SubLevel || up.y < .999999 || abs(direction.y) > 1e-6 ||
            !center.lengthSqr().isFinite() || direction.lengthSqr() !in .99999..1.00001) return null
        return RaftLaunch(SlideSpace.Main, last, travel, length, direction, center)
    }

    internal companion object {
        fun under(boat: InflatableBoat1x2Entity): RaftLaunch? {
            val segment = RollerMotion.steeringDeck(boat) ?: return null
            val head = segment.controllerPosition() ?: return null
            if (!boat.level().hasChunkAt(head)) return null
            val deck = boat.level().getBlockEntity(head) as? RollerConveyorBlockEntity ?: return null
            if (!deck.isController || deck.deckLength <= 0 || deck.plotPose()?.transformNormal(Vec3(0.0, 1.0, 0.0))?.y?.let { it < .5 } == true) return null
            val speed = deck.runDeckSpeed()
            return if (speed.isFinite() && speed != 0f) from(deck, speed > 0f) else null
        }

        fun from(deck: RollerConveyorBlockEntity, forward: Boolean): RaftLaunch {
            val direction = if (forward) deck.deckFacing else deck.deckFacing.opposite
            val last = deck.positionForOffset(if (forward) deck.deckLength - 1 else 0)
            return RaftLaunch(SlideSpace.ofLevelAndSub(requireNotNull(deck.level), last), last, direction, deck.deckLength)
        }
    }

    internal fun crossing(target: SlideSpace, frame: Frame, inward: Vec3, remaining: Double,
                          step: Double, halfWidth: Double): RaftSlideEntry.Hit? {
        if (projected || space != target || step <= .0 || remaining !in .0..length.toDouble()) return null
        val start = exit.subtract(axis.scale(remaining))
        val end = start.add(axis.scale(step))
        if (start.subtract(frame.center).dot(inward) > .0 || exit.subtract(frame.center).dot(inward) < .0) return null
        return RaftSlideEntry.hit(frame, inward, start, end, RaftPose.flat(travel.toYRot()), halfWidth)
    }

    // No mouth on this step. Deploy exactly at the edge, never at a downstream mouth.
    // True reserves the load even if the world refused it, so it can be retried in place.
    internal inline fun release(remaining: Double, step: Double, deploy: (Vec3, Vec3) -> Boolean,
                                consume: () -> Unit): Boolean {
        if (step <= .0 || step > 1.0 || remaining !in .0..step) return false
        if (deploy(exit, axis.scale(step))) consume()
        return true
    }

    internal fun straddles(frame: Frame, inward: Vec3, start: Vec3, end: Vec3): Boolean {
        val dot = axis.dot(inward)
        if (dot <= 1e-6 || end.subtract(start).dot(axis) <= .0) return false
        val lip = frame.center.subtract(exit).dot(inward) / dot
        return lip in -length.toDouble()..0.0 && end.subtract(exit).dot(axis) - lip < 1.0 &&
            abs(start.y - exit.y) < .01 && abs(end.y - exit.y) < .01
    }

    // Pending geometry may only request a new position sample. Do not cache its frame or a hit.
    internal fun nearLip(center: Vec3, inward: Vec3, position: Vec3): Boolean {
        val dot = axis.dot(inward)
        if (dot <= 1e-6) return false
        val lip = center.subtract(exit).dot(inward) / dot
        val delta = position.subtract(center)
        return lip in -length.toDouble()..0.0 && position.subtract(exit).dot(axis) - lip in -1.0..<1.0 &&
            abs(delta.x * axis.z - delta.z * axis.x) < .5
    }

    internal fun sameRun(other: RaftLaunch?) = other != null && space == other.space &&
        last == other.last && travel == other.travel && length == other.length

    internal fun crossed(frame: Frame, inward: Vec3, start: Vec3, end: Vec3, pose: RaftPose, halfWidth: Double): Boolean =
        start.subtract(frame.center).dot(inward) <= .0 && end.subtract(frame.center).dot(inward) >= .0 &&
            end.subtract(start).dot(axis) > .0 &&
            (RaftSlideEntry.hit(frame, inward, start, end, pose, halfWidth, this)?.clearance ?: -1.0) >= .0

    internal fun support(p: Vec3, v: Vec3): Pair<Vec3, Vec3>? {
        val delta = p.subtract(exit)
        if (delta.dot(axis) !in -length.toDouble()..<1.0 || abs(delta.x * axis.z - delta.z * axis.x) >= .5 ||
            v.dot(axis) <= .0) return null
        if (p.y > exit.y) return p to v
        return Vec3(p.x, exit.y, p.z) to Vec3(v.x, maxOf(.0, v.y), v.z)
    }

    internal fun cleared(p: Vec3) = p.subtract(exit).dot(axis) >= 1.05

    internal fun live(access: SlideSpaceAccess) = !projected && space == access.space &&
        access.getBlockEntity(last) is RollerConveyorBlockEntity

    // On a short downhill slide, the hull's lowest corner is the bow, already past the deck.
    // The stern still overhangs it. Test the extremal plate corner against the actual keel plane.
    // Only the hull has a plane; riders retain their full upright clearance checks.
    internal fun abovePlate(solid: AABB, at: AABB, hullUp: Vec3?): Boolean {
        if (!solid.intersects(at.deflate(1e-6))) return true
        if (hullUp == null || hullUp.y <= .0) return false
        val center = at.center
        val dx = center.x - if (hullUp.x >= .0) solid.maxX else solid.minX
        val dz = center.z - if (hullUp.z >= .0) solid.maxZ else solid.minZ
        return dx * hullUp.x + (center.y - solid.maxY) * hullUp.y + dz * hullUp.z >=
            RaftClearance.HALF_HEIGHT - 1e-6
    }

    internal fun isTop(cell: BlockPos, box: AABB): Boolean {
        if (projected || cell.y != last.y || abs(box.maxY - top) > 1e-6) return false
        val index = (last.x - cell.x) * travel.stepX + (last.z - cell.z) * travel.stepZ
        return index in 0 until length && last.relative(travel.opposite, index) == cell
    }
}
