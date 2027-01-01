package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import org.joml.Quaterniond
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.atan2

/**
 * A wall limit lasts exactly one Sable substep. Rapier solves each part's normal
 * constraints together with the skeleton. A material contact may also damp
 * slip along one tangent. Its force is bounded and no axis is locked.
 */
internal class RagdollConstraints {
    private val pending = ArrayList<GenericConstraintHandle>(16)
    private val contacts = ArrayList<RagdollSlideSupport>()
    var owner: SubLevelPhysicsSystem? = null
        private set

    fun attach(system: SubLevelPhysicsSystem, access: SlideSpaceAccess, part: RagdollBody, massCenter: Vector3dc,
               hull: RagdollHull, dt: Double): Boolean {
        val carrier = when (access) {
            is MainSlideSpaceAccess -> null
            is SubSlideSpaceAccess -> access.sub
            else -> return false // A Create contraption has no ServerSubLevel to anchor.
        }
        if (carrier === part.body || owner != null && owner !== system) return false
        owner = system
        return addPart(hull.impulse.resolved, { index, limit ->
            damp(limit,hull.impulse.point(index),dt)
        }) { index ->
            val point = frame(hull.start,massCenter,hull.impulse.point(index),dt)
            system.pipeline.addConstraint(carrier,part.body,point)
        }
    }

    /** Never apply both a partial set of native limits and a full manual impulse. */
    internal inline fun addPart(count: Int, configure: (Int, GenericConstraintHandle) -> Unit = { _,_ -> },
                                create: (Int) -> GenericConstraintHandle?): Boolean {
        if (count == 0) return false
        val mark = pending.size
        var complete = false
        try {
            for (i in 0 until count) {
                val limit = create(i) ?: return false
                if (!limit.isValid) return false
                pending.add(limit)
                // The ordinary world collider must keep participating.
                limit.setContactsEnabled(true)
                limit.setLimit(ConstraintJointAxis.LINEAR_X,.0,8.0)
                configure(i,limit)
            }
            complete = true
            return true
        } catch (_: UnsupportedOperationException) {
            return false
        } finally {
            if (!complete) removeFrom(mark)
        }
    }

    fun track(system: SubLevelPhysicsSystem, support: RagdollSlideSupport) {
        if (owner != null && owner !== system) return
        owner = system
        contacts.add(support)
    }

    fun finish(system: SubLevelPhysicsSystem, bridge: RagdollBridge) {
        try {
            for (i in contacts.indices) contacts[i].settle(system,bridge)
        } finally {
            clear()
        }
    }

    fun clear() {
        contacts.clear()
        owner = null
        removeFrom(0)
    }

    private fun removeFrom(mark: Int) {
        var failure: Throwable? = null
        while (pending.size > mark) {
            val limit = pending.removeAt(pending.lastIndex)
            try {
                if (limit.isValid) limit.remove()
            } catch (e: Exception) {
                failure = failure ?: e
            } catch (e: LinkageError) {
                failure = failure ?: e
            }
        }
        failure?.let { throw it }
    }

    companion object {
        /** A zero-stiffness damper reacts against the real carrier and joints.
         * Friction is an impulse, while Rapier accepts a force ceiling. */
        internal fun damp(limit: GenericConstraintHandle, hit: RagdollImpulse.Row, dt: Double) {
            if (hit.friction <= .0) return
            limit.setMotor(ConstraintJointAxis.LINEAR_Y,.0,.0,16.0*hit.effectiveMass/dt,true,hit.friction/dt)
        }

        private fun align(basis: Quaterniond, slip: Vec3) {
            val local = basis.transformInverse(Vector3d(slip.x,slip.y,slip.z))
            basis.rotateX(atan2(local.z,local.y))
        }

        fun frame(pose: PartPose, massCenter: Vector3dc, hit: RagdollImpulse.Row, dt: Double): GenericConstraintConfiguration {
            val r = hit.point
            val dir = hit.n
            val n = pose.vector(Vec3(dir.x,dir.y,dir.z))
            val corner = pose.p.add(pose.vector(Vec3(r.x,r.y,r.z)))
            // Preserve the distance before impact. For a part already overlapping
            // (e.g. a foot on assembly), move the stop towards the wall gradually.
            // Correcting a deep initial overlap in one substep can launch the rider.
            val gap = hit.gap - RagdollHull.SKIN
            val distance = if (gap >= .0) gap else maxOf(gap*.16,-.35*dt)
            // Displace the unilateral stop by the normal travel of a driven surface.
            // Never bind a part to its tangent, and never pull a receding contact.
            val at = corner.add(n.scale(hit.limit(hit.drive*dt - distance,dt)))
            val wall = Vector3d(at.x,at.y,at.z)
            val part = Vector3d(massCenter).add(r)
            val base = Quaterniond().rotationTo(1.0,.0,.0,n.x,n.y,n.z)
            val limb = Quaterniond().rotationTo(1.0,.0,.0,dir.x,dir.y,dir.z)
            if (hit.friction > .0) {
                val slip = Vec3(hit.tangentX,hit.tangentY,hit.tangentZ)
                align(base,pose.vector(slip))
                align(limb,slip)
            }
            return GenericConstraintConfiguration(wall,part,base,limb)
        }
    }
}
