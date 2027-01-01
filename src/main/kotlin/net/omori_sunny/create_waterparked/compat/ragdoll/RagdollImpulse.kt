package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3dc
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.max

/**
 * Select the independent contacts of one rigid body. All vectors here are in its
 * local axes, with the lever arms measured from Sable's actual centre of mass.
 * Sable resolves these points with the joints. Summing J and r cross J gives
 * the equivalent free-body impulses when a native joint is unavailable.
 */
internal class RagdollImpulse {
    internal class Row {
        val point = Vector3d()
        var gap = .0
        val n = Vector3d()
        val arm = Vector3d()
        val angular = Vector3d()
        var priority = .0
        var direction = 0
        var minimum = .0
        var drive = .0
        var advance = 1.0
        var speed = .0

        // Preserve the travel up to impact. Only the motor stroke and the
        // correction of an existing overlap yield under load.
        fun limit(target: Double, dt: Double): Double {
            if (advance == 1.0) return target
            return target - (1.0 - advance) * maxOf(.0, target, drive * dt)
        }
        var blade: RagdollRotor? = null
        var impactTime = .0
        var push = .0
        var material: ResourceLocation? = null
        var friction = .0
        var surface: WallTriangle? = null
        val hit = Vector3d()
        var wet = false
        var effectiveMass = .0
        var tangentX = .0
        var tangentY = .0
        var tangentZ = .0
    }

    private companion object {
        const val CONTACTS = 48
        const val STOPS = 16
    }
    private val rows = Array(CONTACTS + STOPS) { Row() }
    private var stops = 0
    var driven = false
        private set
    private val directions = IntArray(6)
    private var inverseMass = .0
    private lateinit var tensor: Matrix3dc
    private val v = Vector3d()
    private val w = Vector3d()
    private val lever = Vector3d()
    val linear = Vector3d()
    val torque = Vector3d()
    var count = 0
        private set
    var resolved = 0
        private set

    fun point(index: Int): Row = rows[active[index]]

    fun begin(velocity: Vec3, spin: Vec3, inverseMass: Double, inverseInertia: Matrix3dc): Boolean {
        for (i in 0 until count) {
            rows[i].blade = null
            rows[i].surface = null
        }
        // If solve() had no primary contacts it skipped the reserved rows.
        // Do not keep a previous curve and all its cached faces alive.
        for (i in CONTACTS until CONTACTS + stops) rows[i].surface = null
        count = 0
        stops = 0
        driven = false
        directions.fill(0)
        resolved = 0
        linear.zero()
        torque.zero()
        if (!velocity.lengthSqr().isFinite() || !spin.lengthSqr().isFinite() ||
            !inverseMass.isFinite() || inverseMass <= .0 || !inverseInertia.isFinite) return false
        v.set(velocity.x, velocity.y, velocity.z)
        w.set(spin.x, spin.y, spin.z)
        this.inverseMass = inverseMass
        tensor = inverseInertia
        return true
    }

    /** A dense set of swept bevels can fill all normal slots before the wall
     * is tested. Retain nearby supports separately until all boxes are swept. */
    fun support(nx: Double, ny: Double, nz: Double, rx: Double, ry: Double, rz: Double, gap: Double, dt: Double,
                material: ResourceLocation? = null, surface: WallTriangle? = null, hit: Vector3d? = null) {
        var at = CONTACTS + stops
        var furthest = gap
        for (i in CONTACTS until CONTACTS + stops) {
            val old = rows[i]
            if (old.n.dot(nx,ny,nz) > .995 && old.point.distanceSquared(rx,ry,rz) < .0025) {
                if (old.gap <= gap) return
                at = i
                break
            }
            if (stops == STOPS && old.gap > furthest) {
                at = i
                furthest = old.gap
            }
        }
        if (at == rows.size) return
        if (at == CONTACTS + stops) stops++
        val r = rows[at]
        r.n.set(nx,ny,nz)
        r.point.set(rx,ry,rz)
        r.gap = gap
        r.material = material
        r.surface = if (hit != null) surface else null
        if (hit != null) r.hit.set(hit)
        r.minimum = (RagdollHull.SKIN - gap) / dt
    }

