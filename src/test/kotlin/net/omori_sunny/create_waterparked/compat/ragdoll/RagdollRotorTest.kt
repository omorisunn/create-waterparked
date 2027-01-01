package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladePhase
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeMesh
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import org.joml.Matrix3d
import kotlin.math.PI
import kotlin.math.abs

/** A real four-spoke mesh on an open edge. Only the chosen part passes through a blade. */
internal object RagdollRotorTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val frame = PartPose(Vec3.ZERO,x,y,z)
    private val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L)
    private val empty = RagdollWall(FrozenEdge(key,
        listOf(Frame(.0f,z.scale(-4.0),z,x,y,1.5f),Frame(1f,z.scale(4.0),z,x,y,1.5f)),
        WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1,SectorMaterial.OPEN)) },
        y.scale(-11.0),true,true),.125)
    private val limb = AABB(-.125,-.3125,-.125,.0,.3125,.125)
    private val parts = listOf(AABB(-.1875,-.3125,-.125,.1875,.25,.125),
        AABB(-.25,-.125,-.25,.25,.125,.25),limb,limb,limb,limb)
    private fun rotor(axes: PartPose) = RagdollRotor(axes,PI) { CrossBladeMesh(1.3,1.5,contact=it) }
    private val wheel = rotor(frame)
    private val hull = RagdollHull()
    private data class Hit(val v: Vec3, val spin: Vec3, val cut: Boolean)
    private val clear = Hit(Vec3.ZERO,Vec3.ZERO,false)

    private fun hit(p: Vec3, velocity: Vec3 = Vec3.ZERO, box: AABB = limb, speed: Float = 0f,
                    disc: RagdollRotor = wheel, dt: Double = .025, angle: Double = 22.5,
                    spin: Vec3 = Vec3.ZERO): Hit {
        val axes = disc.pose
        disc.update(BladePhase(40,angle,speed),40,.0)
        val part = PartPose(axes.p.add(axes.vector(p)),axes.x,axes.y,axes.z)
        check(hull.begin(part,velocity,spin,dt,5.0,Matrix3d().scaling(30.0)))
        hull.sweep(empty,box,rotors=listOf(disc))
        val rows = hull.impulse
        if (!rows.solve()) return clear
        val cut = (0 until rows.resolved).any { rows.point(it).blade === disc && rows.point(it).push > .0 }
        val v = rows.linear
        val w = rows.torque
        return Hit(Vec3(v.x,v.y,v.z).scale(5.0),Vec3(w.x,w.y,w.z).scale(30.0),cut)
    }

    private fun expandedTube() {
        // The arm is 2/16 wide across the sweep. It starts clear on either
        // side of a moving spoke at the largest supported section multiplier.
        val large = RagdollRotor(frame,PI) { CrossBladeMesh(59.6375,59.7,contact=it) }
        val arm = Vec3(.0625,59.15,.0)
        for (side in listOf(-1,1)) {
            val rpm = 256f * side
            for (dt in listOf(.0125,.025,.05)) {
                val turn = 256.0 * 6 * dt
                for (i in 0 until 96) {
                    val angle = 22.5 - side * (.25 + (turn-.50)*(i+.5)/96)
                    val hit = hit(arm,speed=rpm,disc=large,dt=dt,angle=angle)
                    check(hit.cut && hit.v.x*side < .0 && hit.v.length() <= CompatRules.MOTOR_LIMIT + .5) { "outer arm skipped at $angle°, $rpm RPM, dt=$dt: $hit" }
                    check(abs(hit.v.y) < .025*hit.v.length()) { "late push used the old spoke orientation $hit" }
                    for (j in 0 until hull.impulse.resolved) {
                        val row = hull.impulse.point(j)
                        if (row.blade !== large) continue
                        check(row.impactTime in .0..dt)
                        check(hull.impact(row).distanceTo(arm) < .37) { "effect was not on the arm" }
                    }
                    val above = arm.add(.0,.0,.18)
                    check(hit(above,speed=rpm,disc=large,dt=dt,angle=angle) == clear)
                }
            }
            val gap = 22.5 - side * 82.0
            check(hit(arm,speed=rpm,disc=large,dt=.05,angle=gap) == clear)
        }
    }

    /** The wrist passes through the plane while its body turns. A late touch must
     * put the splash on the wrist in the struck pose, even on an inclined slide. */
    private fun movingArm() {
        var spark: Vec3? = null
        val wheel = RagdollRotor(frame,PI,{ p, _ -> spark = p }) { CrossBladeMesh(5.8,6.0,contact=it) }
        val tilted = PartPose(Vec3(-87.5,21.75,120.25),Vec3(.8,.6,.0),z,Vec3(.6,-.8,.0))
        val inclined = RagdollRotor(tilted,PI) { CrossBladeMesh(5.8,6.0,contact=it) }
        hull.motorSpeedLimit = 18.0
        try {
            for (sign in listOf(-1.0,1.0)) for (sense in listOf(-1.0,1.0)) {
                val p = Vec3(.0625,4.5,.2*sign)
                val v = Vec3(-sense,1.0,-8.0*sign)
                val spin = Vec3(5.0*sign,-2.0,4.0*sense)
                fun run(disc: RagdollRotor) = hit(p,v,speed=(128*sense).toFloat(),disc=disc,
                    dt=.05,angle=22.5 - 19.2*sense,spin=spin)
                val test = run(wheel)
                check(test.cut) { "spinning wrist missed $sign, $sense" }
                for (j in 0 until hull.impulse.resolved) {
                    val row = hull.impulse.point(j)
                    if (row.blade !== wheel) continue
                    check(row.impactTime in 0.01..0.04 && row.drive <= 18.0 + 1e-8)
                    wheel.contact(hull,row)
                    val pose = hull.start.advance(v,spin,row.impactTime)
                    val local = pose.local(checkNotNull(spark).subtract(pose.p))
                    check(limb.inflate(.005).contains(local))
                }
                val other = run(inclined)
                check(other.cut && other.v.distanceTo(test.v) < 1e-5 && other.spin.distanceTo(test.spin) < 1e-5)
            }
        } finally {
            hull.motorSpeedLimit = CompatRules.MOTOR_LIMIT
        }
    }

    fun checkAll() {
        expandedTube()
        movingArm()
        RagdollPinchTest.checkAll(frame,wheel,rotor(frame))
        val placement = RagdollHull()
        check(placement.blocked(parts.first(),emptyList(),listOf(wheel)))
        check(!placement.blocked(parts.first().move(z.scale(2.0)),emptyList(),listOf(wheel)))
        for (side in listOf(-1.0,1.0)) {
            for (target in parts.indices) for ((i,box) in parts.withIndex()) {
                val p = if (i == target) Vec3(.8,.0,-side*.55) else Vec3(.72,.72,-side*.55)
                val result = hit(p,z.scale(26*side),box)
                if (i == target) check(result.cut && side*result.v.z < -1) { "part $i skipped blade $result" }
                else check(result == clear) { "part $i caught in clear gap $result" }
            }
            val hand = Vec3(.8,.48*side,.0)
            check(hit(hand) == clear)
            check(hit(hand,speed=(-64*side).toFloat()) == clear)
            val turn = hit(hand,speed=(64*side).toFloat())
            check(turn.cut && turn.v.y*side > .0) { "stationary hand missed rotating edge $turn" }
            check(abs(turn.spin.z) > .01) { "off-centre hit did not turn arm" }
            val tilted = rotor(PartPose(Vec3(-.2,.5,.4),Vec3(.8,.6,.0),z,Vec3(.6,-.8,.0)))
            val other = hit(hand,speed=(64*side).toFloat(),disc=tilted)
            check(other.cut && other.v.distanceTo(turn.v) < 1e-6 && other.spin.distanceTo(turn.spin) < 1e-6)
            val fast = hit(hand,speed=(256*side).toFloat(),dt=.05)
            check(fast.cut && fast.v.y*side > .0) { "full tick sweep missed moving edge $fast" }
            check(hit(Vec3(1.6,.0,-side*.55),z.scale(26*side)) == clear)
        }
        val start = Vec3(.8,-.08,-.55)
        val crossing = Vec3(.0,5.0,27.0)
        check(hit(start,crossing).cut)
        for (j in 0 until hull.impulse.resolved) {
            val row = hull.impulse.point(j)
            if (row.blade == null) continue
            check(row.impactTime in 0.012..0.022)
            val center = start.add(crossing.scale(row.impactTime))
            check(limb.inflate(.005).contains(hull.impact(row).subtract(center)))
        }
        val hub = hit(Vec3(.0,.0,-.55),z.scale(14.0))
        check(hub.v.z < .0 && !hub.cut) { "hub mistaken for blade $hub" }
        for (angle in listOf(0.0,22.5,91.0,199.0)) {
            val support = hit(Vec3(-.7,.0,.56),z.scale(-7.0),speed=128f,angle=angle)
            check(support.v.z > .0 && !support.cut) { "support moved with rotor $support" }
        }
        println("RagdollRotorTest passed six isolated parts, gaps, both senses of rotation, support, hub and fast sweeps")
    }
}
