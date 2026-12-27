package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey

object SlideExitTest {
    @JvmStatic fun main(args: Array<String>) {
        val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L)
        val x = Vec3(1.0, .0, .0)
        val y = Vec3(.0, 1.0, .0)
        // A returning flight must actually pass through the aperture, not just its extended plane.
        fun passes(a: Vec3, b: Vec3, normal: Vec3 = x) = SlideExit.crossed(a, b, Vec3.ZERO, normal, 1.0)
        check(passes(x.reverse(), x) && passes(x, x.reverse(), x.reverse()))
        check(!passes(x, x.scale(2.0)) && !passes(x, x.reverse()))
        check(!passes(x.reverse().add(y.scale(2.0)), x.add(y)))
        check(passes(x.reverse(), x.add(y.scale(1.2)))) // use the intersection, not the end of a fast step
        // A neighbouring carrier's enlarged capsule starts before its actual mouth and outside the wall.
        val start = Frame(0f, Vec3.ZERO, x, y.cross(x), y, 1f)
        val end = start.copy(t = 1f, center = x)
        fun inside(p: Vec3) = SlideExit.insideSpan(start, end, p, .3)
        check(!inside(x.scale(-.2)) && !inside(x.scale(1.2)))
        check(!inside(Vec3(.2, 1.1, .0)) && !inside(Vec3(.2, .8, .0)))
        check(inside(Vec3(.2, .55, .0)) && inside(Vec3.ZERO))
        fun sample(t: Double, d: Double, tube: Boolean, direction: Vec3 = x, height: Double = .0) =
            SlideSample(t, Vec3(d, height, .0), Vec3.ZERO, direction, y, 1f, 10.0,
                inTube = tube, flowEdge = if (tube || d == .0) key else null)
        val samples = listOf(sample(.0, -.5, true), sample(.05, .0, false), sample(.10, .5, false),
            sample(1.0, 9.5, false, y.reverse(), -9.0))
        val exit = SlideExit(1, false, 17)
        fun path(points: List<SlideSample> = samples, marker: SlideExit? = exit, open: Boolean = true,
                 reason: SlideEndReason = SlideEndReason.EXITED, transfer: Boolean = false) =
            SlideTrajectory(points, reason, open, y.scale(-30.0), transfer, marker)
        fun ready(ride: SlideTrajectory = path(), time: Double = .10, edge: SlideEdgeKey = key,
                  rev: Long = 17, open: Boolean = true, normal: Vec3 = x) =
            ride.openExit?.eligible(ride, ride.sampleAt(time), edge, rev, open, Vec3.ZERO, normal, 1.0) == true
        check(ready() && .10 < path().duration) // first clear sample, not the eventual impact
        // On a curved descent nearest-segment classification can lag the physical lip crossing.
        val late = listOf(sample(.0, -.4, true), sample(.05, .1, true),
            sample(.06, .2, false).copy(flowEdge = key), sample(.10, .6, false))
        check(ready(path(late, SlideExit(2, false, 17))))
        check(!ready(time = .04) && !ready(time = 1.0))
        check(!ready(path(marker = null))) // side flight has no mouth, even with an EXITED reason
        check(!ready(path(open = false)) && !ready(open = false))
        check(!ready(path(transfer = true)))
        for (reason in SlideEndReason.entries - SlideEndReason.EXITED) check(!ready(path(reason = reason)))
        check(!ready(rev = 18) && !ready(edge = SlideEdgeKey(key.space, 2L, 1L)))
        check(!ready(edge = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L)))
        check(!ready(normal = x.reverse()) && !ready(normal = Vec3.ZERO))
        val hop = samples.take(3) + sample(.2, -.5, true) + sample(.25, .0, false) + sample(.3, .5, false)
        check(!ready(path(hop))) // first flight is a jump, even if another leg ends at a real exit
        check(!ready(path(hop, SlideExit(4, false, 17))))
        check(ready(path(hop, SlideExit(4, false, 17)), .3))
        check(!ready(path(samples.take(3) + sample(.2, -.5, false, x.reverse())))) // jumps back through the same mouth
        check(ready(path(samples.take(3) + sample(.2, -.5, false, x.reverse(), -7.0)))) // misses mouth below
        val reversed = samples.map { it.copy(center = it.center.reverse(), tangent = it.tangent.reverse()) }
        check(ready(path(reversed, SlideExit(1, true, 17)), normal = x.reverse()))
        val box = AABB(-.3, .0, -.3, .3, 1.8, .3)
        fun clear(feet: Vec3, normal: Vec3) = SlideExit.cleared(box.move(feet), Vec3.ZERO, normal) { it }
        check(!clear(x.scale(.3), x) && clear(x.scale(.31), x))
        check(!clear(y.scale(-1.7), y.reverse()) && clear(y.scale(-1.81), y.reverse()))
        check(!clear(y.scale(-.1), y) && clear(y.scale(.1), y))
        val slope = x.subtract(y).normalize()
        check(!clear(x.scale(2.0), slope) && clear(x.scale(2.2), slope))
        check(!SlideExit.cleared(box.move(.5, .0, .0), Vec3.ZERO, x) { it.subtract(.3, .0, .0) })
        check(!clear(x, Vec3(Double.NaN, .0, .0)))
        val feet = x.scale(.7)
        val standing = SlideExit.body(box.move(feet), feet, 90f, 0f, 0f)
        val prone = SlideExit.body(box.move(feet), feet, 90f, 1f, 0f)
        check(SlideExit.cleared(standing, Vec3.ZERO, x) { it })
        check(!SlideExit.cleared(prone, Vec3.ZERO, x) { it })
        val velocity = Vec3(9.0, -2.0, 4.0)
        for (accepted in listOf(false, true)) {
            var calls = 0
            val ordinary = SlideExit.handoff(velocity) { perTick ->
                calls++
                check(perTick == velocity.scale(.05))
                accepted
            }
            check(calls == 1 && ordinary == if (accepted) null else velocity)
        }
        println("SlideExitTest: terminal flight, return, transfer, live geometry, full body and one velocity owner passed")
    }
}