    /** A corner hitting the seam of two triangles must not apply its impulse twice. */
    fun contact(nx: Double, ny: Double, nz: Double, rx: Double, ry: Double, rz: Double, minimum: Double, gap: Double,
                drive: Double = .0, blade: RagdollRotor? = null, impactTime: Double = .0, reserve: Boolean = false,
                material: ResourceLocation? = null, surface: WallTriangle? = null, hit: Vector3d? = null) {
        if (!minimum.isFinite() || !gap.isFinite() || !drive.isFinite()) return
        if (drive > .0 && minimum > .0) driven = true
        lever.set(ry*nz-rz*ny, rz*nx-rx*nz, rx*ny-ry*nx)
        var at = count
        for (i in 0 until count) {
            val other = rows[i]
            if (other.n.dot(nx,ny,nz) > .99999 && other.arm.distanceSquared(lever) < 1e-5) {
                if (other.minimum >= minimum) return
                at = i
                break
            }
        }
        // Prefer contacts reached first. Ranking on closing speed alone drops the
        // corners that first touch a curved wall when the box falls very fast.
        val incoming = -v.dot(nx,ny,nz) - w.dot(lever)
        val priority = when {
            incoming + minimum < .0 -> incoming + minimum - 2.0
            minimum >= .0 -> minimum
            else -> minimum / max(.001,incoming)
        }
        // Dense contacts with the floor or the edges of an iris must not evict
        // the only stopping plane. Reserve up to four approaching contacts in
        // each signed axis direction, leaving at least half the list unreserved.
        val direction = when {
            abs(nx) >= abs(ny) && abs(nx) >= abs(nz) -> if (nx < .0) 0 else 1
            abs(ny) >= abs(nz) -> if (ny < .0) 2 else 3
            else -> if (nz < .0) 4 else 5
        }
        if (at == CONTACTS && !reserve) {
            var weakest = if (directions[direction] < 4 && incoming+minimum > .0)
                Double.POSITIVE_INFINITY else priority
            for (i in 0 until CONTACTS) {
                val old = rows[i]
                if (old.priority >= weakest) continue
                if (old.direction != direction && directions[old.direction] <= 4 && old.priority >= -1.0) continue
                if (old.direction == direction && old.priority >= priority) continue
                at = i
                weakest = old.priority
            }
            if (at == CONTACTS) return
        }
        val row = rows[at]
        if (at < count) directions[row.direction]--
        row.direction = direction
        directions[direction]++
        row.n.set(nx,ny,nz)
        row.point.set(rx,ry,rz)
        row.gap = gap
        row.material = material
        row.wet = false
        row.surface = if (hit != null) surface else null
        if (hit != null) row.hit.set(hit)
        row.friction = .0
        row.arm.set(lever)
        tensor.transform(lever,row.angular)
        row.priority = priority
        row.minimum = minimum
        row.speed = minimum
        row.drive = drive
        row.advance = 1.0
        row.blade = blade
        row.impactTime = impactTime
        row.push = .0
        if (at == count) count++
    }

    // A box has six velocity degrees of freedom. Only contacts on the boundary of
    // the admissible velocity region matter. Solve these together so extra triangles
    // on one side cannot bias a centred impact to the left or right.
    private val active = IntArray(8)
    private val matrix = Array(8) { DoubleArray(9) }
    private val attempt = DoubleArray(8)

    private fun response(a: Row, b: Row) = inverseMass*a.n.dot(b.n) + a.arm.dot(b.angular)

    /** Solve the active normal constraints, with a tiny diagonal for coplanar rows. */
    private fun fit(size: Int): Boolean {
        for (i in 0 until size) {
            val row = rows[active[i]]
            val line = matrix[i]
            for (j in 0 until size) line[j] = response(row,rows[active[j]])
            line[i] *= 1.0 + 1e-9
            line[size] = row.speed - v.dot(row.n) - w.dot(row.arm)
            for (j in 0 until i) {
                val other = matrix[j]
                val f = line[j]/other[j]
                for (k in j+1..size) line[k] -= f*other[k]
            }
            if (line[i] <= .0 || !line[i].isFinite()) return false
        }
        for (i in size-1 downTo 0) {
            val line = matrix[i]
            var b = line[size]
            for (j in i+1 until size) b -= line[j]*attempt[j]
            attempt[i] = b/line[i]
        }
        return true
    }

