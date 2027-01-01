package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideSweep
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

    private fun entry(shape: FrozenEdge) {
        check(RagdollSlideGuide.reachable(shape, .0, y, y.scale(-1.0)))
        check(!RagdollSlideGuide.reachable(shape, .0, y, y))
        check(!RagdollSlideGuide.reachable(shape, .0, y.scale(2.0), y.scale(-30.0)))
    }

    private fun clearance() {
        val foot = AABB(-.125,-.3125,-.125,.0,.3125,.125)
        for (n in listOf(z,z.scale(-1.0),y)) {
            val exit = RagdollClearance(30L,Vec3.ZERO,n)
            check(exit.retain(30L))
            val ahead = PartPose(n.scale(.8),x,y,z)
            val back = PartPose(n.scale(.25),x,n,x.cross(n))
            exit.beginStep()
            repeat(4) { exit.observe(ahead,foot) }
            exit.observe(back,foot)
            exit.observe(ahead,foot)
            check(exit.retain(31L)) { "trailing corner of rotated foot lost" }
            check(!exit.retain(50L)) { "detached body held indefinitely" }
            exit.beginStep()
            repeat(6) { exit.observe(ahead,foot) }
            check(!exit.retain(32L)) { "held after all boxes cleared" }
        }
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

    /** The hand is beyond the joint on the inside of a broad tube. The
     * nearest centreline point of its torso is still over 7 metres away. */
    private fun leadingHand() {
        val space = FlowSpaceKey.Ponder.fresh()
        val sectors = WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1,SectorMaterial.BLOCK)) }
        val frames = List(33) { i ->
            val t = i / 32f
            val a = (t - 1) * PI * .5
            val lateral = Vec3(kotlin.math.cos(a),.0,kotlin.math.sin(a))
            Frame(t,lateral.scale(8.2),lateral.cross(y),lateral,y,8f)
        }
        val turn = FrozenEdge(SlideEdgeKey(space,1L,2L),frames,sectors,y.scale(-10.0),true,false)
        val torso = Vec3(.36,.0,-.6)
        val hand = Vec3(.5,.0,.29)
        val projection = Projection()
        check(projection.project(turn,torso,10))
        check(turn.length - projection.arc > 7 && hand.distanceTo(torso) < 1)
        val box = AABB(-.125,-.3125,-.125,.0,.3125,.125)
        val hull = RagdollHull()
        val tensor = org.joml.Matrix3d().scaling(30.0)
        val bend = RagdollWall(turn,.125)
        for (reverse in listOf(false,true)) {
            val key = if (reverse) SlideEdgeKey(space,3L,2L) else SlideEdgeKey(space,2L,3L)
            val end = frames.last()
            val straight = listOf(end.copy(t=0f),end.copy(t=1f,center=end.center.add(.0,.0,4.0)))
            val path = if (reverse) straight.reversed().map { f ->
                f.copy(t=1f-f.t,tangent=f.tangent.scale(-1.0),lateral=f.lateral.scale(-1.0))
            } else straight
            fun register(other: List<Frame>, detached: Boolean = false): GuideEdge? {
                val peer = FrozenEdge(key,other,sectors,turn.gravity,!reverse && detached,reverse && detached)
                val index = RagdollGuideIndex()
                index.request(turn.key)
                index.add(Carrier,turn,1)
                index.add(Carrier,peer,1)
                val current = checkNotNull(index[turn.key])
                check(index.contactNeighbor(current,true) == null)
                return index.contactNeighbor(current,false)
            }
            check(register(path,true) == null)
            check(register(path.map { it.copy(center=it.center.add(.26,.0,.0)) }) == null)
            check(register(path.map { it.copy(tangent=it.tangent.scale(-1.0)) }) == null)
            val other = checkNotNull(register(path))
            check(hull.begin(PartPose(hand,x,y,z),x.scale(-8.0),Vec3.ZERO,.025,5.0,tensor))
            hull.sweep(bend,box)
            check(hull.impulse.count == 0)
            hull.sweep(RagdollWall(other.shape,.125),box)
            check(hull.impulse.solve() && hull.impulse.linear.x > .0) { "hand passed through adjacent wall" }
        }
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
        SlideSweep.spans(shape.key, 7.0, shape.length, next.key, 7.5, next.length) { edge, from, to ->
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

    private fun spinOnCarrier() {
        for (spin in listOf(Vec3(.75,-1.25,.3),x,z,Vec3.ZERO)) {
            val offset = Vec3(15.25,7.5,-9.0)
            val rotor = object : SlideSpaceAccess by Carrier {
                override fun worldVelocityAt(localPos: Vec3): Vec3 =
                    Carrier.toWorldNormal(spin.cross(localPos.subtract(offset))).add(-2.0,5.5,3.0)
            }
            for (p in listOf(offset,Vec3(8.5,21.0,-9.0),Vec3(12_000_000.5,-31.0,4_500_000.0))) {
                val observed = RagdollSlideSupport.carrierSpin(rotor,p)
                near(observed.distanceTo(spin),.0)
                val same = rotor.worldVelocityAt(p)
                near(RagdollSlideContact.relativeVelocity(rotor,p,rotor.toWorld(p),same).length(),.0)
            }
        }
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
        near(checkNotNull(RagdollSlideContact(shape, 4.0, p, bar, y).driveDelta()).length(), .0)
        fun contact(point: Vec3 = p, velocity: Vec3 = relative) =
            RagdollSlideContact(shape, 4.0, point, velocity, y)
        fun RagdollSlideContact.delta() = checkNotNull(driveDelta())
        near(contact().delta().length(), .0) // no gravity or launch velocity
        near(contact(velocity = y.scale(-2.0)).delta().y, .0) // sliding drive must not duplicate wall impulses
        near(contact(velocity = y).delta().y, .0)
        near(contact(Vec3(.0, .52, 4.0), y.scale(5.0)).delta().length(), .0)
        check(contact(Vec3(.0, .95, 4.0)).driveDelta() == null)
        val film = SurfaceCrossSection(4.0, -PI / 2, .5, .62, .0, 7.0, .0, .0)
        near(contact().apply { water(film, 7.0, 4.0) }.delta().z, 5.0 * .2 * (1 - .1 / .35))
        near(contact().apply { water(film, -7.0, 4.0) }.delta().z, -1.0)
        near(contact(z.scale(4.0)).apply { water(film, -7.0, 4.0) }.delta().z, .0)
        near(contact(z.scale(4.0)).apply { pulse(shape.frame(4.0), PI / 2, -3.0) }.delta().x, -3.0)
        val alongWall = contact().apply { pulse(shape.frame(4.0), PI / 2, -3.0) }.delta()
        check(alongWall.x < .0 && alongWall.y == .0) // vertical reaction belongs to the rigid contacts
        near(contact().apply { pulse(shape.frame(4.0), .0, 2.0) }.delta().let { Carrier.worldVector(p, it) }.x, 2.0)
        val capped = contact(velocity = y.scale(-12.0)).apply {
            water(film, 7.0, 4.0)
            pulse(shape.frame(4.0), .0, 128.0)
        }
        near(checkNotNull(capped.driveDelta()).length(), 4.0)
        near(capped.delta().y, .0)
        near(capped.delta().z, 4.0)
        near(contact(z.scale(4.0)).apply { pulse(shape.frame(4.0), 1.0, 128.0) }.delta().length(), 4.0)
        check(contact(velocity = Vec3(Double.NaN, .0, .0)).driveDelta() == null)
        check(contact(p, z.scale(-2.0)).apply { door(.4, .7) }.delta().length() == .0)
        check(contact(p, z.scale(2.0)).apply { door(-.4, .7) }.delta().length() == .0)
    }

    private fun thickWater(shape: FrozenEdge) {
        val wide = FrozenEdge(shape.key, shape.frames.map { it.copy(radius = 6f) }, shape.sectors, shape.gravity, false, false)
        val film = checkNotNull(SurfaceProfileBuilder.section(wide, 4.0, 5.0, 1, .05, 1.0, .0, null))
        val frame = wide.frame(4.0)
        fun push(r: Double, angle: Double, layer: SurfaceCrossSection = film): Double {
            val point = frame.center.add(frame.radial(angle).scale(r))
            val contact = RagdollSlideContact(wide, 4.0, point, Vec3.ZERO, y)
            contact.water(layer, 5.0, 4.0)
            return checkNotNull(contact.driveDelta()).z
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

    private fun currentOnStraightAndDownhill(shape: FrozenEdge) {
        // Integrate a part under the same normal load on dry concrete and a
        // thin stream. Newtonian gravity is integrated once, by the carrier.
        fun simulate(speed: Double, slope: Double, stream: Double?, steps: Int): Double {
            val dt = CompatRules.DT / steps
            val gravity = 32.0
            val mu = if (stream == null) 1.0 else CompatRules.wetFriction(1.0)
            val friction = mu * gravity * kotlin.math.sqrt(1.0-slope*slope) * dt
            var v = speed
            repeat(steps * 40) {
                v += gravity * slope * dt
                if (stream != null) v += CompatRules.wetDelta(stream,v,1.0,4.0,dt)
                v -= v.coerceIn(-friction,friction)
            }
            return v
        }
        for (steps in listOf(1,2,4,8)) {
            near(simulate(.1,.0,null,steps),.0)
            check(simulate(.0,.0,.4,steps) in .35..0.4) { "slow stream did not restart the rider" }
            check(simulate(.0,.0,-.4,steps) in -.4..-0.35)
            check(simulate(6.0,.12,3.0,steps) > 12.0) { "downhill water braked a faster rider" }
            check(simulate(.1,.12,3.0,steps) > simulate(.1,.12,null,steps))
            var axial = .0
            repeat(steps) { axial += CompatRules.wetDelta(2.0,axial,1.0,4.0,CompatRules.DT/steps) }
            near(axial,.4)
        }
        near(CompatRules.wetDelta(.0,10.0,1.0,4.0),.0)
        near(CompatRules.wetDelta(3.0,5.0,1.0,4.0),.0)
        near(CompatRules.wetDelta(-3.0,-5.0,1.0,4.0),.0)
        near(CompatRules.wetDelta(3.0,.0,1.0,.0),.0)
        near(CompatRules.wetDelta(3.0,.0,1.0,4.0,.025,1.0),.025)
        near(CompatRules.wetDelta(Double.NaN,.0,1.0,4.0),.0)
        val at = RagdollSlideContact(shape,4.0,Vec3(.0,-.52,4.0),Vec3.ZERO,y)
        check(at.allowsWallDrive && !at.torsoDriven)
        at.door(.3,.5)
        check(!at.allowsWallDrive)
        at.water(SurfaceCrossSection(4.0,-PI/2,.6,.62,.0,4.0,.0,.0),4.0,4.0)
        check(at.torsoDriven && at.driveDelta() == Vec3.ZERO)
    }

    private fun obstacles(shape: FrozenEdge) {
        fun crosses(a: Double, b: Double) = RagdollSlideContact.entersBand(a, b, 4.0, .6, .5, false)
        check(crosses(3.0, 5.0) && crosses(5.0, 3.0))
        check(crosses(3.0, 3.4) && !crosses(3.4, 4.0) && !crosses(4.0, 4.0) && !crosses(4.0, 5.0))
        check(!crosses(3.0, 3.3) && !crosses(5.0, 4.6))
        for (direction in listOf(-1.0, 1.0)) {
            // A cautious braking radius must not pull the torso back after a narrow passage.
            val leaving = RagdollSlideContact(shape, 4.0, z.scale(4.0), z.scale(direction * 1.8), y)
            leaving.door(-direction * .027, .5)
            check(leaving.driveDelta() == Vec3.ZERO)
            leaving.door(direction * .027, .5)
            near(checkNotNull(leaving.driveDelta()).z, -direction * 1.8)

            var speed = 20.0
            var gap = 6.0
            repeat(16) {
                val contact = RagdollSlideContact(shape, 4.0, z.scale(4.0), z.scale(direction * speed), y)
                contact.pulse(shape.frame(4.0), .0, direction * 2.0)
                contact.door(direction * (gap + .7), .7)
                val delta = checkNotNull(contact.driveDelta())
                check(delta.length() <= 4.000001)
                speed += delta.z * direction
                gap -= speed * CompatRules.DT
                check(gap >= -1e-7) { "tunnel: $gap at $speed" }
            }
            near(gap, .0)
            near(speed, .0)
        }
    }

    private fun curvedAccelerator(shape: FrozenEdge) {
        // A quarter turn. The entry from either end is deliberately far
        // enough from the station centre to expose a centre-frame kick.
        val frames = List(25) { i ->
            val angle = i * PI / 48.0
            val t = x.scale(kotlin.math.sin(angle)).add(z.scale(kotlin.math.cos(angle)))
            val side = y.cross(t)
            Frame(i / 24f, x.subtract(side).scale(5.0), t, side, y, 1f)
        }
        val edge = FrozenEdge(shape.key, frames, shape.sectors, shape.gravity, false, false)
        val centre = edge.length / 2
        for (travel in listOf(-1.0, 1.0)) {
            val from = centre - travel * 3
            val to = centre - travel * 2
            check(RagdollSlideContact.entersBand(from, to, centre, 2.2, 2.2, false))
            val hit = edge.frame(to)
            check(hit.tangent.dot(edge.frame(centre).tangent) < .95)
            for (angle in listOf(.0, PI / 4, PI / 2, -PI / 3)) for (rate in listOf(-3.0, 3.0)) {
                val body = RagdollSlideContact(edge, to, hit.center, hit.tangent.scale(2 * travel), y)
                body.pulseAlong(edge, to, angle, rate)
                val impulse = checkNotNull(body.driveDelta())
                near(impulse.dot(hit.tangent), rate * kotlin.math.cos(angle))
                near(impulse.dot(hit.lateral), rate * kotlin.math.sin(angle))
            }
        }
        // The current edge has a different primary direction. The station
        // was crossed just before the joint, on the tail of the curved edge.
        val next = RagdollSlideContact(shape, .2, z.scale(.2), z, y)
        next.pulseAlong(edge, edge.length, .0, 3.0)
        near(checkNotNull(next.driveDelta()).distanceTo(x.scale(3.0)), .0)
    }

    @JvmStatic fun main(args: Array<String>) {
        if ("--benchmark" in args) return RagdollHullBenchmark.main(args)
        val shape = tube(SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L))
        check(RagdollSlideGuide.reachable(shape, 0.0, Vec3.ZERO))
        check(!RagdollSlideGuide.reachable(shape, 0.0, y))
        check(!RagdollSlideGuide.reachable(shape, -.01, Vec3.ZERO)) { "Invalid arc clamped onto lip" }
        clearance()
        junctions(shape)
        leadingHand()
        rebuildWindow()
        spinOnCarrier()
        forces(shape)
        entry(shape)
        RagdollHullTest.main(args)
        RagdollDoorTest.checkAll()
        RagdollRotorTest.checkAll()
        RagdollConstraintsTest.checkAll()
        RagdollFrictionTest.checkAll()
        PortalPassTest.checkAll()
        thickWater(shape)
        currentOnStraightAndDownhill(shape)
        obstacles(shape)
        curvedAccelerator(shape)
        val mouth = FrozenEdge(shape.key, shape.frames, shape.sectors, shape.gravity, true, true)
        check(RagdollSlideGuide.reachable(mouth, .0, z.scale(-.436))) { "Grab bar torso is just outside an open lip" }
        check(RagdollSlideGuide.reachable(mouth, 8.0, z.scale(8.436)))
        check(!RagdollSlideGuide.reachable(shape, .0, z.scale(-.436)))
        check(!RagdollSlideGuide.reachable(mouth, .0, z.scale(-.56)))
        println("RagdollSlideContactTest: entry, moving spaces, junctions, film, gates and drive cap passed")
    }
}
