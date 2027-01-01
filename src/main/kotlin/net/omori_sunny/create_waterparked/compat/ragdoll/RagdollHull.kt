package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3d
import org.joml.Matrix3dc
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Frame of a part's centre of mass and its three axes in slide space. */
internal class PartPose(val p: Vec3, val x: Vec3, val y: Vec3, val z: Vec3) {
    fun local(v: Vec3) = Vec3(v.dot(x), v.dot(y), v.dot(z))
    fun vector(v: Vec3) = Vec3(
        x.x*v.x + y.x*v.y + z.x*v.z,
        x.y*v.x + y.y*v.y + z.y*v.z,
        x.z*v.x + y.z*v.y + z.z*v.z
    )

    fun bounds(local: AABB): AABB {
        val c = p.add(vector(local.center))
        fun extent(a: Double, b: Double, d: Double) =
            .5 * (abs(a)*local.xsize + abs(b)*local.ysize + abs(d)*local.zsize)
        val dx = extent(x.x,y.x,z.x)
        val dy = extent(x.y,y.y,z.y)
        val dz = extent(x.z,y.z,z.z)
        return AABB(c.x-dx,c.y-dy,c.z-dz,c.x+dx,c.y+dy,c.z+dz)
    }

    /** Velocity and spin are relative to the carrier, expressed in the part's initial frame. */
    fun advance(v: Vec3, spin: Vec3, t: Double): PartPose {
        val center = p.add(vector(v).scale(t))
        val speed = spin.length()
        if (speed < 1e-8) return PartPose(center,x,y,z)
        val k = vector(spin).scale(1.0 / speed)
        val c = cos(speed*t)
        val s = sin(speed*t)
        fun turn(a: Vec3) = a.scale(c).add(k.cross(a).scale(s)).add(k.scale(k.dot(a)*(1-c)))
        return PartPose(center,turn(x),turn(y),turn(z))
    }
}

internal fun Vec3.dot(v: Vector3d) = x*v.x + y*v.y + z*v.z
private fun distance(p: Vector3d, a: Vec3, n: Vec3) = (p.x-a.x)*n.x + (p.y-a.y)*n.y + (p.z-a.z)*n.z

/** Scratch space owned by just one hull. Re-evaluate the rigid transform
 * from the original basis at each sample so rotation never accumulates. */
internal class SweepPose {
    val p = Vector3d()
    val x = Vector3d()
    val y = Vector3d()
    val z = Vector3d()
    private val linear = Vector3d()
    private val axis = Vector3d()
    private var speed = .0

    fun begin(a: PartPose, v: Vec3, spin: Vec3) {
        fun set(dst: Vector3d, vector: Vec3, s: Double) {
            dst.set((a.x.x*vector.x + a.y.x*vector.y + a.z.x*vector.z)*s,
                    (a.x.y*vector.x + a.y.y*vector.y + a.z.y*vector.z)*s,
                    (a.x.z*vector.x + a.y.z*vector.y + a.z.z*vector.z)*s)
        }
        set(linear,v,1.0)
        speed = spin.length()
        if (speed >= 1e-8) set(axis,spin,1.0/speed)
    }

    fun copy(a: PartPose) {
        p.set(a.p.x,a.p.y,a.p.z)
        x.set(a.x.x,a.x.y,a.x.z)
        y.set(a.y.x,a.y.y,a.y.z)
        z.set(a.z.x,a.z.y,a.z.z)
    }

    fun snapshot(): PartPose {
        fun vec(v: Vector3d) = Vec3(v.x,v.y,v.z)
        return PartPose(vec(p),vec(x),vec(y),vec(z))
    }

