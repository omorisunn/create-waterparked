package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeIndex
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.network.SlideBodyPortalPayload
import org.joml.Vector3d
import org.joml.Vector3dc

/** Per-part slide collision. Sable owns the joints, normal block collisions and integration. */
internal class RagdollSlideSupport(private val bodies: List<RagdollBody>) {
    /** Physical plot coordinates are unique for the lifetime of these parts. */
    fun partPositions() = bodies.map { it.block.blockPos.asLong() }.toLongArray()

    private class Surface(var edge: GuideEdge, thickness: Double) {
        val wall = RagdollWall(edge.shape, thickness)
        val doors = RagdollDoors()
        private var blades: RagdollBlades? = null
        fun rotors(state: BladeIndex.State?, partial: Double, contacts: RagdollBladeContacts): List<RagdollRotor> {
            val key = edge.shape.key
            val bucket = state?.buckets?.get(BladeIndex.PairKey(key.minPacked,key.maxPacked))
            if (bucket == null) {
                blades = null
                return emptyList()
            }
            val stations = bucket.sorted(edge.access.level,edge.field() ?: return emptyList())
            if (stations.isEmpty()) {
                blades = null
                return emptyList()
            }
            val cache = blades ?: RagdollBlades().also { blades = it }
            return cache.refresh(edge,stations,partial,contacts)
        }

        fun matches(next: GuideEdge, thickness: Double) =
            edge.shape.key == next.shape.key && edge.shape.key.primaryDirection == next.shape.key.primaryDirection &&
                edge.rev == next.rev && thickness == wall.thickness &&
                edge.shape.openStart == next.shape.openStart && edge.shape.openEnd == next.shape.openEnd
    }

    private var active: Surface? = null
    private var previous: Surface? = null
    private var following: Surface? = null
    // One scratch hull on ordinary slides. Allocate another only when an
    // unresolved motor contact needs the preceding hull to survive this sweep.
    private val solvers = arrayOfNulls<RagdollHull>(maxOf(1,bodies.size))
    private fun solver(i: Int) = solvers[i] ?: RagdollHull().also { solvers[i] = it }
    private val deferred = IntArray(bodies.size)
    private val scratch = Vector3d()
    private val zero = Vector3d()
    private val separation = RagdollSeparation(bodies.size,solver(0))
    private val targets = Array(bodies.size) { Vector3d() }
    private val hits = RagdollBladeContacts()

    fun commit(guide: RagdollSlideGuide) = hits.commit(guide)

    /** Check all six destinations before touching the solver. Only sweep
     * the portion travelled in the exit tube, never the gap between plots. */
    fun transfer(bridge: RagdollBridge, edge: GuideEdge, tx: PortalTransform, remaining: Vec3): Boolean {
        val access = edge.access
        val level = access.level
        val system = SubLevelPhysicsSystem.get(level) ?: return false
        val root = bodies.firstOrNull()?.body ?: return false
        val container = SubLevelContainer.getContainer(level) ?: return false
        if (!validGuideBodies(access,root) || bodies.size != 6) return false
        val pass = RagdollPass(tx,access)
        val next = Surface(edge,ModConfig.wallThickness().toDouble())
        val doors = next.doors.refresh(edge)
        val rotors = next.rotors(BladeIndex[level],.0,hits)
        val delta = if (access is MainSlideSpaceAccess) remaining else access.worldVector(tx.to.center,remaining)
        for (part in bodies) {
            val body = part.body
            if (body.level !== level || container.getSubLevel(body.uniqueId) !== body || !bridge.belongs(part,root)) return false
            val handle = system.getPhysicsHandle(body)?.takeIf { it.isValid() } ?: return false
            val m = body.massTracker?.centerOfMass ?: return false
            val current = measure(part,access) ?: return false
            if (!pass.add(part,handle,current.p)) return false
            val mapped = pass.map(current)
            val start = PartPose(mapped.p.subtract(remaining),mapped.x,mapped.y,mapped.z)
            val world = if (access is MainSlideSpaceAccess) start else PartPose(
                access.toWorld(start.p),access.toWorldNormal(start.x),access.toWorldNormal(start.y),
                access.toWorldNormal(start.z))
            val block = part.block.blockPos
            for (box in part.boxes) {
                val shape = box.move(block.x-m.x(),block.y-m.y(),block.z-m.z())
                if (!RagdollPass.fits(tx,current,shape) ||
                    solver(0).blocked(start.bounds(shape).expandTowards(remaining),doors,rotors) ||
                    !clear(system,world,shape,delta,true,false) ||
                    access is SubSlideSpaceAccess && !clear(system,start,shape,remaining,false,false)) return false
            }
        }
        if (!pass.commit(system,bridge)) return false
        SlideBodyPortalPayload.send(level,pass.world,bodies.map { it.body.uniqueId })
        // A separation correction measured on the old wall must never be
        // applied at the exit, even if the two stations are on one curve.
        separation.reset()
        active = null
        previous = null
        following = null
        return true
    }

