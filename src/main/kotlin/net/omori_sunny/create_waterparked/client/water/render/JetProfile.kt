package net.omori_sunny.create_waterparked.client.water.render

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.game.flow.api.JetExitInfo
import kotlin.math.sqrt

/** Reusable world-space output. Velocity is in blocks/second (carrier included), time in seconds. */
class JetSample {
    var x=.0; var y=.0; var z=.0
    var bx=.0; var by=.0; var bz=.0
    var nx=.0; var ny=.0; var nz=.0
    var vx=.0; var vy=.0; var vz=.0
    var width=.0; var time=.0
}

object JetProfile {
    /** across: 0..1 in N × travel order. along: 0..1 by cumulative flight distance.
     * The particle tick may be the first consumer of a new flight, before its first draw. */
    fun sample(exit: JetExitInfo, across: Double, along: Double, out: JetSample): Boolean {
        val curve = WaterFlowSimulation.record(exit.edge) ?: return false
        val index = curve.field.exits.indexOfFirst { it === exit }
        if (index < 0) return false // never substitute another revision, even at the same lip
        return LiquidMesh.jetSheet(curve,index)?.sample(across,along,out) == true
    }
}

internal interface JetVertex { val p: Vec3; val bottom: Vec3; val n: Vec3 }

/** Exact strip rows before the small animated ripple. Sampling interpolates the same four
 * corners as LiquidMesh.draw, without allocating vectors or retaining the full draw batch. */
internal class JetSheet(private val origin: Vec3) {
    private class Row(val distance: Double, val time: Double, val velocity: Vec3, val points: Array<out JetVertex>)
    private val rows = ArrayList<Row>()

    fun add(distance: Double, time: Double, velocity: Vec3, points: Array<out JetVertex>) {
        rows.add(Row(distance,time,velocity,points))
    }

    fun sample(across: Double, along: Double, out: JetSample): Boolean {
        if (rows.size < 2 || across !in .0..1.0 || along !in .0..1.0) return false
        val distance = rows.last().distance * along
        var lo = 0; var hi = rows.lastIndex
        while (hi-lo > 1) {
            val mid = (lo+hi) ushr 1
            if (rows[mid].distance <= distance) lo = mid else hi = mid
        }
        val a = rows[lo]; val b = rows[hi]
        val t = (distance-a.distance)/(b.distance-a.distance)
        val col = across*a.points.lastIndex
        val j = col.toInt().coerceAtMost(a.points.lastIndex-1)
        val s = col-j
        val p = a.points[j]; val q = b.points[j]; val r = a.points[j+1]; val z = b.points[j+1]
        fun mix(x: Double,y: Double) = x+(y-x)*t
        fun quad(w: Double,x: Double,y: Double,z: Double): Double {
            val left = mix(w,x)
            return left+(mix(y,z)-left)*s
        }
        val nx = quad(p.n.x,q.n.x,r.n.x,z.n.x)
        val ny = quad(p.n.y,q.n.y,r.n.y,z.n.y)
        val nz = quad(p.n.z,q.n.z,r.n.z,z.n.z)
        val length = sqrt(nx*nx+ny*ny+nz*nz)
        if (length < 1e-8) return false
        out.nx=nx/length; out.ny=ny/length; out.nz=nz/length
        out.x=origin.x+quad(p.p.x,q.p.x,r.p.x,z.p.x)
        out.y=origin.y+quad(p.p.y,q.p.y,r.p.y,z.p.y)
        out.z=origin.z+quad(p.p.z,q.p.z,r.p.z,z.p.z)
        out.bx=origin.x+quad(p.bottom.x,q.bottom.x,r.bottom.x,z.bottom.x)
        out.by=origin.y+quad(p.bottom.y,q.bottom.y,r.bottom.y,z.bottom.y)
        out.bz=origin.z+quad(p.bottom.z,q.bottom.z,r.bottom.z,z.bottom.z)
        out.vx=mix(a.velocity.x,b.velocity.x); out.vy=mix(a.velocity.y,b.velocity.y); out.vz=mix(a.velocity.z,b.velocity.z)
        out.time=mix(a.time,b.time)
        val l0=a.points.first().p; val l1=b.points.first().p
        val r0=a.points.last().p; val r1=b.points.last().p
        val dx=mix(r0.x-l0.x,r1.x-l1.x); val dy=mix(r0.y-l0.y,r1.y-l1.y); val dz=mix(r0.z-l0.z,r1.z-l1.z)
        out.width=sqrt(dx*dx+dy*dy+dz*dz)
        return true
    }

    companion object {
        /** Ease the top onto the descending centreline, without extending past a pool wall. */
        fun poolShift(p: Vec3, centerY: Double, remaining: Double, blend: Double): Double {
            val u = (1-remaining/blend).coerceIn(.0,1.0)
            return (centerY-p.y)*u*u*(3-2*u)
        }
    }
}