    fun advance(a: PartPose, t: Double) {
        if (t == .0 || speed < 1e-8) copy(a)
        if (t == .0) return
        p.set(a.p.x + linear.x*t,a.p.y + linear.y*t,a.p.z + linear.z*t)
        if (speed < 1e-8) return
        val c = cos(speed*t)
        val s = sin(speed*t)
        val k = axis
        fun turn(v: Vec3, out: Vector3d) {
            val d = v.dot(k)*(1-c)
            out.set(v.x*c + (k.y*v.z-k.z*v.y)*s + k.x*d,
                    v.y*c + (k.z*v.x-k.x*v.z)*s + k.y*d,
                    v.z*c + (k.x*v.y-k.y*v.x)*s + k.z*d)
        }
        turn(a.x,x)
        turn(a.y,y)
        turn(a.z,z)
    }
}

/** One side of the triangle prism, expressed in the advancing part's
 * local axes. Reuse the plane across the three incident box faces. */
private class ClipPlane {
    var x = .0
    var y = .0
    var z = .0
    var base = .0
    var inside = false

    fun overlaps(pose: SweepPose, corner: Vec3, n: Vec3, box: AABB): Boolean {
        x = n.dot(pose.x)
        y = n.dot(pose.y)
        z = n.dot(pose.z)
        base = distance(pose.p,corner,n) + 1e-9
        // A generated clip vertex can be just beyond an original edge
        // by a rounding unit. Keep clipping in the near-coplanar case.
        val hi = base + x*(if (x > .0) box.maxX else box.minX) +
            y*(if (y > .0) box.maxY else box.minY) + z*(if (z > .0) box.maxZ else box.minZ)
        if (hi < -1e-10) return false
        val lo = base + x*(if (x > .0) box.minX else box.maxX) +
            y*(if (y > .0) box.minY else box.maxY) + z*(if (z > .0) box.minZ else box.maxZ)
        inside = lo > 1e-10
        return true
    }
}

/** Clip an incident box face against the three sides of a finite wall patch.
 * Coordinates stay in the part frame throughout clipping so every vertex retains
 * its exact lever arm, including contacts along an edge or inside a broad face. */
private class Polygon {
    private var src = DoubleArray(24)
    private var dst = DoubleArray(24)
    var size = 0
        private set

    fun quad(a: Int, b: Int, c: Int, d: Int, box: AABB) {
        size = 0
        corner(a,box)
        corner(b,box)
        corner(c,box)
        corner(d,box)
    }

    private fun corner(mask: Int, box: AABB) {
        src[size++] = if (mask and 1 == 0) box.minX else box.maxX
        src[size++] = if (mask and 2 == 0) box.minY else box.maxY
        src[size++] = if (mask and 4 == 0) box.minZ else box.maxZ
    }

    fun clip(plane: ClipPlane) {
        if (size == 0 || plane.inside) return
        val x = plane.x
        val y = plane.y
        val z = plane.z
        val base = plane.base
        var used = 0
        var i = size - 3
        var prev = base + src[i]*x + src[i+1]*y + src[i+2]*z
        var j = 0
        while (j < size) {
            val next = base + src[j]*x + src[j+1]*y + src[j+2]*z
            if ((prev < .0) != (next < .0)) {
                val t = prev / (prev-next)
                for (k in 0..2) dst[used++] = src[i+k] + t*(src[j+k]-src[i+k])
            }
            if (next >= .0) {
                dst[used++] = src[j]
                dst[used++] = src[j+1]
                dst[used++] = src[j+2]
            }
            i = j
            j += 3
            prev = next
        }
        size = used
        val old = src
        src = dst
        dst = old
    }

    operator fun get(i: Int) = src[i]
}

private fun distance(p: Vec3, a: Vec3, n: Vec3) = (p.x-a.x)*n.x + (p.y-a.y)*n.y + (p.z-a.z)*n.z

/** A single solve covers all the native collision boxes of just one Sable part. */
internal class RagdollHull {
    private val candidates = ArrayList<WallTriangle>(96)
    private val clipped = Polygon()
    private val ab = ClipPlane()
    private val bc = ClipPlane()
    private val ca = ClipPlane()
    private val pose = SweepPose()
    private val waterPoint = Vector3d()
    val impulse = RagdollImpulse()
    lateinit var start: PartPose
        private set
    private var dt = .0
    private var velocity = Vec3.ZERO
    private var spin = Vec3.ZERO