    fun step(bridge: RagdollBridge, system: SubLevelPhysicsSystem, dt: Double, edge: GuideEdge,
             cursor: Int, guide: RagdollSlideGuide?, constraints: RagdollConstraints) {
        val root = bodies.firstOrNull()?.body ?: return
        val access = edge.access
        val level = system.level
        val shape = edge.shape
        if (access.level !== level || ServerWaterSimulation.spaceKey(access) != shape.key.space ||
            edge.field() == null && !ServerWaterSimulation.pendingEdge(shape.key, level.gameTime, edge.rev) ||
            !validGuideBodies(access, root)) return
        val thickness = ModConfig.wallThickness().toDouble()
        // Keep a hot strip when a hand enters a new curve and the torso
        // follows later. Rebind access to the freshly published guide edge.
        fun surface(next: GuideEdge): Surface {
            val cached = active?.takeIf { it.matches(next,thickness) }
                ?: previous?.takeIf { it.matches(next,thickness) }
                ?: following?.takeIf { it.matches(next,thickness) }
                ?: return Surface(next,thickness)
            cached.edge = next
            return cached
        }
        val center = surface(edge)
        val before = guide?.before?.takeIf { it.field() != null }?.let { surface(it) }
        val after = guide?.after?.takeIf { it.field() != null }?.let { surface(it) }
        fun bindWater(surface: Surface?) {
            if (surface == null) return
            surface.wall.field = surface.edge.field()?.takeIf { it.wetSpans.isNotEmpty() }
        }
        bindWater(center)
        bindWater(before)
        bindWater(after)
        val wet = center.wall.field != null || before?.wall?.field != null || after?.wall?.field != null
        val entering = active == null
        active = center
        previous = before
        following = after
        val container = SubLevelContainer.getContainer(level) ?: return
        val gravity = JOMLConversion.toMojang(DimensionPhysicsData.getGravity(level))
        val spin = carrierSpin(access, shape.frames[cursor].center)
        val currentDoors = center.doors.refresh(edge)
        val previousDoors = previous?.let { it.doors.refresh(it.edge) }.orEmpty()
        val followingDoors = following?.let { it.doors.refresh(it.edge) }.orEmpty()
        val blades = BladeIndex[level]
        // Sable exposes the end of the current substep. Sweep from its beginning.
        val partial = if (blades == null) .0 else (system.partialPhysicsTick - dt*20).coerceIn(.0,1.0)
        val currentRotors = center.rotors(blades,partial,hits)
        val previousRotors = previous?.rotors(blades,partial,hits).orEmpty()
        val followingRotors = following?.rotors(blades,partial,hits).orEmpty()
        if (entering) {
            // The upstream mods assemble the body at the player's feet. Wait for
            // real collider poses before fitting it into a low or tilted inlet.
            correct(system,bridge) { bounds ->
                val hull = solver(0)
                hull.blocked(bounds,currentDoors,currentRotors) ||
                    hull.blocked(bounds,previousDoors,previousRotors) ||
                    hull.blocked(bounds,followingDoors,followingRotors)
            }
        }
        val speedLimit = if (blades != null) ModConfig.flowSafetySpeedLimit() else CompatRules.MOTOR_LIMIT
        val exit = guide?.clearance
        exit?.beginStep()
        separation.reset()
        constraints.track(system,this)
        fun apply(part: RagdollBody, handle: RigidBodyHandle, m: Vector3dc, hull: RagdollHull) {
            val impulse = hull.impulse
            if (wet) {
                val delta = impulse.current(hull.start,dt,guide?.flowResponse(part.body === root) ?: .0,
                    guide?.wallAcceleration ?: .0)
                if (delta !== Vec3.ZERO) {
                    val world = access.worldVector(hull.start.p,delta)
                    if (world.lengthSqr().isFinite())
                        handle.addLinearAndAngularVelocity(scratch.set(world.x,world.y,world.z),zero)
                }
            }
            impulse.friction(SlideCurveGeometry::wallFriction)
            if (!constraints.attach(system,access,part,m,hull,dt))
                handle.applyLinearAndAngularImpulse(impulse.linear,impulse.torque)
            if (blades != null) for (j in 0 until impulse.resolved) {
                val row = impulse.point(j)
                if (row.push > 1e-8) row.blade?.contact(hull,row)
            }
        }

        var queued = 0
        for (i in bodies.indices) {
            val part = bodies[i]
            val body = part.body
            if (body.isRemoved || body.level !== level || container.getSubLevel(body.uniqueId) !== body ||
                !bridge.belongs(part,root)) continue
            val handle = system.getPhysicsHandle(body)?.takeIf { it.isValid() } ?: continue
            val hull = solver(queued)
            hull.motorSpeedLimit = speedLimit
            if (!prepare(part,handle,access,gravity,spin,dt,hull)) continue
            val m = body.massTracker.centerOfMass ?: continue
            val state = separation.parts[i]
            state.capture(part,hull.start,m)
            for (j in state.boxes.indices) {
                val local = state.boxes[j]
                exit?.observe(hull.start,local)
                hull.sweep(center.wall,local,currentDoors,currentRotors)
                // A leading arm can be past a joint while the torso is still on the old curve.
                previous?.wall?.let { hull.sweep(it,local,previousDoors,previousRotors) }
                following?.wall?.let { hull.sweep(it,local,followingDoors,followingRotors) }
            }
            val impulse = hull.impulse
            if (!impulse.solve()) continue
            // A later part can be pinched by the same spindle. Preserve the
            // original constraint order even for unrelated parts in this tail.
            val powered = blades != null && impulse.offerStroke()
            if (powered || queued != 0) deferred[queued++] = i
            else apply(part,handle,m,hull)
        }
        for (j in 0 until queued) {
            val hull = solver(j)
            if (!hull.impulse.matchStroke()) continue
            val part = bodies[deferred[j]]
            val handle = system.getPhysicsHandle(part.body)?.takeIf { it.isValid() } ?: continue
            val m = part.body.massTracker.centerOfMass ?: continue
            apply(part,handle,m,hull)
        }
    }

