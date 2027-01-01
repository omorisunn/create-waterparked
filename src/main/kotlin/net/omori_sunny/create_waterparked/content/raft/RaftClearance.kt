package net.omori_sunny.create_waterparked.content.raft

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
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
        private const val NEAREST_RADIUS = 1.5
        private const val HALF_LENGTH = 1.0

        // fits probes the tube centre and one hull half-length in either direction.
        // Only sections within NEAREST_RADIUS of those probes can affect the result.
        internal fun routeBounds(samples: List<SlideSample>): AABB? {
            var minX = Double.POSITIVE_INFINITY
            var minY = minX
            var minZ = minX
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = maxX
            var maxZ = maxX
            for (sample in samples) {
                if (!sample.inTube) continue
                val p = sample.tubeCenter
                minX = minOf(minX, p.x)
                minY = minOf(minY, p.y)
                minZ = minOf(minZ, p.z)
                maxX = maxOf(maxX, p.x)
                maxY = maxOf(maxY, p.y)
                maxZ = maxOf(maxZ, p.z)
            }
            if (minX > maxX) return null
            return AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(HALF_LENGTH + NEAREST_RADIUS)
        }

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
                               private val intersects: (AABB, AABB, Vec3?) -> Boolean) {
        private val previous = arrayOfNulls<AABB>(heads.size + 1)

        /** No part of the hull or its riders occupies the space between portals. */
        fun arrive() = previous.fill(null)

        private fun test(index: Int, box: AABB, hullUp: Vec3? = null): Boolean {
            val swept = previous[index]?.minmax(box) ?: box
            previous[index] = box
            return intersects(swept, box, hullUp)
        }

        fun blocked(center: Vec3, pose: RaftPose): Boolean {
            val f = pose.forward
            val r = pose.right
            val u = pose.up
            fun bound(a: Double, b: Double, c: Double) = abs(a) + abs(b) * halfWidth + abs(c) * HALF_HEIGHT
            if (test(0, AABB(center, center).inflate(bound(f.x, r.x, u.x), bound(f.y, r.y, u.y), bound(f.z, r.z, u.z)), u)) return true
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

    private class Section(val frame: Frame, val placed: List<PlacedSector>) {
        val inner = frame.radius - SLIDE_WALL_THICKNESS

        fun inside(point: Vec3): Boolean {
            val d = point.subtract(frame.center)
            val x = d.dot(frame.lateral)
            val y = d.dot(frame.up)
            val distance = hypot(x, y)
            if (frame.profile == null && distance <= inner + 1e-4) return true
            val angle = Math.toDegrees(atan2(y, x)).toFloat()
            return frame.profile != null && distance <= inner * frame.wallMultiplier(angle) + 1e-4 ||
                WaterslideSectorLayout.sectorAt(placed, angle)?.sector?.material == SectorMaterial.OPEN
        }

        fun clears(head: Head, center: Vec3, basis: RaftPose): Boolean {
            val point = center.add(basis.transform(head.local))
            val offset = basis.right.scale(head.halfWidth)
            return inside(point) && inside(point.add(offset)) && inside(point.subtract(offset))
        }
    }

    private val grid = Long2ObjectOpenHashMap<MutableList<Section>>()
    private val minimum = minimumRadius(halfWidth)

    fun add(frames: List<Frame>, config: WaterslideSectorConfig) = add(frames, WaterslideSectorLayout.place(config))

    internal fun add(frames: List<Frame>, placed: List<PlacedSector>) {
        for (frame in frames) {
            val p = frame.center
            val key = BlockPos.asLong(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z))
            val sections = grid.get(key) ?: ArrayList<Section>().also { grid.put(key, it) }
            sections.add(Section(frame, placed))
        }
    }

    private fun nearest(point: Vec3): Section? {
        val x = Mth.floor(point.x)
        val y = Mth.floor(point.y)
        val z = Mth.floor(point.z)
        var best: Section? = null
        var distance = NEAREST_RADIUS * NEAREST_RADIUS
        // Preserve BlockPos.betweenClosed order when two sections are equally near.
        for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
            val sections = grid.get(BlockPos.asLong(x + dx, y + dy, z + dz)) ?: continue
            for (i in sections.indices) {
                val section = sections[i]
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
    internal fun solverRadius(frame: Frame, point: Vec3, inward: Vec3, placed: List<PlacedSector>): Double {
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
        // The chosen mouth is known before we build the trajectory and its clearance grid.
        val section = Section(frame, placed)
        val lifted = frame.center.add(frame.lateral.scale(x * limit / distance)).add(frame.up.scale(y * limit / distance))
        val basis = RaftPose.from(inward, frame.up)
        if (heads.all { section.clears(it, lifted, basis) }) return disk
        return (wall - distance).coerceIn(HALF_HEIGHT, disk)
    }

    fun fits(sample: SlideSample): Boolean {
        if (sample.radius - SLIDE_WALL_THICKNESS < minimum) return false
        val basis = RaftPose.from(sample.tangent, sample.up)
        for (z in -1..1) {
            val axial = basis.forward.scale(z * HALF_LENGTH)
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