    fun begin(pose: PartPose, velocity: Vec3, spin: Vec3, step: Double, invMass: Double, invTensor: Matrix3dc): Boolean {
        if (!step.isFinite() || step <= .0 || step > CompatRules.DT || !pose.p.lengthSqr().isFinite() ||
            !impulse.begin(velocity, spin, invMass, invTensor)) return false
        this.start = pose
        this.dt = step
        this.velocity = velocity
        this.spin = spin
        this.pose.begin(pose,velocity,spin)
        return true
    }

    fun sweep(wall: RagdollWall, box: AABB, doors: List<RagdollDoor> = emptyList(),
              rotors: List<RagdollRotor> = emptyList()) {
        // Both translations and rotations count towards the swept distance of the
        // furthest corner. A spinning hand may hit the rim with a stationary centre.
        val x = maxOf(abs(box.minX), abs(box.maxX))
        val y = maxOf(abs(box.minY), abs(box.maxY))
        val z = maxOf(abs(box.minZ), abs(box.maxZ))
        val radius = sqrt(x*x + y*y + z*z)
        val speed = velocity.length()
        val travel = (speed + spin.length()*radius) * dt
        if (!travel.isFinite() || !radius.isFinite()) return
        // Enclose every orientation by the corner radius. For small turns the
        // starting extent plus the longest corner arc gives a tighter bound.
        // Build one candidate list for the whole sweep, preserving face order.
        val half = start.vector(velocity).scale(.5*dt)
        val mid = start.p.add(half)
        val turn = spin.length()*radius*dt
        fun width(a: Double, b: Double, c: Double, delta: Double) =
            minOf(radius, abs(a)*x+abs(b)*y+abs(c)*z+turn) + abs(delta) + SKIN + 1e-8
        val bx = width(start.x.x,start.y.x,start.z.x,half.x)
        val by = width(start.x.y,start.y.y,start.z.y,half.y)
        val bz = width(start.x.z,start.y.z,start.z.z,half.z)
        candidates.clear()
        wall.nearby(mid,bx,by,bz,candidates)
        for (i in doors.indices) doors[i].nearby(mid,bx,by,bz,candidates)
        for (i in rotors.indices) {
            val rotor = rotors[i]
            rotor.support.nearby(mid,bx,by,bz,candidates)
            sweepRotor(rotor,box,x,y,z,radius,travel,mid,half.length())
        }
        // A motor can reverse a part's motion within this step. Reserve the
        // nearby finite wall stops reachable after that impulse, even when
        // none lie inside the initial velocity sweep.
        if (impulse.driven) {
            val stroke = dt * minOf(motorSpeedLimit,CompatRules.MOTOR_LIMIT)
            val bound = radius + stroke + SKIN
            moving.clear()
            wall.nearby(start.p,bound,bound,bound,moving)
            for (i in rotors.indices) rotors[i].support.nearby(start.p,bound,bound,bound,moving)
            if (moving.isNotEmpty()) {
                pose.advance(start,.0)
                for (i in moving.indices) test(moving[i],pose,box,time=.0,stroke=stroke)
            }
        }
        val visible = facing(box,half,turn)
        if (visible == 0) return
        val stride = minOf(box.xsize, box.ysize, box.zsize).coerceIn(.04,.16)*.5
        val samples = ceil(travel/stride).toInt().coerceIn(1,64)
        for (tick in 0..samples) {
            val time = dt*tick/samples
            pose.advance(start,time)
            val dx = abs(pose.x.x)*x + abs(pose.y.x)*y + abs(pose.z.x)*z + SKIN
            val dy = abs(pose.x.y)*x + abs(pose.y.y)*y + abs(pose.z.y)*z + SKIN
            val dz = abs(pose.x.z)*x + abs(pose.y.z)*y + abs(pose.z.z)*z + SKIN
            for (i in 0 until visible) {
                val face = candidates[i]
                if (face.near(pose.p.x,pose.p.y,pose.p.z,dx,dy,dz)) test(face,pose,box,time=time)
            }
        }
    }

