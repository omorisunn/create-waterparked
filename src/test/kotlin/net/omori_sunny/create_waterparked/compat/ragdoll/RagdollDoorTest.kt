package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorGeometry
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorMode
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorProvider
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import org.joml.Matrix3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** Run the actual wall sweep with an otherwise empty tube to isolate the attachment. */
internal object RagdollDoorTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L)
    private val empty = RagdollWall(FrozenEdge(key,
        listOf(Frame(.0f,z.scale(-4.0),z,x,y,1.1f),Frame(1f,z.scale(4.0),z,x,y,1.1f)),
        WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1,SectorMaterial.OPEN)) },
        y.scale(-11.0),true,true),.125)
    private val center = PartPose(Vec3.ZERO,x,y,z)
    private val layout = MechanicalDoorGeometry(1.1f,null,.125)
    private var holds = 0
    private val gate = RagdollDoor(center,layout) { holds++ }
    private val hull = RagdollHull()
    private val probe = AABB(-.06,-.06,-.06,.06,.06,.06)
    private val limb = AABB(-.125,-.3125,-.125,.0,.3125,.125)
    private val bodies = listOf(AABB(-.1875,-.3125,-.125,.1875,.25,.125),
        AABB(-.25,-.125,-.25,.25,.125,.25),limb,limb,limb,limb)

    private fun hit(p: Vec3, v: Vec3, box: AABB = probe, spin: Vec3 = Vec3.ZERO,
                    door: RagdollDoor = gate, axes: PartPose = center): Vec3 {
        check(hull.begin(PartPose(p,axes.x,axes.y,axes.z),axes.local(v),axes.local(spin),.025,5.0,Matrix3d().scaling(30.0)))
        hull.sweep(empty,box,listOf(door))
        if (!hull.impulse.solve()) return Vec3.ZERO
        val j = hull.impulse.linear
        return axes.vector(Vec3(j.x,j.y,j.z).scale(5.0))
    }

    private fun crowdedContact() {
        val impulse = RagdollImpulse()
        fun floor() {
            // Fill every slot with distinct supporting points on a flat floor.
            for (i in 0 until 80) {
                val x = (i%10-4.5)*.03
                val z = (i/10-3.5)*.03
                impulse.contact(.0,1.0,.0,x,-.125,z,.02,.0)
            }
        }
        for (order in 0..1) {
            check(impulse.begin(Vec3(.0,-.1,22.0),Vec3.ZERO,5.0,Matrix3d().scaling(30.0)))
            if (order == 0) floor()
            for (u in listOf(-.1,.1)) for (v in listOf(-.11,.11))
                impulse.contact(.0,.0,-1.0,u,v,.125,-2.0,.054)
            if (order == 1) floor()
            check(impulse.solve())
            check(22.0+impulse.linear.z*5 < 2.00001 && impulse.linear.y > .0) {
                "a full list of floor contacts hid the gate ${impulse.linear}"
            }
        }
    }

    private fun separateContacts() {
        holds = 0
        check(hull.blocked(probe,listOf(gate),emptyList()))
        check(!hull.blocked(probe.move(z),listOf(gate),emptyList()))
        check(!hull.blocked(probe.move(x.scale(2.0)),listOf(gate),emptyList()))
        check(holds == 0) { "entry clearance falsely held the door" }
        for (mode in MechanicalDoorMode.entries) for (sign in intArrayOf(-1,1)) {
            gate.update(mode,0f)
            for (target in bodies.indices) {
                holds = 0
                for ((index,body) in bodies.withIndex()) {
                    val vel = z.scale(28.0*sign)
                    val pos = z.scale((if (index == target) -.5 else -1.5)*sign)
                    val dv = hit(pos,vel,body)
                    if (index == target) check(dv.z*sign < -7.0) { "$mode missed part $target in direction $sign ($dv)" }
                    else check(dv == Vec3.ZERO) { "$mode leaked part $target into $index" }
                }
                check(holds == 1) { "hold count $holds for $mode" }
            }
            gate.update(mode,1f)
            holds = 0
            for (box in bodies) check(hit(z.scale(-.5*sign),z.scale(28.0*sign),box) == Vec3.ZERO)
            check(holds == 6)
            check(hit(Vec3(1.064,.0,-.4*sign),z.scale(24.0*sign)).z*sign < -.1)
        }
    }

    private fun gaps() {
        val v = z.scale(28.0)
        val throughX = Vec3(.55,.0,-.5)
        val throughY = Vec3(.0,.55,-.5)
        gate.update(MechanicalDoorMode.SLIDE,.35f)
        check(hit(throughY,v) == Vec3.ZERO && hit(throughX,v).z < .0)
        check(hit(Vec3(.0,.0,.0),x.scale(16.0)).x < -.1) // actual thickness of the exposed leaf
        check(hit(Vec3(.0,.0,.0),y.scale(16.0)) == Vec3.ZERO)
        gate.update(MechanicalDoorMode.LIFT,.35f)
        check(hit(throughX,v) == Vec3.ZERO && hit(throughY,v).z < .0)
        check(hit(Vec3(.0,.0,.0),y.scale(16.0)).y < -.1)
        gate.update(MechanicalDoorMode.APERTURE,.32f)
        check(hit(z.scale(-.5),v) == Vec3.ZERO)
        check(hit(Vec3(.73,.0,-.5),v).z < .0)
        // Reproduced on the test slide at 14 m/s. The torso can already be 27 mm beyond
        // the centre stripe while a trailing arm still hits a partly retracted leaf.
        for (open in listOf(.28f,.323f)) {
            gate.update(MechanicalDoorMode.SLIDE,open)
            for (dir in listOf(-1.0,1.0)) {
                val forward = z.scale(dir * 12.0)
                check(hit(Vec3(-.067,.077,dir * .027),forward,bodies[0]) == Vec3.ZERO)
                check(hit(Vec3(-.42,.077,dir * -.29),forward,limb).z * dir < -.01)
                check(hit(Vec3(.015,.077,dir * -.29),forward,limb) == Vec3.ZERO)
            }
        }
        gate.update(MechanicalDoorMode.SLIDE,.36f)
        // The arm turns in the opening, the centre does not move.
        val p = Vec3(.12,.0,.0)
        check(hit(p,Vec3.ZERO,limb) == Vec3.ZERO)
        check(hit(p,Vec3.ZERO,limb,z.scale(48.0)).x < -.01)
        gate.update(MechanicalDoorMode.SLIDE,1f)
        check(hit(p,Vec3.ZERO,limb,z.scale(48.0)) == Vec3.ZERO)
        // Swept sideways outside of the entire frame must not activate the safety hold.
        holds = 0
        check(hit(Vec3(1.6,.0,-.5),v) == Vec3.ZERO && holds == 0)
    }

    private fun slope() {
        val normal = Vec3(.48,-.64,.6)
        val lateral = Vec3(.8,.6,.0)
        val pose = PartPose(Vec3(.25,-.3,.5),lateral,normal.cross(lateral),normal)
        val door = RagdollDoor(pose,layout) {}
        door.update(MechanicalDoorMode.LIFT,.3f)
        val p = pose.p.add(normal.scale(-.42))
        val v = normal.scale(30.0)
        check(hit(p,v,door=door,axes=pose) == Vec3.ZERO)
        val dv = hit(p.add(pose.y.scale(.49)),v,door=door,axes=pose)
        check(dv.dot(normal) < -10 && abs(dv.dot(lateral)) < 1e-7 && abs(dv.dot(pose.y)) < 1e-7)
    }

    /** The same visible area and UV scale must survive tiling. Also exercise a
     * concave custom slide without assuming it can be clipped as a convex polygon. */
    private fun geometry() {
        val star = FloatArray(SlideProfile.SAMPLES) { (.8+.24*cos(8*PI*(it+.5)/SlideProfile.SAMPLES)).toFloat() }
        for (profile in listOf(null,star)) {
            val layout = MechanicalDoorGeometry(1.7f,profile,.125)
            for (mode in MechanicalDoorMode.entries) for (opening in listOf(0f,.02f,.21f,.38f,.76f,.99f,1f)) {
                val leaves = layout.panels(mode,opening)
                if (opening == 1f) check(leaves.isEmpty())
                val faces = layout.frame+leaves
                var expected = .0
                for (f in faces) {
                    val pts = f.vertices
                    val a = pts.first()
                    check(abs(f.normal.lengthSqr()-1.0) < 1e-8)
                    for (i in 1 until pts.lastIndex) {
                        val size = pts[i].subtract(a).cross(pts[i+1].subtract(a)).dot(f.normal)
                        check(size >= -1e-9)
                        expected += size
                    }
                }
                var actual = .0
                for (q in MechanicalDoorProvider.tile(faces,-.75,.625)) {
                    val a = Vec3(q.x0,q.y0,q.z0)
                    val b = Vec3(q.x1,q.y1,q.z1)
                    val c = Vec3(q.x2,q.y2,q.z2)
                    val d = Vec3(q.x3,q.y3,q.z3)
                    val normal = Vec3(q.nx,q.ny,q.nz)
                    actual += b.subtract(a).cross(c.subtract(a)).add(c.subtract(a).cross(d.subtract(a))).dot(normal)
                    fun verify(point: Vec3,u: Float,v: Float) {
                        check(u in 0f..1f && v in 0f..1f)
                        check(abs(a.distanceTo(point) - hypot((u-q.u0).toDouble(),(v-q.v0).toDouble())) < 2e-6)
                        check(abs(normal.dot(point.subtract(a))) < 1e-8)
                    }
                    verify(a,q.u0,q.v0)
                    verify(b,q.u1,q.v1)
                    verify(c,q.u2,q.v2)
                    verify(d,q.u3,q.v3)
                }
                check(abs(expected-actual) < 1e-6) { "$mode at $opening lost area $expected -> $actual" }
            }
        }
    }

    fun checkAll() {
        crowdedContact()
        separateContacts()
        gaps()
        slope()
        geometry()
        println("RagdollDoorTest: six parts, both directions, three door modes, safety hold, exposed edge, spin, slope and tiled faces passed")
    }
}
