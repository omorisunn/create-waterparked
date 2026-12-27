package net.omori_sunny.create_waterparked.client.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import kotlin.math.*

/** One unit is 16 model pixels, before the micro renderer's 1/3 scale. */
internal class BucketSheet(private val right: Vec3, private val count: Int, private val sink: Sink,
                           private val launch: Double = 1/.6) {
    fun interface Sink {
        fun emit(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double,v1: Double,u0: Double,u1: Double)
    }
    /** Preserve the geometry-only sink for static surfaces and mesh inspection. */
    fun interface TimedSink : Sink {
        fun timed(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double,v1: Double,u0: Double,u1: Double,t0: Double,t1: Double)
        override fun emit(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double,v1: Double,u0: Double,u1: Double) =
            timed(a,b,c,d,v0,v1,u0,u1,.0,.0)
    }
    data class Row(val center: Vec3, val widthPx: Double)
    private var phase = 0.0
    private var distance = 0.0
    private var seconds = 0.0

    private fun span(from: Row, to: Row, v0: Double, v1: Double, mask: Int, t0: Double = .0, t1: Double = .0) {
        fun Row.edge(u: Double): Vec3 {
            val offset = (u-.5)*widthPx/16
            return center.add(right.x*offset,0.0,right.z*offset)
        }
        var a = from.edge(0.0); var d = to.edge(0.0)
        for (i in 0 until count) {
            val u = (i+1.0)/count
            val b = from.edge(u); val c = to.edge(u)
            if (mask and (1 shl i) != 0) {
                val start=i.toDouble()/count
                if (sink is TimedSink) sink.timed(a,b,c,d,v0,v1,start,u,t0,t1)
                else sink.emit(a,b,c,d,v0,v1,start,u)
            }
            a = b; d = c
        }
    }

    /** Anchor V at the moving lip so the falling sheet doesn't jump when the fill changes. */
    fun inlet(surface: Pair<Row,Row>?, inner: Row, lip: Row, time: Double, mask: Int, vararg folds: Row) {
        if (mask == 0) {
            if (surface != null) span(surface.first,surface.second,0.0,1.0,-1)
            return
        }
        // The last debit has no stored surface. Only the film crossing the rim remains.
        val front = surface?.second ?: inner
        var length = surface?.first?.center?.distanceTo(front.center) ?: 0.0
        var from = front
        for (fold in folds) {
            length += from.center.distanceTo(fold.center)
            from = fold
        }
        length += from.center.distanceTo(lip.center)
        phase = ((-time/12).mod(1.0)-length).mod(1.0)
        distance = -length
        seconds = -length/launch
        if (surface != null) connect(surface.first,front)
        from = front
        for (fold in folds) {
            connect(from,fold,mask)
            from = fold
        }
        connect(from,lip,mask)
        distance = .0; seconds = .0
    }

    fun connect(from: Row, to: Row, mask: Int = -1, flightEnd: Double? = null) {
        val length = from.center.distanceTo(to.center)
        var start = from
        val initial = seconds
        var used = 0.0
        while (used < length-1e-10) {
            if (phase >= 1-1e-10) phase = 0.0
            val end = minOf(length,used+1-phase)
            val t = end/length
            val next = if (end == length) to else Row(from.center.lerp(to.center,t),from.widthPx+(to.widthPx-from.widthPx)*t)
            val v = phase+(end-used)
            // The UV wrap cuts a chord; do not reset transport at the cut. Micro paths carry
            // distances instead of flight times, so invert their acceleration from the lip.
            val time = when {
                flightEnd != null -> if (end==length) flightEnd else initial+(flightEnd-initial)*t
                distance < .0 -> minOf(.0,distance+end)/launch
                else -> WaterFlecks.microTime(distance+end)
            }
            span(start,next,phase,v,mask,seconds,time)
            seconds = time
            start = next; used = end; phase = v
        }
        distance += length
    }

    companion object {
        const val RIM_CLEARANCE = .03 // Model pixels above the wood, before rotation.

        fun parkwork(spec: WorkSpec, face: Direction, angle: Double, fill: Double, ends: IntArray, time: Double, sink: Sink) {
            val n = spec.size.span
            val count = spec.jets.size
            val jet = spec.jets[count/2]
            val sheet = BucketSheet(Vec3(-face.stepZ.toDouble(),0.0,face.stepX.toDouble()),count,sink,abs(jet.dz))
            val theta = Math.toRadians(angle); val s = sin(theta); val c = cos(theta)
            fun row(y: Double,z: Double,width: Double) = Row(
                Vec3(.5-z*face.stepX/16,(spec.pivot+y)/16,.5-z*face.stepZ/16),width)
            fun rotated(y: Double,z: Double,width: Double) = row(y*c-z*s,y*s+z*c,width)

            // Intersect the tilted cavity with the same horizontal plane as the resting water.
            val width = when (n) { 1 -> 5.9; 2 -> 17.9; else -> 33.9 }
            val r = 3*n-1.1; val low = -r+.1; val high = r+1.9
            val surface = if (fill <= 0) null else {
                val h = low*c+r*s+((high-low)*c-2*r*s)*fill.coerceIn(.002,.998)
                var front = Double.POSITIVE_INFINITY; var back = Double.NEGATIVE_INFINITY
                fun include(z: Double) { front = minOf(front,z); back = maxOf(back,z) }
                if (abs(s)>1e-6) for (y in listOf(low,high)) {
                    val z = (y*c-h)/s
                    if (z in -r..r) include(y*s+z*c)
                }
                if (c>1e-6) for (z in listOf(-r,r)) {
                    val y = (h+z*s)/c
                    if (y in low..high) include(y*s+z*c)
                }
                if (front < back) row(h,back,width) to row(h,front,width) else null
            }
            // Invert the -90° launch pose to recover the model's rim, including RETURN tick 0.
            val rimWidth = when (n) { 1 -> 8.0; 2 -> 20.0; else -> 36.0 }
            val lip = rotated(-jet.z,jet.y-spec.pivot,rimWidth)
            var mask = 0
            for (i in ends.indices) if (ends[i] != 0) mask = mask or (1 shl i)
            // Leave through the opening before widening across the solid top rail. The
            // launch line lies on the rail itself, so only the last edge touches the model.
            val over = -jet.z+RIM_CLEARANCE
            sheet.inlet(surface,rotated(high,-r,width),lip,time,mask,
                rotated(over,-r,width),rotated(over,jet.y-spec.pivot+.1,rimWidth))

            // Every collision and texture wrap cuts the *whole* live row. Never interpolate a
            // short lane to its neighbour's stop, or give it a different chord of the parabola.
            var from = lip
            var t = 0.0
            while (mask != 0) {
                var next = floor(t)+1
                for (i in ends.indices) if (mask and (1 shl i) != 0)
                    next = minOf(next,abs(ends[i])/ParkworkFlow.STEPS)
                val to = Row(ParkworkFlow.point(jet,next,face),jet.width*count)
                sheet.connect(from,to,mask,next/16)
                for (i in ends.indices) if (abs(ends[i])/ParkworkFlow.STEPS <= next) mask = mask and (1 shl i).inv()
                from = to; t = next
            }
        }
    }
}