    /** Pack only reachable static faces in their original order. Every
     * sample uses the initial side of a triangle to reject its reverse.
     * Rotation can advance a corner by at most its own arc length. */
    private fun facing(box: AABB, half: Vec3, turn: Double): Int {
        var used = 0
        for (i in candidates.indices) {
            val f = candidates[i]
            val n = f.normal
            val gap = distance(start.p,f.a,n)
            if (gap < -SKIN) continue
            val x = n.dot(start.x)
            val y = n.dot(start.y)
            val z = n.dot(start.z)
            val depth = gap + x*(if (x > .0) box.minX else box.maxX) +
                y*(if (y > .0) box.minY else box.maxY) + z*(if (z > .0) box.minZ else box.maxZ)
            if (depth + minOf(.0, 2*n.dot(half)) > SKIN + turn + 1e-8) continue
            if (i != used) candidates[used] = f
            used++
        }
        return used
    }

    private val moving = ArrayList<WallTriangle>()
    var motorSpeedLimit: Double
        get() = impulse.speedLimit
        set(value) { impulse.speedLimit = value }

    /** A moving-plane gap is an allowance for the constraint, not the world
     * location of the strike. Follow the actual corner to the time of contact. */
    fun impact(row: RagdollImpulse.Row): Vec3 {
        val p = row.point
        val n = row.n
        val t = row.impactTime
        val part = if (t == .0) start else start.advance(velocity,spin,t)
        val offset = if (t == .0) row.gap else SKIN
        return part.p.add(part.vector(Vec3(p.x,p.y,p.z)))
            .subtract(start.vector(Vec3(n.x,n.y,n.z)).scale(offset))
    }

    private var depth = .0
    private var normal = Vec3.ZERO
    private var measured = Vec3.ZERO
    private val fixedRotation = Matrix3d().zero()

    /** The skeleton may move a corner farther than its unconnected velocity
     * predicted. Project the deepest residual onto an actual finite face.
     * The pre-step centre chooses the side even if the part crossed the wall. */
    val overlap: Double get() = depth
    val contactNormal: Vec3 get() = normal

    fun beginSeparation(now: PartPose? = null) {
        impulse.begin(Vec3.ZERO,Vec3.ZERO,1.0,fixedRotation)
        depth = SKIN
        normal = Vec3.ZERO
        if (now != null) position(now,Vec3.ZERO)
    }

    fun position(now: PartPose, offset: Vec3) {
        pose.copy(now)
        measured = if (offset === Vec3.ZERO) now.p else now.p.add(offset)
        pose.p.set(measured.x,measured.y,measured.z)
    }

    fun separate(wall: RagdollWall, from: PartPose, box: AABB, motion: Double) {
        if (!motion.isFinite() || motion > CompatRules.STEP_LIMIT) return
        val x = maxOf(abs(box.minX),abs(box.maxX))
        val y = maxOf(abs(box.minY),abs(box.maxY))
        val z = maxOf(abs(box.minZ),abs(box.maxZ))
        // Cover the final box and every point on the centre's path. Expanding
        // the box by the full speed on all three axes also catches distant bends.
        val dx = maxOf(abs(measured.x-from.p.x),abs(pose.x.x)*x + abs(pose.y.x)*y + abs(pose.z.x)*z)
        val dy = maxOf(abs(measured.y-from.p.y),abs(pose.x.y)*x + abs(pose.y.y)*y + abs(pose.z.y)*z)
        val dz = maxOf(abs(measured.z-from.p.z),abs(pose.x.z)*x + abs(pose.y.z)*y + abs(pose.z.z)*z)
        candidates.clear()
        wall.nearby(measured,dx,dy,dz,candidates)
        for (i in candidates.indices) test(candidates[i],pose,box,from,correct=true)
    }