    private fun RagdollSeparation.Part.capture(part: RagdollBody, pose: PartPose, m: Vector3dc) {
        start = pose
        val block = part.block.blockPos
        for (box in part.boxes)
            boxes.add(box.move(block.x-m.x(), block.y-m.y(), block.z-m.z()))
    }

    /** Sable has integrated ordinary block collisions and solved the joint limits.
     * Keep its velocities and orientations. Only bodies verified on both sides of
     * this exact substep may contribute to the residual projection. */
    fun settle(system: SubLevelPhysicsSystem, bridge: RagdollBridge) {
        correct(system,bridge,null)
    }

    private fun correct(system: SubLevelPhysicsSystem, bridge: RagdollBridge, blocked: ((AABB) -> Boolean)?) {
        val center = active ?: return
        val access = center.edge.access
        val level = system.level
        val root = bodies.firstOrNull()?.body ?: return
        if (access.level !== level || !validGuideBodies(access,root)) return
        val container = SubLevelContainer.getContainer(level) ?: return
        for (i in bodies.indices) {
            val state = separation.parts[i]
            if (blocked == null && state.start == null) continue
            val part = bodies[i]
            val body = part.body
            if (body.isRemoved || body.level !== level || container.getSubLevel(body.uniqueId) !== body ||
                !bridge.belongs(part,root)) continue
            if (system.getPhysicsHandle(body)?.isValid() != true) continue
            val current = measure(part,access) ?: continue
            if (blocked != null) state.capture(part,current,body.massTracker.centerOfMass ?: continue)
            state.observe(current)
        }
        if (!separation.solve(center.wall,previous?.wall,following?.wall,entry = blocked != null)) return
        // Check all swept bounds before moving any part. An obstacle or an
        // unloaded chunk must not split a group correction in half.
        for (i in bodies.indices) {
            val state = separation.parts[i]
            val current = state.end ?: continue
            val offset = state.offset
            if (offset === Vec3.ZERO) continue
            val delta = if (access is MainSlideSpaceAccess) offset else access.worldVector(current.p,offset)
            if (!delta.lengthSqr().isFinite() || delta.lengthSqr() > .75*.75) return
            val world = if (access is MainSlideSpaceAccess) current else PartPose(
                access.toWorld(current.p),access.toWorldNormal(current.x),access.toWorldNormal(current.y),
                access.toWorldNormal(current.z))
            for (j in state.boxes.indices) {
                val local = state.boxes[j]
                if (blocked != null && blocked(current.bounds(local).expandTowards(offset))) return
                if (!clear(system,world,local,delta,true,blocked == null) ||
                    access is SubSlideSpaceAccess && !clear(system,current,local,offset,false,blocked == null)) return
            }
            if (!targets[i].set(bodies[i].body.logicalPose().position()).add(delta.x,delta.y,delta.z).isFinite) return
        }
        for (i in bodies.indices) {
            val state = separation.parts[i]
            if (state.end == null) continue
            val offset = state.offset
            if (offset === Vec3.ZERO) continue
            val part = bodies[i]
            val body = part.body
            val handle = system.getPhysicsHandle(body)?.takeIf { it.isValid() } ?: continue
            val pose = body.logicalPose()
            val target = targets[i]
            handle.teleport(target,pose.orientation())
            system.updatePose(body)
        }
    }

