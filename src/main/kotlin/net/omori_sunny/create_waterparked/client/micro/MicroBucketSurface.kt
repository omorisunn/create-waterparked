package net.omori_sunny.create_waterparked.client.micro

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.parkwork.BucketSheet
import net.omori_sunny.create_waterparked.client.parkwork.BucketSheet.Row
import net.omori_sunny.create_waterparked.content.micro.BucketPhase
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import kotlin.math.*

/** Intersect the drum with a horizontal world plane. X is the pivot axis, so a YZ section suffices. */
object MicroBucketSurface {
    data class End(val y: Double, val z: Double)
    private val cavity = arrayOf(End(4.28,4.28),End(12.72,4.28),End(12.72,11.72),End(4.28,11.72))

    fun chord(degrees: Double, fraction: Double): Pair<End,End>? {
        if (fraction <= 0) return null
        val theta = Math.toRadians(degrees)
        val cos = cos(theta); val sin = sin(theta)
        val heights = DoubleArray(cavity.size) { i -> cavity[i].y*cos-cavity[i].z*sin }
        // Clipping the rectangle by one plane adds at most one vertex. Reuse
        // the same YZ pairs for all trial levels and the final two crossings.
        val yz = DoubleArray(2*(cavity.size+1))
        fun clip(h: Double, includeBottom: Boolean): Int {
            var n = 0
            for (i in cavity.indices) {
                val j = if (i == cavity.lastIndex) 0 else i+1
                val a = cavity[i]; val b = cavity[j]
                val ha = heights[i]; val hb = heights[j]
                if (includeBottom && ha < h) {
                    yz[n++] = a.y
                    yz[n++] = a.z
                }
                if ((ha < h) != (hb < h)) {
                    val t = (h-ha)/(hb-ha)
                    yz[n++] = a.y+(b.y-a.y)*t
                    yz[n++] = a.z+(b.z-a.z)*t
                }
            }
            return n
        }
        var lo = heights.min()
        var hi = heights.max()
        val target = 8.44*7.44*fraction.coerceAtMost(.9999)
        repeat(16) {
            val h = (lo+hi)/2
            val n = clip(h,true)
            var twiceArea = .0
            for (i in 0 until n step 2) {
                val j = if (i+2 == n) 0 else i+2
                twiceArea += yz[i]*yz[j+1]-yz[j]*yz[i+1]
            }
            if (abs(twiceArea)/2 < target) lo = h else hi = h
        }
        if (clip((lo+hi)/2,false) != 4) return null
        return End(yz[0],yz[1]) to End(yz[2],yz[3])
    }
}

/** Both the rotating drum and the packet's clipped path are sampled in host-relative microcells. */
internal object MicroBucketSheet {
    fun flow(v: Visual) = v.pathFluid?.takeIf {
        v.paid && v.path.size >= 2 && (v.phase == BucketPhase.DUMP || v.phase == BucketPhase.RETURN)
    }

    fun draw(slot: Int, face: MicroFace, angle: Double, fill: Double, path: List<MicroPoint>, time: Double,
             sink: BucketSheet.Sink) {
        val center = Vec3(slot%3+.5,slot/9+.5,slot/3%3+.5)
        val forward = Vec3(face.dx.toDouble(),0.0,face.dz.toDouble())
        val sheet = BucketSheet(Vec3(-forward.z,0.0,forward.x),1,sink)
        val theta = Math.toRadians(angle); val s = sin(theta); val c = cos(theta)
        fun row(y: Double,z: Double,width: Double): Row {
            val reach = -((y-8)*s+(z-8)*c)/16
            return Row(center.add(forward.x*reach,((y-8)*c-(z-8)*s)/16,forward.z*reach),width)
        }
        val surface = MicroBucketSurface.chord(angle,fill)?.let { (a,b) ->
            val p = row(a.y,a.z,7.94); val q = row(b.y,b.z,7.94)
            if (p.center.dot(forward) < q.center.dot(forward)) p to q else q to p
        }
        val stop = if (path.size >= 2) path.last().let { Vec3(it.x,it.y,it.z) } else null
        // A collision in the very first cell can be above the low rim. Exit higher on the
        // actual mouth plane in that case; never pull the clipped endpoint down to the rim.
        val z = if (stop != null && s < -1e-6)
            (8+(4.75*c-(stop.y-center.y)*16)/s).coerceIn(3.25,11.75) else 3.25
        val lip = row(12.75,z,8.0)
        val inner = row(12.72,maxOf(4.28,z+1),7.94)
        if (stop == null) return sheet.inlet(surface,inner,lip,time,0)
        // During RETURN the rim can overtake a point-blank hit. Clip the film itself.
        if (stop.dot(forward) <= lip.center.dot(forward)) return sheet.inlet(surface,inner,Row(stop,8.0),time,1)
        if (z < 4.25) {
            // First clear the inside wall, then pass above the wood, which spans Z=3.25..4.25.
            val over = 12.75+BucketSheet.RIM_CLEARANCE
            sheet.inlet(surface,inner,lip,time,1,row(over,4.28,7.94),row(over,minOf(4.25,z+.1),8.0))
        } else sheet.inlet(surface,inner,lip,time,1)

        // The tracer starts its horizontal run inside the drum, above the tipped lip. Rejoin
        // the descending leg at lip height, retaining the traced throw and every lower point.
        var from = lip
        for (i in path.indices) {
            val p = path[i]
            val point = if (i == path.lastIndex) stop else Vec3(p.x,minOf(p.y,lip.center.y),p.z)
            if (point.dot(forward) < lip.center.dot(forward)) continue
            val to = Row(point,8.0)
            sheet.connect(from,to)
            from = to
        }
    }
}