    /** A fast stroke may enter the solid side just before the last ring,
     * then finish clear of the rim. Only the finite patch can stop the centre.
     * Passing through its plane after leaving the lip is always free. */
    private fun crossed(face: WallTriangle, last: Vec3, was: Double, now: Double): Boolean {
        val t = was/(was-now)
        val x = last.x + t*(measured.x-last.x)
        val y = last.y + t*(measured.y-last.y)
        val z = last.z + t*(measured.z-last.z)
        fun inside(a: Vec3, side: Vec3) = (x-a.x)*side.x + (y-a.y)*side.y + (z-a.z)*side.z >= -1e-8
        return inside(face.a,face.ab) && inside(face.b,face.bc) && inside(face.c,face.ca)
    }

    private fun push(n: Vec3, separation: Double) {
        if (separation >= -SKIN) return
        impulse.contact(n.x,n.y,n.z,.0,.0,.0,SKIN-separation,separation)
        if (-separation > depth) {
            depth = -separation
            normal = n
        }
    }

    /** A launch correction may not move the assembled body through an
     * attachment. Test the full swept bound, including the fixed bracket. */
    fun blocked(bounds: AABB, doors: List<RagdollDoor>, rotors: List<RagdollRotor>): Boolean {
        if (doors.isEmpty() && rotors.isEmpty()) return false
        val p = bounds.center
        val x = bounds.xsize*.5
        val y = bounds.ysize*.5
        val z = bounds.zsize*.5
        for (i in doors.indices) if (doors[i].covers(p,x,y,z)) return true
        if (rotors.isEmpty()) return false
        val radius = sqrt(x*x+y*y+z*z)
        candidates.clear()
        for (i in rotors.indices) {
            val rotor = rotors[i]
            if (rotor.near(p,radius)) return true
            rotor.support.nearby(p,x,y,z,candidates)
            if (candidates.isNotEmpty()) return true
        }
        return false
    }

    // Use the minimum translation satisfying the clipped contacts together.
    // Picking one face of a faceted trough would slide a centred head sideways.
    fun correction(previous: Vec3 = Vec3.ZERO): Vec3 {
        if (normal === Vec3.ZERO) return Vec3.ZERO
        // In an acute bend, sliding along the last contact can resolve two
        // opposed faces. Do not drive back through the one we just cleared.
        val hold = normal.dot(previous) < .0
        if (hold) impulse.contact(previous.x,previous.y,previous.z,.0,.0,.0,.0,.0)
        if (impulse.solve()) {
            val d = impulse.linear
            // Nearly parallel opposing faces can demand an unbounded slide.
            val limit = if (hold) 9.0 else 2.0
            if (d.lengthSquared() <= limit*(depth+SKIN)*(depth+SKIN)) return Vec3(d.x,d.y,d.z)
        }
        return normal.scale(depth + SKIN)
    }

    private fun sweepRotor(rotor: RagdollRotor, box: AABB, x: Double, y: Double, z: Double,
                           radius: Double, travel: Double, mid: Vec3, half: Double) {
        val bound = radius + half + SKIN + 1e-8
        if (!rotor.near(mid, bound)) return
        pose.copy(start)
        rotor.toLocal(pose,.0)
        val reference = pose.snapshot()
        // At large radii the tip can travel further than any part of the rider.
        // Limit its contribution to the furthest point this box can actually reach.
        val radial = minOf(rotor.reach, sqrt(reference.p.x*reference.p.x+reference.p.y*reference.p.y) + radius + 2*half)
        val sweep = travel + abs(rotor.omega)*radial*dt
        val stride = minOf(box.xsize,box.ysize,box.zsize).coerceIn(.04,.16)*.5
        // At 256 RPM a rotating tip can sweep 80 blocks per tick in a fully
        // expanded tube. Keep the normal sub-box spacing even at the outer edge.
        val samples = ceil(sweep/stride).toInt().coerceIn(1,2048)
        val increment = sweep / samples
        var i = 0
        while (i <= samples) {
            val time = dt*i/samples
            if (i != 0) {
                pose.advance(start,time)
                rotor.toLocal(pose,time)
            }
            // The box cannot touch a spoke before its bounding sphere covers
            // this gap. Round towards the earlier sample and keep the endpoint.
            val gap = rotor.separation(pose.p) - radius - SKIN - 1e-8
            if (gap > .0) {
                if (gap > increment * (samples - i)) return
                i += maxOf(1,(gap / increment).toInt())
                continue
            }
            i++
            val dx = abs(pose.x.x)*x + abs(pose.y.x)*y + abs(pose.z.x)*z + SKIN
            val dy = abs(pose.x.y)*x + abs(pose.y.y)*y + abs(pose.z.y)*z + SKIN
            val dz = abs(pose.x.z)*x + abs(pose.y.z)*y + abs(pose.z.z)*z + SKIN
            moving.clear()
            rotor.hub.nearby(pose.p.x,pose.p.y,pose.p.z,dx,dy,dz,moving)
            val firstBlade = moving.size
            rotor.blades.nearby(pose.p.x,pose.p.y,pose.p.z,dx,dy,dz,moving)
            for (j in moving.indices)
                test(moving[j],pose,box,reference,rotor.omega,if (j >= firstBlade) rotor else null,time)
        }
    }

