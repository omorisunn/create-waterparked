package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.physics.SLIDE_WALL_THICKNESS
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class RaftClearance internal constructor(private val halfWidth: Double, private val heads: List<Head>) {
    internal companion object {
        const val HALF_HEIGHT = .09375
        fun minimumRadius(halfWidth: Double) = hypot(halfWidth, HALF_HEIGHT) + 1.0 / 32

        // A flat hull may fit under an open rim while its bounding disk protrudes.
        // Never hold an outward jump, a fall through the floor or a hull above the rim.
        fun settling(radial: Vec3, move: Vec3, gravity: Vec3, wall: Double) =
            radial.dot(gravity) < .0 && radial.dot(move) <= 1e-9 && radial.lengthSqr() <= wall * wall

        // An obstruction on the first step is a failed entry, not a one-frame ride.
        fun stopped(safe: List<SlideSample>) = if (safe.size < 2) null else
            SlideTrajectory(safe, SlideEndReason.BLOCKED, false, Vec3.ZERO)
    }

    internal class Head(val local: Vec3, val halfWidth: Double, val seatY: Double = .03125)

    // The same seats are checked for every sample of this synchronous build.
    constructor(boat: InflatableBoat1x2Entity) : this(boat.bbWidth / 2.0, boat.passengers.map { rider ->
        val seat = boat.seatPosition(rider, Vec3.ZERO, RaftPose.flat(0f))
        Head(seat.add(.0, rider.bbHeight - rider.getVehicleAttachmentPoint(boat).y + .03125, .0), rider.bbWidth / 2.0, seat.y)
    })

    // Sweep each occupied seat separately; an empty seat does not block a low beam.
    // The world is queried once per playback segment, not once per physics substep.
    internal inner class Sweep(private val world: RaftPose = RaftPose.flat(0f),
                               private val intersects: (AABB, AABB) -> Boolean) {
        private val previous = arrayOfNulls<AABB>(heads.size + 1)

        private fun test(index: Int, box: AABB): Boolean {
            val swept = previous[index]?.minmax(box) ?: box
            previous[index] = box
            return intersects(swept, box)
        }

        fun blocked(center: Vec3, pose: RaftPose): Boolean {
            val (f, r, u) = Triple(pose.forward, pose.right, pose.up)
            fun bound(a: Double, b: Double, c: Double) = abs(a) + abs(b) * halfWidth + abs(c) * HALF_HEIGHT
            if (test(0, AABB(center, center).inflate(bound(f.x, r.x, u.x), bound(f.y, r.y, u.y), bound(f.z, r.z, u.z)))) return true
            for ((i, head) in heads.withIndex()) {
                val top = center.add(pose.transform(head.local))
                val height = head.local.y - head.seatY
                val seat = top.subtract(u.scale(height))
                // positionRider rotates the seat, not the passenger's world-aligned collision box.
                val visual = AABB(seat, top).inflate(head.halfWidth, .0, head.halfWidth)
                fun span(x: Double, z: Double) = (abs(x) + abs(z)) * head.halfWidth
                val upright = AABB(seat, seat.add(world.up.scale(height))).inflate(
                    span(world.right.x, world.forward.x), span(world.right.y, world.forward.y),
                    span(world.right.z, world.forward.z))
                if (test(i + 1, visual.minmax(upright))) return true
            }
            return false
        }
    }

    private class Section(val frame: Frame, val open: (Float) -> Boolean) {
        val inner = frame.radius - SLIDE_WALL_THICKNESS

        fun inside(point: Vec3): Boolean {
            val d = point.subtract(frame.center)
            val x = d.dot(frame.lateral)
            val y = d.dot(frame.up)
            val angle = Math.toDegrees(atan2(y, x)).toFloat()
            return hypot(x, y) <= inner * frame.wallMultiplier(angle) + 1e-4 || open(angle)
        }

        fun clears(head: Head, center: Vec3, basis: RaftPose): Boolean {
            val point = center.add(basis.transform(head.local))
            val offset = basis.right.scale(head.halfWidth)
            return inside(point) && inside(point.add(offset)) && inside(point.subtract(offset))
        }
    }

    private val grid = HashMap<Long, MutableList<Section>>()
    private val minimum = minimumRadius(halfWidth)

    fun add(frames: List<Frame>, config: WaterslideSectorConfig) {
        val sectors = WaterslideSectorLayout.place(config)
        val open: (Float) -> Boolean = { angle -> WaterslideSectorLayout.sectorAt(sectors, angle)?.sector?.material == SectorMaterial.OPEN }
        for (frame in frames) grid.getOrPut(BlockPos.containing(frame.center).asLong()) { mutableListOf() }.add(Section(frame, open))
    }

    private fun nearest(point: Vec3): Section? {
        val cell = BlockPos.containing(point)
        var best: Section? = null
        var distance = 2.25
        for (pos in BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
            for (section in grid[pos.asLong()] ?: continue) {
                val d = point.distanceToSqr(section.frame.center)
                if (d < distance) {
                    best = section
                    distance = d
                }
            }
        }
        return best
    }

    // A circular solver body can lift a low, flat deck until the riders hit the roof.
    // Keep its actual draft only when that lift loses headroom. fits() still checks every sample.
    internal fun solverRadius(frame: Frame, point: Vec3, inward: Vec3): Double {
        val disk = hypot(halfWidth, HALF_HEIGHT)
        if (heads.isEmpty()) return disk
        val d = point.subtract(frame.center)
        val x = d.dot(frame.lateral)
        val y = d.dot(frame.up)
        if (y >= .0) return disk
        val wall = (frame.radius - SLIDE_WALL_THICKNESS) * frame.wallMultiplier(Math.toDegrees(atan2(y, x)).toFloat())
        val distance = hypot(x, y)
        val limit = maxOf(.05, wall - disk)
        if (distance <= limit) return disk
        val section = nearest(frame.center) ?: return disk
        val lifted = frame.center.add(frame.lateral.scale(x * limit / distance)).add(frame.up.scale(y * limit / distance))
        val basis = RaftPose.from(inward, frame.up)
        if (heads.all { section.clears(it, lifted, basis) }) return disk
        return (wall - distance).coerceIn(HALF_HEIGHT, disk)
    }

    fun fits(sample: SlideSample): Boolean {
        if (sample.radius - SLIDE_WALL_THICKNESS < minimum) return false
        val basis = RaftPose.from(sample.tangent, sample.up)
        for (z in -1..1) {
            val axial = basis.forward.scale(z.toDouble())
            val section = nearest(sample.tubeCenter.add(axial)) ?: continue
            if (section.inner < minimum) return false
            for (side in -1..1 step 2) {
                val edge = sample.center.add(axial).add(basis.right.scale(side * halfWidth))
                if (!section.inside(edge.add(basis.up.scale(HALF_HEIGHT))) || !section.inside(edge.subtract(basis.up.scale(HALF_HEIGHT)))) return false
            }
            for (head in heads) {
                if (abs(head.local.z - z) <= .75 && !section.clears(head, sample.center, basis)) return false
            }
        }
        return true
    }
}
