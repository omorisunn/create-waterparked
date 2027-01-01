package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniondc
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.abs

/** No native scene is required to test normal orientation, lifetime and rollback. */
internal object RagdollConstraintsTest {
    private class Limit(val fail: Boolean = false, val allowDamper: Boolean = false) : GenericConstraintHandle {
        var force = .0
        var valid = true
        var contacts = false
        var configured = false
        var removed = false
        override fun isValid() = valid && !removed
        override fun remove() {
            check(isValid)
            removed = true
            if (fail) error("injected removal failure")
        }
        override fun setContactsEnabled(enabled: Boolean) { contacts = enabled }
        override fun setLimit(axis: ConstraintJointAxis, min: Double, max: Double) {
            check(axis == ConstraintJointAxis.LINEAR_X && min == .0 && max >= 2.0)
            check(contacts)
            configured = true
        }
        override fun getJointImpulses(v: Vector3d, w: Vector3d) = error("no readback")
        override fun lockAxes(vararg axes: ConstraintJointAxis) = error("locked a free axis")
        override fun setFrame1(p: Vector3dc, q: Quaterniondc) = error("moved the slide")
        override fun setFrame2(p: Vector3dc, q: Quaterniondc) = error("moved the rider")
        override fun setMotor(axis: ConstraintJointAxis, target: Double, stiffness: Double,
                              damping: Double, hasForceLimit: Boolean, maxForce: Double) {
            check(allowDamper && axis == ConstraintJointAxis.LINEAR_Y && target == .0 && stiffness == .0)
            check(damping > .0 && hasForceLimit)
            force = maxForce
        }
    }

    private fun lifetime() {
        val batch = RagdollConstraints()
        check(!batch.addPart(0) { error("empty set") })
        val first = Limit()
        check(batch.addPart(1) { first })
        check(first.configured && !first.removed)
        val second = Limit()
        check(!batch.addPart(2) { if (it == 0) second else null })
        check(second.configured && second.removed && !first.removed)
        val third = Limit()
        check(!batch.addPart(2) { if (it == 0) third else throw UnsupportedOperationException() })
        check(third.removed && !first.removed)
        val invalid = Limit().apply { valid = false }
        check(!batch.addPart(1) { invalid } && !invalid.configured)
        val last = Limit()
        check(batch.addPart(1) { last })
        batch.clear()
        check(first.removed && last.removed)
        batch.clear()
        val released = Limit()
        val broken = Limit(true)
        check(batch.addPart(2) { if (it == 0) released else broken })
        check(runCatching { batch.clear() }.exceptionOrNull()?.message == "injected removal failure")
        check(released.removed && broken.removed)
        batch.clear()
    }

    private fun frames() {
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        val pose = PartPose(Vec3(-21.25,4.0,3.5),y,z,x)
        val mass = Vector3d(13_000_000.5,2.3,-4_500_000.5)
        for (axis in listOf(x,y,z,z.reverse(),x.reverse(),Vec3(-.7,.5,.1).normalize())) {
            val n = pose.vector(axis)
            val row = RagdollImpulse.Row()
            row.n.set(axis.x,axis.y,axis.z)
            row.point.set(.125,-.3125,.125)
            for (dt in listOf(.0125,.025,.05)) for (gap in listOf(-.18,-.001,.0,.004,.15,1.1)) {
                row.gap = gap
                val c = RagdollConstraints.frame(pose,mass,row,dt)
                check(c.lockedAxes().isEmpty())
                val f = c.orientation1().transform(Vector3d(1.0,.0,.0))
                check(f.distance(n.x,n.y,n.z) < 1e-8)
                val g = c.orientation2().transform(Vector3d(1.0,.0,.0))
                check(g.distance(axis.x,axis.y,axis.z) < 1e-8)
                check(Vector3d(c.pos2()).sub(mass).distance(row.point) < 1e-8)
                val actual = pose.p.add(pose.vector(Vec3(.125,-.3125,.125)))
                val signed = f.dot(Vector3d(actual.x,actual.y,actual.z).sub(c.pos1()))
                if (gap >= RagdollHull.SKIN) check(abs(signed-gap+RagdollHull.SKIN) < 1e-8)
                else check(signed in (-.35*dt-1e-8)..0.0)
                for (drive in listOf(-13.5, 4.0, 21.0)) {
                    row.drive = drive
                    val moving = RagdollConstraints.frame(pose,mass,row,dt)
                    check(Vector3d(moving.pos2()).distance(c.pos2()) < 1e-8)
                    val travel = Vector3d(moving.pos1()).sub(c.pos1())
                    check(travel.distance(Vector3d(f).mul(drive*dt)) < 1e-8)
                }
                row.drive = .0
            }
        }
    }

    private fun dampers() {
        val pose = PartPose(Vec3(4.0,-35.0,40.0),Vec3(.0,1.0,.0),Vec3(.0,.0,1.0),Vec3(1.0,.0,.0))
        val row = RagdollImpulse.Row()
        val free = Limit()
        RagdollConstraints.damp(free,row,.025)
        check(free.force == .0)
        row.n.set(-3.0,4.0,.0).normalize()
        row.tangentX = .48
        row.tangentY = .36
        row.tangentZ = .8
        row.friction = .125
        row.effectiveMass = .3
        for (dt in listOf(.0125,.025,.05)) {
            val c = RagdollConstraints.frame(pose,Vector3d(),row,dt)
            check(c.lockedAxes().isEmpty())
            check(c.orientation2().transform(Vector3d(.0,1.0,.0)).distance(.48,.36,.8) < 1e-8)
            check(c.orientation1().transform(Vector3d(.0,1.0,.0)).distance(.8,.48,.36) < 1e-8)
            val limit = Limit(allowDamper=true)
            RagdollConstraints.damp(limit,row,dt)
            check(abs(limit.force*dt-row.friction) < 1e-9)
        }
        val limits = arrayOf(Limit(allowDamper=true),Limit(allowDamper=true))
        check(!RagdollConstraints().addPart(2,{ i,handle ->
            if (i == 1) throw UnsupportedOperationException()
            RagdollConstraints.damp(handle,row,.025)
        }) { limits[it] })
        check(limits.all { it.removed })
    }

    fun checkAll() {
        dampers()
        frames()
        lifetime()
        println("RagdollConstraintsTest passed contact frames, free axes, bounded recovery and joint cleanup")
    }
}
