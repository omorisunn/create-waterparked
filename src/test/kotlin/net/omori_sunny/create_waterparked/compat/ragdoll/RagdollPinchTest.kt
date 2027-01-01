package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladePhase
import org.joml.Matrix3d
import org.joml.Vector3d
import kotlin.math.abs

internal object RagdollPinchTest {
    private const val DT = .025

    // The six active points at tick 56 on a reverse 256 RPM blade in a
    // 14-block bend. Coordinates are in the right arm's centre-of-mass frame.
    // The wall normal almost exactly opposes the leading blade face.
    private val wrist = listOf(
        // normal, local corner, gap, drive, time of impact
        doubleArrayOf(.26766125,-.86307931,-.42831245, -.0625,.2786826,-.125, .047582453,7.2760658,.0051258992),
        doubleArrayOf(-.33415365,.53318044,.77721294, -.0625,-.3125,-.125, .048670471,7.2760486,.0078259179),
        doubleArrayOf(-.33223822,.53340423,.77788025, .0625,-.3125,-.10206356, .049967132,7.2760615,.0075120649),
        doubleArrayOf(-.228482,-.69012662,.68667403, .0625,-.29989453,.125, .28182909,29.999994,.010117681),
        doubleArrayOf(-.21131836,-.68881458,.69345442, -.0625,-.15243004,-.125, .2643757,29.99915,.0094275493),
        doubleArrayOf(.22459043,.68984934,-.68823471, .0625,-.3125,-.096710902, -.057943559,.0,.0)
    )

    private fun wristImpact(pose: PartPose, rotor: RagdollRotor) {
        val v = Vec3(-3.891959,-1.446257,1.454437)
        val w = Vec3(3.093150,2.371379,-1.735766)
        val solver = RagdollImpulse()
        for (order in listOf(wrist,wrist.reversed())) for (inv in listOf(5.0,1.0,10.0)) {
            val inertia = Matrix3d().scaling(inv*6)
            check(solver.begin(v,w,inv,inertia))
            for (s in order) {
                val n = Vector3d(s[0],s[1],s[2]).normalize()
                val gap = s[6]
                val drive = s[7]
                val bias = (RagdollHull.SKIN-gap)/DT
                val goal = drive + if (bias > .0) .22*bias else bias
                solver.contact(n.x,n.y,n.z,s[3],s[4],s[5],goal,gap,drive,if (drive > .0) rotor else null,s[8])
            }
            check(solver.solve())
            val next = Vector3d(v.x,v.y,v.z).fma(inv,solver.linear)
            val spin = Vector3d(w.x,w.y,w.z).fma(inv*6,solver.torque)
            check(next.length() in .1..10.0 && spin.length() in .1..30.0) { "pinch launched or froze wrist ($next, $spin)" }
            var blade = false
            var wall = false
            for (i in 0 until solver.resolved) {
                val row = solver.point(i)
                val speed = next.dot(row.n) + spin.dot(row.arm)
                check(abs(speed-row.speed) < 1e-4)
                if (row.blade === rotor) {
                    blade = true
                    check(row.advance > .0 && row.advance < 1.0)
                    // The native unilateral stop must yield by the same amount.
                    val joint = RagdollConstraints.frame(pose,Vector3d(),row,DT)
                    val stroke = Vector3d(joint.pos1()).sub(row.point).dot(row.n)
                    check(abs(stroke - row.speed*DT) < 1e-6)
                } else {
                    wall = true
                    check(speed >= -1e-5)
                }
            }
            check(blade && wall)
            // Reusing the scratch space must not slow a later, unobstructed push.
            check(solver.begin(Vec3.ZERO,Vec3.ZERO,inv,inertia))
            solver.contact(1.0,.0,.0,.0,.0,.0,26.0,RagdollHull.SKIN,26.0,rotor)
            check(solver.solve() && solver.point(0).advance == 1.0)
            check(abs(solver.linear.x*inv - 26.0) < 1e-6)
        }
    }