    private fun test(face: WallTriangle, pose: SweepPose, box: AABB, reference: PartPose = start,
                     omega: Double = .0, blade: RagdollRotor? = null, time: Double = .0, stroke: Double = .0, correct: Boolean = false) {
        val n = face.normal
        val origin = distance(reference.p,face.a,n)
        // Reject the reverse face of the shell. A body in the trough must not be
        // pressed outwards by the outer skin or caught by a cap on departure.
        if (origin < -SKIN) return
        val base = distance(pose.p,face.a,n)
        val x = n.dot(pose.x)
        val y = n.dot(pose.y)
        val z = n.dot(pose.z)
        val depth = base + x*(if (x > .0) box.minX else box.maxX) +
            y*(if (y > .0) box.minY else box.maxY) + z*(if (z > .0) box.minZ else box.maxZ)
        if (depth > SKIN + stroke) return
        if (correct) {
            if (base < -SKIN && origin >= .0 && crossed(face,reference.p,origin,base))
                push(n,base)
            // The part may already be beyond a nearby patch, e.g. beside the
            // outer lip of a tight bend. A prism alone extends behind the wall.
            val front = base + x*(if (x > .0) box.maxX else box.minX) +
                y*(if (y > .0) box.maxY else box.minY) + z*(if (z > .0) box.maxZ else box.minZ)
            if (front < .0) return
        }
        if (!ab.overlaps(pose,face.a,face.ab,box) || !bc.overlaps(pose,face.b,face.bc,box) ||
            !ca.overlaps(pose,face.c,face.ca,box)) return
        fun incident(axis: Int, offset: Int, u: Int, v: Int) {
            val side = if (offset == 0) 0 else axis
            clipped.quad(side,side+u,side+u+v,side+v,box)
            clipped.clip(ab)
            clipped.clip(bc)
            clipped.clip(ca)
            if (clipped.size == 0) return
            val nx = n.dot(reference.x)
            val ny = n.dot(reference.y)
            val nz = n.dot(reference.z)
            var i = 0
            while (i < clipped.size) {
                val rx = clipped[i++]
                val ry = clipped[i++]
                val rz = clipped[i++]
                val separation = base + x*rx + y*ry + z*rz
                if (separation > SKIN + stroke) continue
                if (correct) {
                    push(n,separation)
                    continue
                }
                val hit = if (face.water?.live == true)
                    waterPoint.set(pose.p).fma(rx,pose.x).fma(ry,pose.y).fma(rz,pose.z)
                else null
                if (stroke > .0) {
                    if (separation > SKIN) impulse.support(nx,ny,nz,rx,ry,rz,separation,dt,face.material,face,hit)
                    continue
                }
                val gap = origin + nx*rx + ny*ry + nz*rz
                // An edge can enter a finite face sideways later in the sweep. It
                // must not invent existing penetration on that face at time zero.
                if (time > .0 && gap < SKIN) continue
                // Allow free travel up to the point of impact. Only existing overlap
                // receives a small recovery speed. No restitution or prescribed spin.
                val minimum = if (gap >= SKIN) (SKIN-gap)/dt else minOf(1.5, .22*(SKIN-gap)/dt)
                if (omega == .0) {
                    val at = if (blade != null && time > .0 && gap > SKIN)
                        time * ((gap-SKIN)/(gap-separation)) else .0
                    impulse.contact(nx,ny,nz,rx,ry,rz,minimum,gap,blade=blade,impactTime=at,material=face.material,surface=face,hit=hit)
                } else {
                    rotating(pose,reference,n,rx,ry,rz,time,separation,minimum,omega,blade)
                }
            }
        }
        if (abs(x) > 1e-9) incident(1,if (x > .0) 0 else 1,2,4)
        if (abs(y) > 1e-9) incident(2,if (y > .0) 0 else 1,1,4)
        if (abs(z) > 1e-9) incident(4,if (z > .0) 0 else 1,1,2)
    }

