package net.omori_sunny.create_waterparked.game.physics

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame

internal object RaftClearanceIndexTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val origin = Vec3(14_582_137.25, -26.25, -7_123_245.25)
    private val closed = WaterslideSectorLayout.place(WaterslideSectorConfig.defaultConfig())

    private class Tube(val frames: List<Frame>) {
        val bounds = entryBounds(frames)
    }

    private fun frame(at: Vec3, radius: Float) = Frame(0f, at, x, y.cross(x), y, radius)

    private fun sample(at: Vec3) = SlideSample(.0, at, at, x, y, 2f, 10.0)

    private fun grid(halfWidth: Double, tubes: List<Tube>, path: List<SlideSample>, filter: Boolean): RaftClearance {
        val clearance = RaftClearance(halfWidth, emptyList())
        val bounds = if (filter && tubes.size > 1) checkNotNull(RaftClearance.routeBounds(path)) else null
        for (tube in tubes) {
            if (bounds == null || tube.bounds.intersects(bounds)) clearance.add(tube.frames, closed)
        }
        return clearance
    }

    fun run() {
        val centre = sample(origin)
        val flight = sample(origin.add(500.0, 50.0, .0)).copy(inTube = false)
        val path = listOf(centre, flight)
        val box = checkNotNull(RaftClearance.routeBounds(path))
        check(!box.contains(flight.tubeCenter) && RaftClearance.routeBounds(listOf(flight)) == null)

        val far = Tube(listOf(frame(flight.tubeCenter, .4f)))
        // A wall 1.49 blocks beyond the bow is still eligible for the nearest-section search.
        val near = Tube(listOf(frame(origin.add(2.49, .0, .0), .4f)))
        check(box.contains(near.frames.single().center) && !box.intersects(far.bounds))
        val wide = Tube(listOf(frame(origin.add(.0, .0, .5), 2f)))
        val tight = Tube(listOf(frame(origin.add(.0, .0, -.5), .4f)))
        for (width in listOf(.5, 1.0)) {
            check(!grid(width, listOf(far, near), path, true).fits(centre))
            check(grid(width, listOf(far, wide), path, true).fits(centre))
            // Equal distances in different cells use the old X-fastest box iteration order.
            check(!grid(width, listOf(wide, tight), path, true).fits(centre))
            // In the same cell, first registration wins.
            val same = Tube(listOf(wide.frames.single().copy(radius = .4f)))
            check(grid(width, listOf(wide, same), path, true).fits(centre))
            check(!grid(width, listOf(same, wide), path, true).fits(centre))
        }
    }

    /** Compare the same grid and fit tests with and without the route filter. */
    fun benchmark() {
        val bean = ManagementFactory.getThreadMXBean() as ThreadMXBean
        check(bean.isThreadCpuTimeEnabled && bean.isThreadAllocatedMemoryEnabled)
        val park = List(512) { n ->
            val start = origin.add(n % 8 * 16.0, .0, n / 8 * 6.0)
            Tube(List(33) { frame(start.add(it * .5, .0, .0), 1f) })
        }
        val path = park.first().frames.map {
            sample(it.center).copy(center = it.center.add(.0, -.35, .0), radius = it.radius)
        }
        var accepted = 0L
        fun checkRoute(tubes: List<Tube>, filter: Boolean) {
            val clearance = grid(.5, tubes, path, filter)
            for (point in path) if (clearance.fits(point)) accepted++
        }
        val warm = park.take(16)
        repeat(3000) { checkRoute(warm, it % 2 == 0) }
        for (count in listOf(1, 8, 32, 128, 512)) {
            val tubes = park.take(count)
            val reps = maxOf(14, 1000 / count)
            val nanos = Array(2) { LongArray(7) }
            val bytes = Array(2) { LongArray(7) }
            repeat(3 * reps) { checkRoute(tubes, it % 2 == 1) }
            for (round in 0..6) for (turn in 0..1) {
                val mode = (round + turn) % 2
                val before = accepted
                val memory = bean.currentThreadAllocatedBytes
                val start = bean.currentThreadCpuTime
                repeat(reps) { checkRoute(tubes, mode == 1) }
                nanos[mode][round] = (bean.currentThreadCpuTime - start) / reps
                bytes[mode][round] = (bean.currentThreadAllocatedBytes - memory) / reps
                check(accepted - before == reps.toLong() * path.size)
            }
            fun result(mode: Int) = "${nanos[mode].sorted()[3]} ns, ${bytes[mode].sorted()[3]} B"
            println("slides=$count | full grid ${result(0)} | filtered ${result(1)}")
        }
    }
}
