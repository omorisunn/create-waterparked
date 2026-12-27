package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeSweep
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.ServerFlowViews
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.flow.solver.radial
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import kotlin.math.PI
import kotlin.math.abs

/** Standalone checks on measured body samples; no world, player or SPR bootstrap. */
object RagdollSlideContactTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)
    private fun tube(key: SlideEdgeKey) = FrozenEdge(key, listOf(
        Frame(0f, Vec3.ZERO, z, x, y, 1f), Frame(1f, z.scale(8.0), z, x, y, 1f)
    ), WaterslideSectorConfig().apply {
        startAngle = 180f
        sectors += WaterslideSector(1, SectorMaterial.BLOCK)
        sectors += WaterslideSector(2, SectorMaterial.OPEN)
    }, y.scale(-32.0), false, false)

    private fun near(a: Double, b: Double) = check(abs(a - b) < 1e-7) { "$a != $b" }

    private fun landing(shape: FrozenEdge) {
        // 0.7.5 applies the launch in post-physics. At the first seated sample a falling
        // torso may already touch the wall. Even without gravity the next step must be safe.
        val p = Vec3(.0, -.52, 4.0)
        val v = Vec3(.0, -12.0, 3.0)
        val impact = RagdollSlideContact(shape, 4.0, p, v, y)
        val next = p.add(v.add(checkNotNull(impact.solve())).scale(CompatRules.DT))
        check(next.y - CompatRules.RADIUS >= -impact.here.wall - 1e-7) {
            "Fell through slide: torso centre=${next.y}, wall=${-impact.here.wall}"
        }
    }

    private fun substeps(shape: FrozenEdge) {
        val gravity = y.scale(-11.0) // the Sable dimension, not the ordinary rider's -32
        val at = Projection()
        fun step(p: Vec3, v: Vec3, dt: Double) = RagdollSlideSupport.contact(shape, 0, p, v, gravity, dt, at)
        for (steps in listOf(1, 2, 4)) for (fall in listOf(.0, 12.0, 30.0)) {
            val dt = CompatRules.DT / steps
            var p = Vec3(.0, if (fall == .0) -.52 else .4, 4.0)
            var v = y.scale(-fall)
            repeat(80 * steps) {
                val reaction = checkNotNull(step(p, v, dt))
                if (it == 0 && fall == 12.0) near(reaction.length(), .0) // still clear, no extra gravity
                v = v.add(reaction).add(gravity.scale(dt))
                p = p.add(v.scale(dt))
                check(p.y >= -.5200001 && v.y <= 1e-7) { "dt=$dt, fall=$fall, step=$it, p=$p, v=$v" }
            }
            near(p.y, -.52)
            near(v.y, .0)
        }
        val atFloor = Vec3(.0, -.52, 4.0)
        for (dt in listOf(.0, -.025, .1, Double.NaN)) check(step(atFloor, Vec3.ZERO, dt) == null)
        check(step(Vec3(.0, -.52, 8.5), y.scale(-12.0), .025) == null) // actual mouth
        check(step(Vec3(.0, 1.0, 4.0), y.scale(8.0), .025) == null) // escaped through opening
        val above = Vec3(.0, .92, 4.0)
        val fastFall = y.scale(-30.0)
        val first = step(above, fastFall, .05) ?: Vec3.ZERO
        check(above.add(fastFall.add(first).add(gravity.scale(.05)).scale(.05)).y >= -.5200001) {
            "The first seated step can cross the entire open tube before the first server scan"
        }
        check(RagdollSlideGuide.reachable(shape, .0, y, y.scale(-1.0)))
        check(!RagdollSlideGuide.reachable(shape, .0, y, y))
        check(!RagdollSlideGuide.reachable(shape, .0, y.scale(2.0), y.scale(-30.0)))
        val launch = Vec3(.0, -12.0, 3.0)
        val world = Carrier.toWorld(atFloor)
        val motion = Carrier.worldVector(atFloor, launch).add(Carrier.worldVelocityAt(atFloor))
        val local = RagdollSlideContact.relativeVelocity(Carrier, atFloor, world, motion)
        val change = Carrier.worldVector(atFloor, checkNotNull(step(atFloor, local, .025)))
        near(change.x, .0); near(change.y, 12.275); near(change.z, .0)
        near(motion.add(change).x, 11.0) // launch plus carrier, once
    }

    private fun jointLoad() {
        // Conservative test: assume instantaneous rigid coupling of all six 0.7.5 masses.
        // A torso-only change leaves most of a downward launch after the joint solve.
        val mass = listOf(1.4, .35, .2, .2, .45, .45)
        val speeds = listOf(12.0, 12.0, 10.8, 10.8, 10.8, 10.8)
        val common = y.scale(12.0)
        val momentum = mass.indices.sumOf { i ->
            val incoming = y.scale(-speeds[i])
            val own = if (i == 0) common else Vec3.ZERO
            val correction = RagdollSlideSupport.supported(common, incoming, own)
            mass[i] * incoming.add(correction).y
        }
        near(momentum / mass.sum(), .0)
        near(RagdollSlideSupport.supported(common, y, Vec3.ZERO).length(), .0)
        near(RagdollSlideSupport.supported(common, y.scale(-12.0), y.scale(14.0)).y, 14.0)
    }

    private fun rebuildWindow() {
        val clock = GuideClock(30L)
        check(clock.step(30, false) { true } == GuideStep.WAIT) // mounted during rebuild
        check(clock.step(30, true) { error("duplicate tick") } == GuideStep.WAIT)
        check(clock.step(31, true) { error("live field") } == GuideStep.SAMPLE)
        check(clock.step(32, false) { true } == GuideStep.WAIT)
        check(clock.step(33, true) { false } == GuideStep.SAMPLE)
        check(clock.step(33, true) { false } == GuideStep.WAIT)
        check(clock.step(34, false) { false } == GuideStep.STOP) // withdrawn or replacement
        check(GuideClock(30).step(31, false) { true } == GuideStep.STOP)
        val lifetime = GuideClock(20)
        for (tick in 20L..419L) check(lifetime.step(tick, tick % 2 == 0L) { true } != GuideStep.STOP)
        check(lifetime.step(420, false) { true } == GuideStep.STOP)
    }

    private object Carrier : SlideSpaceAccess {
        override val level: ServerLevel get() = error("No world in contact math")
        override val space = SlideSpace.Contraption(1)
        override fun getBlockEntity(pos: BlockPos) = error("No lookup")
        override fun getBlockState(pos: BlockPos) = error("No lookup")
        override fun localGravity() = error("Sable integrates gravity")
        override fun toWorldNormal(local: Vec3) = Vec3(local.z, local.y, -local.x)
        override fun worldNormalToLocal(world: Vec3) = Vec3(-world.z, world.y, world.x)
        override fun toWorld(local: Vec3) = toWorldNormal(local).add(15.0, 22.0, 32.0)
        override fun worldToLocal(world: Vec3) = worldNormalToLocal(world.subtract(15.0, 22.0, 32.0))
        override fun worldVelocityAt(localPos: Vec3) = Vec3(8.0, .0, -localPos.z)
    }

    private fun junctions(shape: FrozenEdge) {
        val index = RagdollGuideIndex()
        val next = tube(SlideEdgeKey(shape.key.space, 3L, 2L))
        val other = tube(SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L))
        index.request(shape.key)
        index.request(other.key)
        for (edge in listOf(shape, next, other)) index.add(Carrier, edge, 42L)
        val current = checkNotNull(index[shape.key])
        check(index.neighbor(current, 2L)?.shape === next)
        check(index.neighbor(checkNotNull(index[other.key]), 2L) == null)
        var pulses = 0
        BladeSweep.spans(shape.key, 7.0, shape.length, next.key, 7.5, next.length) { edge, from, to ->
            if (RagdollSlideContact.entersBand(from, to, 7.75, .25, .25, edge == next.key)) pulses++
            false
        }
        check(pulses == 2) // outgoing leg, then the reversed leg's very first station
        index.add(Carrier, tube(SlideEdgeKey(shape.key.space, 2L, 4L)), 42L)
        check(index.neighbor(current, 2L) == null) // ambiguous joint
        index.clear()
        check(index[shape.key] == null)

        val space = FlowSpaceKey.Main(2L, ResourceLocation.withDefaultNamespace("overworld"))
        val key = SlideEdgeKey(space, 1L, 2L)
        val guide = GuideEdge(Carrier, tube(key), 42L)
        var field = SlideSurfaceField(key, 8.0, 1L, emptyList(), 42L)
        ServerFlowViews.register { field }.use {
            check(guide.field() === field)
            field = SlideSurfaceField(key, 8.0, 2L, emptyList(), 43L)
            check(guide.field() == null)
            field = SlideSurfaceField(SlideEdgeKey(space, 2L, 1L), 8.0, 3L, emptyList(), 42L)
            check(guide.field() == null)
        }
        check(guide.field() == null)
    }

    private fun forces(shape: FrozenEdge) {
        val p = Vec3(.0, -.52, 4.0)
        val world = Carrier.toWorld(p)
        val relative = RagdollSlideContact.relativeVelocity(Carrier, p, world, Vec3(10.0, .0, -4.0))
        check(relative == z.scale(2.0))
        val launch = Carrier.worldVector(p, z.scale(3.0)).add(Carrier.worldVelocityAt(p))
        val rootVelocity = LaunchAdapter.DEFERRED_075.input(launch).scale(.4)
        val bar = RagdollSlideContact.relativeVelocity(Carrier, p, world, rootVelocity)
        near(bar.z, 3.0)
        near(checkNotNull(RagdollSlideContact(shape, 4.0, p, bar, y).solve()).length(), .0)
        fun contact(point: Vec3 = p, velocity: Vec3 = relative) =
            RagdollSlideContact(shape, 4.0, point, velocity, y)
        fun RagdollSlideContact.delta() = checkNotNull(solve())
        near(contact().delta().length(), .0) // no gravity or launch velocity
        near(contact(velocity = y.scale(-2.0)).delta().y, 2.0)
        near(contact(velocity = y).delta().y, .0)
        near(contact(Vec3(.0, .52, 4.0), y.scale(5.0)).delta().length(), .0)
        check(contact(Vec3(.0, .95, 4.0)).solve() == null)
        val film = SurfaceCrossSection(4.0, -PI / 2, .5, .62, .0, 7.0, .0, .0)
        near(contact().apply { water(film, 7.0, 4.0) }.delta().z, 5.0 * .2 * (1 - .1 / .35))
        near(contact().apply { water(film, -7.0, 4.0) }.delta().z, -1.0)
        near(contact(z.scale(4.0)).apply { water(film, -7.0, 4.0) }.delta().z, .0)
        near(contact(z.scale(4.0)).apply { pulse(shape.frame(4.0), PI / 2, -3.0) }.delta().x, -3.0)
        val alongWall = contact().apply { pulse(shape.frame(4.0), PI / 2, -3.0) }.delta()
        check(alongWall.x < .0 && alongWall.y > .0) // a lateral kick at the floor must clear the curved wall
        near(contact().apply { pulse(shape.frame(4.0), .0, 2.0) }.delta().let { Carrier.worldVector(p, it) }.x, 2.0)
        val capped = contact(velocity = y.scale(-12.0)).apply {
            water(film, 7.0, 4.0)
            pulse(shape.frame(4.0), .0, 128.0)
        }
        near(checkNotNull(capped.driveDelta()).length(), 4.0)
        near(capped.delta().y, 12.0)
        near(capped.delta().z, 4.0)
        near(contact(z.scale(4.0)).apply { pulse(shape.frame(4.0), 1.0, 128.0) }.delta().length(), 4.0)
        check(contact(velocity = Vec3(Double.NaN, .0, .0)).solve() == null)
        check(contact(p, z.scale(-2.0)).apply { door(.4, .7) }.delta().length() == .0)
        check(contact(p, z.scale(2.0)).apply { door(-.4, .7) }.delta().length() == .0)

        val throat = FrozenEdge(shape.key, listOf(
            Frame(0f, Vec3.ZERO, z, x, y, 1f), Frame(.5f, z.scale(.5), z, x, y, .94f),
            Frame(1f, z, z, x, y, 1f)
        ), shape.sectors, shape.gravity, false, false)
        val fast = RagdollSlideContact(throat, .0, y.scale(-.5), z.scale(20.0), y)
        check(fast.delta().y >= 1.59) { "Endpoint-only prediction tunnels through a narrow section" }
    }

    private fun thickWater(shape: FrozenEdge) {
        val wide = FrozenEdge(shape.key, shape.frames.map { it.copy(radius = 6f) }, shape.sectors, shape.gravity, false, false)
        val film = checkNotNull(SurfaceProfileBuilder.section(wide, 4.0, 5.0, 1, .05, 1.0, .0, null))
        val frame = wide.frame(4.0)
        fun push(r: Double, angle: Double, layer: SurfaceCrossSection = film): Double {
            val point = frame.center.add(frame.radial(angle).scale(r))
            val contact = RagdollSlideContact(wide, 4.0, point, Vec3.ZERO, y)
            contact.water(layer, 5.0, 4.0)
            return checkNotNull(contact.solve()).z
        }
        val rest = 5.9 - CompatRules.MARGIN
        check(rest > film.surfaceRadius + CompatRules.RADIUS && rest < film.surfaceRadius + film.thickness)
        check(push(rest, film.centerAngle) > .99) { "fully submerged torso at the bottom receives no flow" }
        near(push(.5, film.centerAngle), .0)
        near(push(rest, film.centerAngle + film.halfAngle + .02), .0)
        near(push(rest, PI / 2, film.copy(centerAngle = PI / 2)), .0) // open side
        // The profile is thicker in the middle and thinner near the banks. Match the rendered layer.
        for (fraction in listOf(.08, .5, .92)) {
            val radius = SurfaceProfileBuilder.vertex(frame, film, fraction).surface.distanceTo(frame.center)
            val angle = film.centerAngle + (fraction * 2 - 1) * film.halfAngle
            near(push(radius - CompatRules.RADIUS / 2, angle), .5)
        }
    }

    private fun obstacles(shape: FrozenEdge) {
        fun crosses(a: Double, b: Double) = RagdollSlideContact.entersBand(a, b, 4.0, .6, .5, false)
        check(crosses(3.0, 5.0) && crosses(5.0, 3.0))
        check(crosses(3.0, 3.4) && !crosses(3.4, 4.0) && !crosses(4.0, 4.0) && !crosses(4.0, 5.0))
        check(!crosses(3.0, 3.3) && !crosses(5.0, 4.6))
        for (direction in listOf(-1.0, 1.0)) {
            var speed = 20.0
            var gap = 6.0
            repeat(16) {
                val contact = RagdollSlideContact(shape, 4.0, z.scale(4.0), z.scale(direction * speed), y)
                contact.pulse(shape.frame(4.0), .0, direction * 2.0)
                contact.door(direction * (gap + .7), .7)
                val delta = checkNotNull(contact.solve())
                check(delta.length() <= 4.000001)
                speed += delta.z * direction
                gap -= speed * CompatRules.DT
                check(gap >= -1e-7) { "tunnel: $gap at $speed" }
            }
            near(gap, .0)
            near(speed, .0)
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        val shape = tube(SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L))
        check(RagdollSlideGuide.reachable(shape, 0.0, Vec3.ZERO))
        check(!RagdollSlideGuide.reachable(shape, 0.0, y))
        check(!RagdollSlideGuide.reachable(shape, -.01, Vec3.ZERO)) { "Invalid arc clamped onto lip" }
        junctions(shape)
        rebuildWindow()
        forces(shape)
        landing(shape)
        substeps(shape)
        jointLoad()
        thickWater(shape)
        obstacles(shape)
        val mouth = FrozenEdge(shape.key, shape.frames, shape.sectors, shape.gravity, true, true)
        check(RagdollSlideGuide.reachable(mouth, .0, z.scale(-.436))) { "Grab bar torso is just outside an open lip" }
        check(RagdollSlideGuide.reachable(mouth, 8.0, z.scale(8.436)))
        check(!RagdollSlideGuide.reachable(shape, .0, z.scale(-.436)))
        check(!RagdollSlideGuide.reachable(mouth, .0, z.scale(-.56)))
        println("RagdollSlideContactTest: substeps, landing, joint load, space, junctions, film, gates and drive cap passed")
    }
}
