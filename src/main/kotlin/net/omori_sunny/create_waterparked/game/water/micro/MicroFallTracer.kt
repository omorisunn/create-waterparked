package net.omori_sunny.create_waterparked.game.water.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import kotlin.math.ceil
import kotlin.math.sqrt

/** Points are in global microcell units. A null trace means defer the entire transaction. */
class MicroFallTracer(private val nodes: Map<MicroCoord, MicroCell>, private val probe: Probe) {
    fun interface Probe {
        /** Null = unloaded, b = clear, otherwise first world collision. */
        fun clip(a: MicroPoint, b: MicroPoint): MicroPoint?
    }
    data class Trace(val path: List<MicroPoint>, val receiver: MicroCoord?, val upwardImpact: Boolean = false)

    companion object {
        // A fall into the void ends at the build limit. It is not waiting for a chunk to load.
        internal fun clipAtFloor(a: MicroPoint, b: MicroPoint, minBuildHeight: Int): MicroPoint? {
            val floor = 3.0 * minBuildHeight
            if (b.y >= floor) return null
            if (a.y <= floor) return a
            return a.lerp(b, (a.y - floor) / (a.y - b.y)).copy(y = floor)
        }
    }

    fun traceFall(origin: MicroCoord, src: MicroCell, head: Int): Trace? {
        val f = src.face
        val center = origin.center()
        val start = when (src.part) {
            SHOWERHEAD -> center.move(D,.25)
            FOUNTAIN_NOZZLE -> center.move(U,.25)
            FLUME -> center.move(D,.32).move(f,.48)
            FLUME_SPILLWAY -> center.move(D,.375).move(f,.5)
            TIPPING_BUCKET -> center.move(f,.28).move(D,.12)
            else -> center.move(D,.41)
        }
        val path = mutableListOf(start)
        val points = mutableListOf<MicroPoint>()
        val straightUp = src.part == FOUNTAIN_NOZZLE && f == U
        when (src.part) {
            FOUNTAIN_NOZZLE -> {
                val h = minOf(4,1+head/6)
                if (straightUp) points.add(start.move(U,h.toDouble())) else {
                    val steps = ceil(4 * sqrt(4.0+16*h*h)).toInt()
                    for (i in 1..steps) {
                        val t = i.toDouble()/steps
                        points.add(start.move(f,2*t).move(U,4*h*t*(1-t)))
                    }
                }
            }
            SHOWERHEAD -> if (src.slant) points.add(start.move(f,1.0).move(D,2.0))
            FLUME, TIPPING_BUCKET -> points.add(center.move(f,1.0).move(D,center.y-start.y))
            FLUME_SPILLWAY -> for (i in 1..16) {
                val t = i/16.0
                points.add(start.move(f,.5*t*(2-t)).move(D,.5*t*t))
            }
            else -> Unit
        }
        // The straight jet returns to the same nozzle, not through it to the supply below.
        // A null receiver debits this spray as loss in the solver, just like any other miss.
        if (!straightUp) points.add((points.lastOrNull() ?: start).move(D,if (src.part == FLUME_SPILLWAY) 11.5 else 12.0))
        for (p in points) {
            val a = path.last()
            val count = ceil(4*sqrt((a.x-p.x)*(a.x-p.x)+(a.y-p.y)*(a.y-p.y)+(a.z-p.z)*(a.z-p.z))).toInt()
            var previous = a
            for (j in 1..count) {
                val b = a.lerp(p,j.toDouble()/count)
                val c = b.cell()
                if (c != origin) {
                    val hit = probe.clip(previous,b) ?: return null
                    if (hit != b) return Trace(if (straightUp && hit == a) path else path + hit,null,upwardImpact=straightUp)
                    val target = nodes[c]
                    if (target != null) {
                        // The .25-cell substeps meet an overhead part exactly at its lower face.
                        if (straightUp) return Trace(path + b,c.takeIf { target.acceptsFall },upwardImpact=true)
                        // A locked bucket is a closed receiver, not a hole through which to lose water.
                        if (!target.acceptsFall && target.part != TIPPING_BUCKET) return Trace(path + previous,null)
                        val height = when (target.part) { FLUME -> .22; RETURN_DRAIN -> .43; else -> .72 }
                        return Trace(path + MicroPoint(b.x,minOf(b.y,c.y+height),b.z),c)
                    }
                }
                previous = b
            }
            path.add(p)
        }
        return Trace(path,null)
    }
}