    // A driven bevel can pin a wrist against the pipe wall. Enforcing both
    // advancing stops at full speed can require arbitrarily large opposing
    // impulses, even when their vector sum (the net impulse) looks harmless.
    var speedLimit = CompatRules.MOTOR_LIMIT

    fun solve(): Boolean {
        if (count == 0) return false
        // Compact the spare slots into the prefix. The write cursor can
        // never overtake the current support.
        for (i in CONTACTS until CONTACTS + stops) {
            val r = rows[i]
            contact(r.n.x,r.n.y,r.n.z,r.point.x,r.point.y,r.point.z,r.minimum,r.gap,reserve=true,
                material=r.material,surface=r.surface,hit=r.hit)
            if (i >= count) r.surface = null
        }
        stops = 0
        return project() && budget(1.0,false)
    }

    /**
     * Mark only loaded, wetted inner faces. Weight the response by normal
     * load instead of counting triangles so a seam cannot add a second push.
     * v is the centre velocity relative to the carrier, in the part frame.
     * Return a slide-space delta; Sable still resolves the normal and joints.
     */
    fun current(pose: PartPose, dt: Double, response: Double, maxAcceleration: Double): Vec3 {
        var total = .0
        var dx = .0
        var dy = .0
        var dz = .0
        for (i in 0 until resolved) {
            val row = point(i)
            val face = row.surface ?: continue
            if (row.push <= 1e-9) continue
            total += row.push
            val sample = face.water?.sample(face,row.hit) ?: continue
            row.wet = true
            if (response <= .0) continue
            val axis = sample.tangent
            val axial = pose.local(axis).dot(v)
            val delta = row.push * CompatRules.wetDelta(sample.signedSpeed,axial,1.0,response,dt,maxAcceleration)
            dx += axis.x * delta
            dy += axis.y * delta
            dz += axis.z * delta
        }
        return if (total <= .0 || dx == .0 && dy == .0 && dz == .0) Vec3.ZERO
            else Vec3(dx/total,dy/total,dz/total)
    }

    private val slip = Vector3d()
    private val angularResponse = Vector3d()
    private val after = Vector3d()
    private val spinAfter = Vector3d()

    /**
     * Resolve friction only after all shared spindle limits have been fitted.
     * Work in the body's axes relative to the carrier. The contact velocity
     * includes rotation, so a rolling part does not brake at its centre.
     *
     * Each resolved wall point gets one tangent along the slip and a Coulomb
     * bound mu * Jn. The effective mass along it includes the moment arm.
     * Limit the impulse to stopping the relative slip in this substep and
     * update both velocities before fitting the next point. Coplanar facets
     * share the normal load already apportioned by the normal solver.
     */
    fun friction(coefficient: (ResourceLocation) -> Double) {
        var started = false
        for (i in 0 until resolved) {
            val row = point(i)
            val material = row.material ?: continue
            if (row.push <= 1e-9) continue
            val dry = coefficient(material)
            if (dry <= .0 || !dry.isFinite()) continue
            val mu = if (row.wet) CompatRules.wetFriction(dry) else dry
            if (!started) {
                after.set(v).fma(inverseMass,linear)
                tensor.transform(torque,spinAfter).add(w)
                started = true
            }
            spinAfter.cross(row.point,slip).add(after)
            slip.fma(-slip.dot(row.n),row.n)
            val speed = slip.length()
            if (speed < 1e-7 || !speed.isFinite()) continue
            slip.div(speed)
            row.point.cross(slip,lever)
            tensor.transform(lever,angularResponse)
            val inverse = inverseMass + angularResponse.dot(lever)
            if (inverse <= .0 || !inverse.isFinite()) continue
            val drag = minOf(mu*row.push,speed/inverse)
            if (drag < 1e-10 || !drag.isFinite()) continue
            row.tangentX = slip.x
            row.tangentY = slip.y
            row.tangentZ = slip.z
            row.friction = drag
            row.effectiveMass = 1.0/inverse

            // These sums are used only if native constraints are unavailable.
            linear.fma(-drag,slip)
            torque.fma(-drag,lever)
            after.fma(-drag*inverseMass,slip)
            spinAfter.fma(-drag,angularResponse)
        }
    }