    private fun strokeSharing(pose: PartPose, rotor: RagdollRotor, other: RagdollRotor) {
        val skin = RagdollHull.SKIN
        val tensor = Matrix3d()
        val phase = BladePhase(40,.0,256f)
        fun limit(part: RagdollImpulse, gap: Double, drive: Double = 24.0, b: RagdollRotor? = rotor) {
            part.contact(1.0,.0,.0,.0,.0,.0,drive-(gap-skin)/DT,gap,drive,b)
        }
        fun force(fraction: Double) {
            val hand = RagdollImpulse()
            check(hand.begin(Vec3.ZERO,Vec3.ZERO,1.0,tensor))
            limit(hand,skin)
            check(hand.solve())
            // Represent a pinched part after it has used its local work budget.
            hand.point(0).advance = fraction
            check(hand.offerStroke())
        }
        for (order in listOf(listOf(.75,.375),listOf(.375,.75))) {
            rotor.update(phase,40,.0)
            other.update(phase,40,.0)
            val leg = RagdollImpulse()
            check(leg.begin(Vec3.ZERO,Vec3.ZERO,2.0,tensor))
            limit(leg,skin+.05)
            leg.contact(.0,1.0,.0,.0,.0,.0,6.0,skin,6.0,other)
            leg.contact(.0,.0,1.0,.0,.0,.0,1.0,skin)
            check(leg.solve() && leg.offerStroke())
            for (fraction in order) force(fraction)
            check(rotor.stroke == .375 && other.stroke == 1.0)
            check(leg.matchStroke() && leg.resolved == 3)
            val expected = 24*.375 - .05/DT
            check(abs(leg.linear.x*2-expected) < 1e-8)
            check(abs(leg.linear.y*2-6.0) < 1e-8 && abs(leg.linear.z*2-1.0) < 1e-8)
            for (i in 0 until leg.resolved) {
                val row = leg.point(i)
                check(row.advance == if (row.blade === rotor) .375 else 1.0)
                if (row.blade === rotor) {
                    val frame = RagdollConstraints.frame(pose,Vector3d(),row,DT)
                    check(abs(frame.pos1().x()-expected*DT) < 1e-8)
                }
            }

            // The motor still has to cross the initial gap. If its shorter
            // stroke no longer reaches that part, there is no phantom impact.
            val foot = RagdollImpulse()
            check(foot.begin(Vec3.ZERO,Vec3.ZERO,1.0,tensor))
            limit(foot,skin+.30)
            check(foot.solve() && foot.offerStroke())
            check(!foot.matchStroke() && foot.resolved == 0)
            check(foot.linear.lengthSquared() == .0 && foot.torque.lengthSquared() == .0)

            // Refit the active contacts instead of scaling the net impulse.
            check(foot.begin(Vec3.ZERO,Vec3.ZERO,1.0,tensor))
            limit(foot,skin+.30)
            foot.contact(.0,1.0,.0,.0,.0,.0,4.0,skin)
            check(foot.solve() && foot.offerStroke())
            check(foot.matchStroke() && foot.resolved == 1)
            check(foot.point(0).blade == null && abs(foot.linear.y-4.0) < 1e-8)

            rotor.update(phase,40,.5)
            check(rotor.stroke == 1.0)
            // Contact with a stopped blade still blocks the approaching limb.
            check(foot.begin(Vec3(-3.0,.0,.0),Vec3.ZERO,1.0,tensor))
            limit(foot,skin,.0)
            check(foot.solve() && !foot.offerStroke())
            check(abs(foot.linear.x-3.0)<1e-8 && rotor.stroke == 1.0)
        }
    }

    fun checkAll(pose: PartPose, rotor: RagdollRotor, other: RagdollRotor) {
        wristImpact(pose,rotor)
        strokeSharing(pose,rotor,other)
    }
}