    /** Linearize at the crossing. Using the initial spoke normal for a late
     * hit would send a hand radially inwards instead of along the tangent. */
    private fun rotating(pose: SweepPose, reference: PartPose, n: Vec3, rx: Double, ry: Double, rz: Double,
                         time: Double, separation: Double, minimum: Double, omega: Double, blade: RagdollRotor?) {
        val px = pose.p.x + rx*pose.x.x + ry*pose.y.x + rz*pose.z.x
        val py = pose.p.y + rx*pose.x.y + ry*pose.y.y + rz*pose.z.y
        val surface = omega * (px*n.y - py*n.x)
        // Use full motor motion for detection. Limit the velocity transferred
        // by a giant rotor before projecting onto the two faces of a bevel.
        val speed = abs(omega)*sqrt(px*px + py*py)
        val limit = minOf(motorSpeedLimit, CompatRules.MOTOR_LIMIT)
        val drive = if (speed > limit && surface > .0) surface * (limit/speed) else surface
        if (time == .0) {
            impulse.contact(n.dot(reference.x),n.dot(reference.y),n.dot(reference.z),
                rx,ry,rz,minimum + drive,separation,drive,blade)
            return
        }
        // Current corner velocity, in the part's initial frame. Rewind only
        // the overshoot of this sample, never an entire angular substep.
        val wx = spin.y*rz - spin.z*ry
        val wy = spin.z*rx - spin.x*rz
        val wz = spin.x*ry - spin.y*rx
        // The linear velocity stays in the original frame while the lever
        // rotates with the part. Only the angular term uses its advanced axes.
        val cosNow = cos(omega*time)
        val sinNow = sin(omega*time)
        fun component(v: Vec3) = v.x*(n.x*cosNow - n.y*sinNow) + v.y*(n.y*cosNow + n.x*sinNow) + v.z*n.z
        val linear = velocity.x*component(reference.x) + velocity.y*component(reference.y) +
            velocity.z*component(reference.z)
        val approach = surface - linear - (wx*n.dot(pose.x) + wy*n.dot(pose.y) + wz*n.dot(pose.z))
        if (approach <= 1e-9) return
        val at = (time - (SKIN-separation)/approach).coerceIn(.0,time)
        val c = cos(omega*at)
        val s = sin(omega*at)
        val ax = n.x*c - n.y*s
        val ay = n.x*s + n.y*c
        fun axis(v: Vec3) = v.x*ax + v.y*ay + v.z*n.z
        val nx = axis(reference.x)
        val ny = axis(reference.y)
        val nz = axis(reference.z)
        val closing = drive - ((velocity.x + wx)*nx + (velocity.y + wy)*ny + (velocity.z + wz)*nz)
        if (closing <= .0) return
        // The corner travels freely until the crossing. The stop advances
        // only for the remaining time, including on a native Sable joint.
        val allowance = closing * at
        impulse.contact(nx,ny,nz,rx,ry,rz,drive - allowance/dt,
            SKIN + allowance,drive,blade,at)
    }

    companion object {
        const val SKIN = .004
    }
}
