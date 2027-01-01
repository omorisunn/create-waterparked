package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import org.joml.Quaterniond
import org.joml.Vector3d

/** One change of reference frame for the entire joint graph. Do not move a
 * hand independently when it reaches the plane before the torso. */
internal class RagdollPass(private val local: PortalTransform, private val access: SlideSpaceAccess) {
    val world = local.world(access)
    private val rotation = world.rotation()
    private val spin = if (access is MainSlideSpaceAccess) Vec3.ZERO
        else access.worldVector(local.from.center,RagdollSlideSupport.carrierSpin(access,local.from.center))
    private val moves = ArrayList<Move>(6)

    private class State(val position: Vector3d, val orientation: Quaterniond,
                        val velocity: Vector3d, val angular: Vector3d) {
        fun valid() = position.isFinite && orientation.isFinite && velocity.isFinite && angular.isFinite
        fun apply(handle: RigidBodyHandle) {
            handle.teleport(position,orientation)
            // Query again after teleport. Some physics backends clear velocity.
            handle.addLinearAndAngularVelocity(
                velocity.sub(handle.getLinearVelocity(Vector3d()),Vector3d()),
                angular.sub(handle.getAngularVelocity(Vector3d()),Vector3d()))
        }
    }
    private class Move(val part: RagdollBody, val handle: RigidBodyHandle, val old: State, val next: State)

    fun map(pose: PartPose) = PartPose(local.point(pose.p),local.vector(pose.x),
        local.vector(pose.y),local.vector(pose.z))

    fun add(part: RagdollBody, handle: RigidBodyHandle, localCOM: Vec3): Boolean {
        val pose = part.body.logicalPose()
        val old = State(Vector3d(pose.position()),Quaterniond(pose.orientation()),
            handle.getLinearVelocity(Vector3d()),handle.getAngularVelocity(Vector3d()))
        val velocity = relative(world,JOMLConversion.toMojang(old.velocity),access.worldVelocityAt(localCOM),
            access.worldVelocityAt(local.point(localCOM)))
        val angular = relative(world,JOMLConversion.toMojang(old.angular),spin,spin)
        val next = State(JOMLConversion.toJOML(world.point(JOMLConversion.toMojang(old.position))),
            rotation.mul(old.orientation,Quaterniond()).normalize(),
            JOMLConversion.toJOML(velocity),JOMLConversion.toJOML(angular))
        if (!old.valid() || !next.valid()) return false
        moves.add(Move(part,handle,old,next))
        return true
    }

    fun commit(system: SubLevelPhysicsSystem, bridge: RagdollBridge): Boolean {
        if (moves.size != 6 || moves.any { !it.handle.isValid() }) return false
        var started = 0
        var complete = false
        try {
            for (move in moves) {
                started++
                move.next.apply(move.handle)
            }
            for (move in moves) system.updatePose(move.part.body)
            complete = true
        } finally {
            if (!complete) {
                for (i in 0 until started) {
                    val move = moves[i]
                    if (move.handle.isValid()) {
                        move.old.apply(move.handle)
                        system.updatePose(move.part.body)
                    }
                }
            }
        }
        for (move in moves) bridge.rotateImpact(move.part.body.uniqueId,rotation,move.old.velocity,move.next.velocity)
        return true
    }

    companion object {
        /** Preserve any genuine impulse between the previous measurement and
         * this crossing. Include the same carrier correction as the new pose. */
        fun impact(rotation: Quaterniond, sample: Vector3d, before: Vector3d, after: Vector3d): Vector3d =
            rotation.transform(sample.sub(before,Vector3d())).add(after)

        /** A limb can be angled across the wall although its centroid fits.
         * Project the oriented box, never a world-axis enclosure of it. */
        fun fits(tx: PortalTransform, pose: PartPose, shape: AABB): Boolean {
            if (tx.from.profile == null && tx.to.profile == null && tx.to.radius >= tx.from.radius) return true
            for (i in 0..7) {
                val corner = Vec3(if (i and 1 == 0) shape.minX else shape.maxX,
                    if (i and 2 == 0) shape.minY else shape.maxY,
                    if (i and 4 == 0) shape.minZ else shape.maxZ)
                if (!tx.clearsExit(pose.p.add(pose.vector(corner)),.0)) return false
            }
            return true
        }

        // Preserve velocity in the slide frame, including the velocity of a
        // rotating carrier at each individual centre of mass.
        fun relative(tx: PortalTransform, v: Vec3, before: Vec3, after: Vec3): Vec3 =
            tx.vector(v.subtract(before)).add(after)
    }
}
