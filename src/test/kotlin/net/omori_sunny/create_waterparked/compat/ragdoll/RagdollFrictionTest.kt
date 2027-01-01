package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3d
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.random.Random

internal object RagdollFrictionTest {
    private val surface = ResourceLocation.withDefaultNamespace("gray_concrete")
    private val inertia = Matrix3d().scaling(2.0)
    private val incident = Vec3(3.0,-1.0,4.0)
    private val collision = RagdollImpulse()

    private fun expect(expected: Double, actual: Double) =
        check(abs(expected-actual) < 1e-6) { "expected $expected, got $actual" }

    private fun impact(mu: Double, v: Vec3 = incident, w: Vec3 = Vec3.ZERO, radius: Double = .0,
                       wall: Boolean = true, reserved: Boolean = false): RagdollImpulse.Row {
        check(collision.begin(v,w,.5,inertia))
        if (reserved) {
            collision.contact(1.0,.0,.0,.0,.0,.0,-100.0,1.0)
            collision.support(.0,1.0,.0,.0,-radius,.0,RagdollHull.SKIN,.025,surface)
        } else repeat(2) {
            collision.contact(.0,1.0,.0,.0,-radius,.0,.0,RagdollHull.SKIN,material=if (wall) surface else null)
        }
        check(collision.solve() && collision.resolved == 1)
        var reads = 0
        collision.friction {
            check(it == surface)
            reads++
            mu
        }
        check(reads == if (wall) 1 else 0)
        return collision.point(0)
    }

    private fun contactLimits() {
        for (reserve in listOf(false,true)) {
            val row = impact(.25,reserved=reserve)
            expect(2.0,row.push)
            expect(.5,row.friction)
            expect(.6,row.tangentX)
            expect(.0,row.tangentY)
            expect(.8,row.tangentZ)
            check(collision.linear.distance(-.3,2.0,-.4) < 1e-7 && collision.torque.length() == .0)
        }
        for (invalid in listOf(.0,Double.NaN,-.1,Double.POSITIVE_INFINITY)) {
            expect(.0,impact(invalid).friction)
            check(collision.linear.distance(.0,2.0,.0) < 1e-7)
        }
        expect(3.3,impact(1.65).friction)
        expect(.0,impact(1.65,wall=false).friction)
        expect(.0,impact(1.65,Vec3(.5,-1.0,.0),Vec3(.0,.0,-2.0),.25).friction)
        val arm = impact(5.0,Vec3(-.5,-1.0,.0),radius=.25)
        expect(1.6,arm.effectiveMass)
        expect(.8,arm.friction)
        expect(.8,collision.linear.x)
        expect(.2,collision.torque.z)
    }

    /** Free body mass = 2, moment of inertia = 1/2. With no normal bias,
     * even a very sticky surface cannot drive contact velocity through zero. */
    private fun passivity() {
        val random = Random(20261231)
        fun signed() = random.nextDouble(-25.0,25.0)
        repeat(2048) {
            val radius = random.nextDouble(.0,.75)
            val mu = random.nextDouble(.0,4.0)
            val v = Vec3(signed(),random.nextDouble(-20.0,-.001),signed())
            val w = Vec3(signed(),signed(),signed())
            val hit = impact(mu,v,w,radius)
            val out = Vector3d(v.x,v.y,v.z).fma(.5,collision.linear)
            val spin = Vector3d(w.x,w.y,w.z).fma(2.0,collision.torque)
            check(out.lengthSquared()+spin.lengthSquared()*.25 <= v.lengthSqr()+w.lengthSqr()*.25+1e-7)
            check(hit.friction in .0..(mu*hit.push+1e-8))
            spin.cross(hit.point).add(out)
            check(spin.dot(hit.tangentX,hit.tangentY,hit.tangentZ) >= -1e-7)
        }
    }

    fun checkAll() {
        contactLimits()
        passivity()
        println("RagdollFrictionTest passed material, seam, reserve, rolling, torque and 2048 dissipation cases")
    }
}
