package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import org.joml.Vector3d

/** Contact impulses for one confirmed assembly. No position writes, prescribed pose or spin. */
internal class RagdollSlideSupport(private val bodies: List<ServerSubLevel>) {
    private class Sample(val body: ServerSubLevel, val handle: RigidBodyHandle, val position: Vec3,
                         val predicted: Vec3, val reaction: Vec3)
    private val projection = Projection()
    private val samples = ArrayList<Sample>(6)
    private val zero = Vector3d()

    fun step(bridge: RagdollBridge, system: SubLevelPhysicsSystem, dt: Double, edge: GuideEdge, cursor: Int) {
        val root = bodies.firstOrNull() ?: return
        val access = edge.access
        val level = system.level
        val shape = edge.shape
        if (access.level !== level || ServerWaterSimulation.spaceKey(access) != shape.key.space ||
            edge.field() == null && !ServerWaterSimulation.pendingEdge(shape.key, level.gameTime, edge.rev) ||
            !validGuideBodies(access, root)) return
        val container = SubLevelContainer.getContainer(level) ?: return
        val gravity = JOMLConversion.toMojang(DimensionPhysicsData.getGravity(level))
        samples.clear()
        // Measure every point before changing any handle. A removed or replaced plot is never adopted.
        for (body in bodies) {
            if (body.isRemoved || body.level !== level || container.getSubLevel(body.uniqueId) !== body ||
                !bridge.belongs(body, root)) continue
            val handle = system.getPhysicsHandle(body)?.takeIf { it.isValid() } ?: continue
            val origin = Vec3.atCenterOf(body.plot.centerBlock)
            val world = body.logicalPose().transformPosition(origin)
            if (!world.lengthSqr().isFinite() || !level.isLoaded(BlockPos.containing(world))) return
            val p = access.worldToLocal(world)
            val velocity = Sable.HELPER.getVelocity(level, body, origin)
            val v = RagdollSlideContact.relativeVelocity(access, p, world, velocity)
            val g = access.localVector(world, gravity)
            val reaction = contact(shape, cursor, p, v, g, dt, projection) ?: continue
            samples.add(Sample(body, handle, p, v.add(g.scale(dt)), reaction))
        }
        val torso = samples.firstOrNull() ?: return
        if (torso.body !== root) return
        // Sable's joints redistribute a torso-only impulse to all six masses. Share only the
        // closing component; a swinging limb cannot launch a stationary torso up the wall.
        val shared = samples.maxBy { it.reaction.lengthSqr() }.reaction
        if (shared.lengthSqr() < 1e-14) return
        val common = closing(shared, torso.predicted)
        for (sample in samples) {
            val delta = supported(common, sample.predicted, sample.reaction)
            if (delta.lengthSqr() < 1e-14) continue
            val change = access.worldVector(sample.position, delta)
            if (change.lengthSqr().isFinite()) sample.handle.addLinearAndAngularVelocity(JOMLConversion.toJOML(change), zero)
        }
    }

    companion object {
        fun contact(shape: FrozenEdge, cursor: Int, p: Vec3, v: Vec3, g: Vec3, dt: Double, at: Projection): Vec3? {
            if (!p.lengthSqr().isFinite() || !at.project(shape, p, cursor)) return null
            val frame = shape.frame(at.arc)
            // Projecting onto a clamped endpoint must not extend a phantom floor beyond the lip.
            if (at.arc == .0 && p.subtract(frame.center).dot(frame.tangent) < -CompatRules.RADIUS ||
                at.arc == shape.length && p.subtract(frame.center).dot(frame.tangent) > CompatRules.RADIUS) return null
            return RagdollSlideContact(shape, at.arc, p, v, frame.up).solve(dt, g)
        }

        private fun closing(impulse: Vec3, velocity: Vec3): Vec3 {
            val size = impulse.lengthSqr()
            return if (size < 1e-14) Vec3.ZERO else impulse.scale((-velocity.dot(impulse) / size).coerceIn(.0, 1.0))
        }

        fun supported(common: Vec3, predicted: Vec3, own: Vec3): Vec3 {
            val share = closing(common, predicted)
            val size = own.lengthSqr()
            if (size < 1e-14) return share
            return share.add(own.scale((1.0 - share.dot(own) / size).coerceIn(.0, 1.0)))
        }
    }
}