    /** Only resolved motor contacts vote. A receding face, a hub or an unused
     * candidate cannot couple the motion of otherwise independent bodies. */
    fun offerStroke(): Boolean {
        var powered = false
        for (i in 0 until resolved) {
            val r = point(i)
            val rotor = r.blade ?: continue
            if (r.push <= 1e-8 || r.drive <= 1e-7) continue
            powered = true
            rotor.limitStroke(r.advance)
        }
        return powered
    }

    /** Resolve the same local points with the spindle's shorter stroke. The
     * active set may change, so recompute both the native limits and impulses. */
    fun matchStroke(): Boolean {
        for (i in 0 until resolved) {
            val r = point(i)
            val rotor = r.blade ?: continue
            if (r.drive <= 1e-7 || r.advance <= rotor.stroke) continue
            val upper = r.advance
            return retry(upper,true) && budget(upper,true)
        }
        return resolved > 0
    }

    private fun budget(upper: Double, shared: Boolean): Boolean {
        if (withinBudget()) return true
        // Keep the full sweep and the free travel of every approaching corner.
        // Yield motor travel and overlap correction. At zero advance the body can
        // still hit the wall or spin freely, with no added penetration bias.
        var lo = .0
        var hi = upper
        repeat(8) {
            val mid = (lo + hi) * .5
            if (!retry(mid,shared) || withinBudget()) lo = mid else hi = mid
        }
        return retry(lo,shared)
    }

    // A head-on stop at speed L transfers at most mass * (L + incoming)
    // impulse. Share its work budget over every powered point of this part.
    private fun withinBudget(): Boolean {
        if (resolved < 2) return true
        var work = .0
        var incoming = .0
        for (i in 0 until resolved) {
            val r = point(i)
            if (r.minimum <= .0) continue
            work += r.minimum * r.push
            incoming = max(incoming, -v.dot(r.n) - w.dot(r.arm))
        }
        val limit = minOf(speedLimit,CompatRules.MOTOR_LIMIT)
        return work * inverseMass <= limit * (limit + incoming)
    }

    private fun retry(advance: Double, shared: Boolean): Boolean {
        for (i in 0 until count) {
            val row = rows[i]
            row.push = .0
            val rotor = if (shared && row.drive > 1e-7) row.blade else null
            row.advance = if (rotor == null) advance else minOf(advance,rotor.stroke)
            row.speed = row.limit(row.minimum,1.0)
        }
        linear.zero()
        torque.zero()
        resolved = 0
        return project()
    }

    /** Add the most obstructed contact. If an existing point would have to pull
     * the part, move as far as zero impulse there, release that point and refit. */
    private fun project(): Boolean {
        var size = 0
        for (pass in 0 until 24) {
            var add = -1
            var worst = 1e-7
            for (i in 0 until count) {
                val row = rows[i]
                if (row.push > .0) continue
                var residual = row.speed - v.dot(row.n) - w.dot(row.arm)
                for (j in 0 until size) {
                    val other = rows[active[j]]
                    residual -= response(row,other)*other.push
                }
                if (residual > worst) {
                    add = i
                    worst = residual
                }
            }
            if (add < 0 || size == active.size) break
            active[size++] = add
            while (size > 0) {
                if (!fit(size)) return false
                var drop = -1
                var fraction = 1.0
                for (i in 0 until size) if (attempt[i] <= .0) {
                    val current = rows[active[i]].push
                    val f = if (current == .0) .0 else current/(current-attempt[i])
                    if (f <= fraction) {
                        fraction = f
                        drop = i
                    }
                }
                for (i in 0 until size) {
                    val row = rows[active[i]]
                    row.push += fraction*(attempt[i]-row.push)
                }
                if (drop < 0) break
                rows[active[drop]].push = .0
                active[drop] = active[--size]
            }
        }
        for (i in 0 until size) {
            val row = rows[active[i]]
            linear.fma(row.push,row.n)
            torque.fma(row.push,row.arm)
        }
        if (!linear.isFinite || !torque.isFinite || linear.lengthSquared() + torque.lengthSquared() <= 1e-18)
            return false
        resolved = size
        return true
    }
}
