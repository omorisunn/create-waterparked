package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import kotlin.math.abs

object MobSlideTest {
    private val up = Vec3(.0, 1.0, .0)
    private val forward = Vec3(.0, .0, 1.0)
    private val right = up.cross(forward)
    private val gravity = up.scale(-32.0)
    private val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L)
    private val frame = Frame(0f, Vec3.ZERO, forward, right, up, 1f)
    private val open = WaterslideSectorConfig().apply {
        sectors += WaterslideSector(0, SectorMaterial.OPEN)
        sectors += WaterslideSector(1, SectorMaterial.BLOCK)
    }

    private fun edge(first: Frame = frame, config: WaterslideSectorConfig = open, start: Boolean = true) =
        FrozenEdge(key, (0..8).map { first.copy(t = it / 8f, center = first.center.add(first.tangent.scale(it * .5))) },
            config, gravity, start, true)

    @JvmStatic fun main(args: Array<String>) {
        val trough = edge()
        val roof = edge(config = WaterslideSectorConfig.defaultConfig())
        for ((name, width, height) in listOf(Triple("cow", .9, 1.4), Triple("sheep", .9, 1.3), Triple("pig", .9, .9),
            Triple("chicken", .4, .7), Triple("chick", .2, .35), Triple("zombie", .6, 1.95))) {
            val body = MobSlide(width, height, gravity)
            val p = up.scale(height * .5 - .88)
            fun cross(from: Double, to: Double, shape: FrozenEdge = trough, offset: Vec3 = p, first: Boolean = false) =
                body.hit(shape, offset.add(forward.scale(from)), offset.add(forward.scale(to)), right, first)
            val entry = checkNotNull(cross(-.05, .15)) { "$name at floor through mouth" }
            check(entry.towardSecond && entry.startT == null && abs(entry.fraction - .25) < 1e-6)
            check(cross(.0, .02)?.fraction == .0 && cross(4.05, 3.95)?.towardSecond == false)
            check(cross(.03, .06, first = true)?.fraction == 1.0 && cross(.03, .06) == null)
            check(cross(.01, -.05) == null && cross(.5, .6, first = true) == null)
            check(cross(-.01, .01, edge(start = false)) == null)
            check(cross(-.01, .01, offset = right.scale(1.1)) == null && cross(-.1, .1, offset = up.scale(-1.01)) == null)
            check((cross(-.05, .05, roof) != null) == (height <= 1.8)) { "$name through axial mouth, with roof" }
            check(cross(-.05, .05, edge(frame.copy(radius = 1.3f), WaterslideSectorConfig.defaultConfig()), Vec3.ZERO) != null)
            fun fall(shape: FrozenEdge = trough, lateral: Double = .0, z: Double = 1.5,
                     from: Double = 1.3, to: Double = -1.3, blocked: Boolean? = null): MobSlide.Hit? {
                val base = Vec3(lateral, (height - width) * .5, z)
                return body.hit(shape, base.add(up.scale(from)), base.add(up.scale(to)), right,
                    blocked = { it == blocked })
            }
            val drop = checkNotNull(fall()) { "$name fast vertical drop into an open trough" }
            check(drop.startT != null && abs(drop.arc - 1.5) < 1e-6)
            // A boost through the roof must not blacklist the entire segment for the rest of flight.
            val apex = Vec3(.0, (height - width) * .5 + .25, 1.5)
            val landing = apex.add(.0, -.5, .3)
            fun back(a: Vec3, b: Vec3, edge: FrozenEdge = trough) =
                body.hit(edge, a, b, forward, departed = key)
            check(back(apex, landing)?.startT != null && back(landing, apex) == null)
            check(back(apex, landing, roof) == null && back(apex.add(right), landing.add(right)) == null)
            check(back(p.add(.0, .0, 4.05), p.add(.0, .0, 3.95)) == null)
            check(back(apex.add(.0, .0, 2.3), landing.add(.0, .0, 2.3)) == null)
            check(fall(from = .01, to = -.01) != null && fall(from = -.01, to = .01) == null)
            check(fall(roof) == null && fall(lateral = 1.01) == null && fall(z = -.03) == null)
            check(fall(z = .05, blocked = true) == null && fall(z = 3.95, blocked = false) == null)
            check(fall(z = 1.5, blocked = true) != null)
            check(fall(edge(config = open.copyOf().apply { startAngle = 180f })) == null)
            check(fall(edge(config = open.copyOf().apply { sectors[1] = WaterslideSector(1, SectorMaterial.OPEN) })) == null)
            check(body.hit(trough, Vec3(1.4, -.1, 2.0), Vec3(.0, -.2, 2.0), forward) == null)
            val lower = body.lower(p, forward)
            check(abs(lower.dot(up) - body.radius + .88) < 1e-8) { "$name feet must match the entity and packet centre" }
            // The same constraint is used on the first sample, every substep and a field replacement.
            fun fit(center: Vec3, closed: Boolean) = body.fit(center, forward, true) { cap ->
                if (!closed && cap.y > 0) .0 else cap.length() + body.radius - .9
            }
            val initial = checkNotNull(fit(Vec3.ZERO, false))
            check(initial.y - height * .5 >= -.900001 && initial.distanceTo(Vec3.ZERO) < .1)
            val floor = checkNotNull(fit(p.subtract(up.scale(.04)), false))
            check(abs(floor.y - height * .5 + .9) < 1e-8 && fit(floor, false)!!.distanceToSqr(floor) < 1e-12)
            check((fit(floor, true) != null) == (height <= 1.8)) { "A closed pinch must not push $name through the floor" }
        }
        val pig = MobSlide(.9, .9, gravity)
        check(pig.hit(edge(frame.copy(profile = FloatArray(SlideProfile.SAMPLES) { .4f })),
            forward.scale(-.01), forward.scale(.01), forward) == null)
        val narrow = open.copyOf().apply {
            startAngle = 75f
            sectors[0] = WaterslideSector(0, SectorMaterial.OPEN, type = SectorType.FIXED, widthDegrees = 30f)
        }
        check(pig.hit(edge(config = narrow), Vec3(.0, 1.0, 1.0), Vec3(.0, -.2, 1.0), forward) == null)
        val slope = Vec3(.0, -.6, .8)
        val down = edge(frame.copy(tangent = slope, up = slope.cross(right)))
        val at = slope.scale(1.8)
        check(pig.hit(down, at.add(up), at.subtract(up), right)?.towardSecond == true)
        check(pig.hit(trough, up.add(forward), forward.subtract(up), forward, flow = { -2.0 })?.towardSecond == false)
        check(MobSlide.firstStep(Vec3.ZERO, forward, 1) == Vec3.ZERO)
        check(MobSlide.firstStep(Vec3.ZERO, forward, 0) == null)
        check(MobSlide.firstStep(Vec3.ZERO, forward.scale(7.0), 10) == null)
        check(MobSlide.firstStep(Vec3.ZERO, Vec3(Double.NaN, .0, .0), 10) == null)
        println("Mob slide OK: 6 body sizes, mouth and trough sweeps, guarded lips, walls, slopes and flow")
    }
}