    private fun clear(system: SubLevelPhysicsSystem, pose: PartPose, box: AABB, delta: Vec3,
                      world: Boolean, release: Boolean): Boolean {
        val bounds = pose.bounds(box).expandTowards(delta)
        val level = system.level
        val border = level.worldBorder
        if (world && (bounds.minY < level.minBuildHeight || bounds.maxY > level.maxBuildHeight ||
            bounds.minX < border.minX || bounds.maxX > border.maxX ||
            bounds.minZ < border.minZ || bounds.maxZ > border.maxZ)) return false
        for (x in (kotlin.math.floor(bounds.minX).toInt() shr 4)..(kotlin.math.floor(bounds.maxX).toInt() shr 4))
            for (z in (kotlin.math.floor(bounds.minZ).toInt() shr 4)..(kotlin.math.floor(bounds.maxZ).toInt() shr 4))
                if (!level.hasChunk(x,z)) return false
        for (shape in level.getBlockCollisions(null,bounds))
            for (solid in shape.toAabbs())
                if (!RagdollBlockSweep.clear(pose,box,delta,solid,release)) return false
        return true
    }

    private fun measure(part: RagdollBody, access: SlideSpaceAccess): PartPose? {
        val body = part.body
        val mass = body.massTracker ?: return null
        if (mass.isInvalid) return null
        val transform = body.logicalPose()
        val world = JOMLConversion.toMojang(transform.transformPosition(mass.centerOfMass ?: return null,scratch))
        if (!world.lengthSqr().isFinite() || !access.level.isLoaded(BlockPos.containing(world))) return null
        val p = access.worldToLocal(world)
        fun axis(x: Double, y: Double, z: Double) = access.worldNormalToLocal(
            JOMLConversion.toMojang(transform.transformNormal(scratch.set(x,y,z))))
        return PartPose(p,axis(1.0,.0,.0),axis(.0,1.0,.0),axis(.0,.0,1.0))
    }

    private fun prepare(part: RagdollBody, handle: RigidBodyHandle, access: SlideSpaceAccess,
                        gravity: Vec3, carrierSpin: Vec3, dt: Double, hull: RagdollHull): Boolean {
        val mass = part.body.massTracker ?: return false
        val pose = measure(part,access) ?: return false
        val p = pose.p
        val world = access.toWorld(p)
        // Use the current substep velocity at the COM. Gravity is only predicted, never applied twice.
        val v = JOMLConversion.toMojang(handle.getLinearVelocity(scratch)).add(gravity.scale(dt))
        val speed = RagdollSlideContact.relativeVelocity(access,p,world,v)
        val w = access.localVector(world,JOMLConversion.toMojang(handle.getAngularVelocity(scratch)))
        return hull.begin(pose,pose.local(speed),pose.local(w.subtract(carrierSpin)),dt,
            mass.inverseMass,mass.inverseInertiaTensor)
    }

    companion object {
        /** For a rigid carrier v(p+e) - v(p) = omega cross e. Half the sum of
         * e cross that difference over three unit axes recovers omega. */
        fun carrierSpin(access: SlideSpaceAccess, p: Vec3): Vec3 {
            if (access is MainSlideSpaceAccess) return Vec3.ZERO
            val v = access.worldVelocityAt(p)
            val world = access.toWorld(p)
            fun delta(x: Double,y: Double,z: Double) =
                access.localVector(world,access.worldVelocityAt(p.add(x,y,z)).subtract(v))
            val x = delta(1.0,.0,.0)
            val y = delta(.0,1.0,.0)
            val z = delta(.0,.0,1.0)
            return Vec3(y.z-z.y,z.x-x.z,x.y-y.x).scale(.5)
        }
    }
}
