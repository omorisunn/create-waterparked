package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.radial
import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.sqrt

/** One-sided, finite wall patches. The three edge normals point into the triangle's prism. */
internal class WallTriangle(val a: Vec3, val b: Vec3, val c: Vec3, val normal: Vec3,
                            val material: ResourceLocation? = null, val water: RagdollWallFlow? = null) {
    val ab = normal.cross(b.subtract(a)).normalize()
    val bc = normal.cross(c.subtract(b)).normalize()
    val ca = normal.cross(a.subtract(c)).normalize()
    val x0 = minOf(a.x,b.x,c.x)
    val x1 = maxOf(a.x,b.x,c.x)
    val y0 = minOf(a.y,b.y,c.y)
    val y1 = maxOf(a.y,b.y,c.y)
    val z0 = minOf(a.z,b.z,c.z)
    val z1 = maxOf(a.z,b.z,c.z)

    fun near(p: Vec3, x: Double, y: Double, z: Double) = near(p.x,p.y,p.z,x,y,z)

    fun near(px: Double, py: Double, pz: Double, x: Double, y: Double, z: Double) =
        px >= x0 - x && px <= x1 + x && py >= y0 - y && py <= y1 + y && pz >= z0 - z && pz <= z1 + z
}

/** Adjacent cells share a small angular interval. Discard a whole interval before
 * testing individual triangles. Faces stay in construction order for the solver. */
internal class WallStrip(private val faces: Array<WallTriangle>) {
    private val bounds = DoubleArray(6*((faces.size + GROUP - 1)/GROUP))

    init {
        var offset = 0
        for (first in faces.indices step GROUP) {
            var x0 = Double.POSITIVE_INFINITY
            var y0 = Double.POSITIVE_INFINITY
            var z0 = Double.POSITIVE_INFINITY
            var x1 = Double.NEGATIVE_INFINITY
            var y1 = Double.NEGATIVE_INFINITY
            var z1 = Double.NEGATIVE_INFINITY
            for (i in first until minOf(first+GROUP,faces.size)) {
                val f = faces[i]
                x0 = minOf(x0,f.x0)
                x1 = maxOf(x1,f.x1)
                y0 = minOf(y0,f.y0)
                y1 = maxOf(y1,f.y1)
                z0 = minOf(z0,f.z0)
                z1 = maxOf(z1,f.z1)
            }
            bounds[offset++] = x0
            bounds[offset++] = x1
            bounds[offset++] = y0
            bounds[offset++] = y1
            bounds[offset++] = z0
            bounds[offset++] = z1
        }
    }

    fun nearby(p: Vec3, x: Double, y: Double, z: Double, out: ArrayList<WallTriangle>) =
        nearby(p.x,p.y,p.z,x,y,z,out)

    fun nearby(px: Double, py: Double, pz: Double, x: Double, y: Double, z: Double, out: ArrayList<WallTriangle>) {
        var first = 0
        for (i in bounds.indices step 6) {
            if (px >= bounds[i]-x && px <= bounds[i+1]+x &&
                py >= bounds[i+2]-y && py <= bounds[i+3]+y &&
                pz >= bounds[i+4]-z && pz <= bounds[i+5]+z) {
                for (j in first until minOf(first+GROUP,faces.size)) {
                    val f = faces[j]
                    if (f.near(px,py,pz,x,y,z)) out.add(f)
                }
            }
            first += GROUP
        }
    }

    private companion object {
        const val GROUP = 16
    }
}

/**
 * A limb on the inside of a bend can be very close to a strip many metres
 * away along the centreline. Index the actual volume of each pair of rings.
 * Group boxes reject distant sections. A slab along the starting tangent
 * still rejects most of a diagonal tube even at its maximum diameter.
 */
private class WallBounds(private val frames: List<Frame>, thickness: Double) {
    private val groups = DoubleArray(6 * ((frames.lastIndex + GROUP - 1) / GROUP))
    private val slabs = DoubleArray(2 * frames.lastIndex)

    init {
        // A ring projected onto any axis has half-width at most
        // outerRadius * hypot(lateral dot axis, up dot axis). Include both
        // endpoints, the outer shell, rims and caps; faces interpolate them.
        fun extent(r: Double, a: Double, b: Double) = r*sqrt(a*a + b*b)
        fun touch(i: Int, f: Frame, r: Double) {
            val a = frames[i]
            val t = a.tangent
            val d = f.center.subtract(a.center).dot(t)
            val w = extent(r,f.lateral.dot(t),f.up.dot(t)) + EPS
            slabs[2*i] = minOf(slabs[2*i],d-w)
            slabs[2*i+1] = maxOf(slabs[2*i+1],d+w)
        }
        fun include(g: Int, center: Double, width: Double) {
            groups[g] = minOf(groups[g],center-width-EPS)
            groups[g+1] = maxOf(groups[g+1],center+width+EPS)
        }
        for (g in groups.indices step 2) {
            groups[g] = Double.POSITIVE_INFINITY
            groups[g+1] = Double.NEGATIVE_INFINITY
        }
        for (j in frames.indices) {
            val f = frames[j]
            // Profile interpolation is in floats. Pad its maximum for rounding.
            val r = SlideAnchorLiftContract.outerRadius(f.radius.toDouble(),thickness,f.maxMultiplier.toDouble()) * 1.000001
            val x = extent(r,f.lateral.x,f.up.x)
            val y = extent(r,f.lateral.y,f.up.y)
            val z = extent(r,f.lateral.z,f.up.z)
            for (i in maxOf(0,j-1)..minOf(j,frames.lastIndex-1)) {
                touch(i,f,r)
                val g = i / GROUP * 6
                include(g,f.center.x,x)
                include(g+2,f.center.y,y)
                include(g+4,f.center.z,z)
            }
        }
    }

    inline fun visit(p: Vec3, x: Double, y: Double, z: Double, accept: (Int) -> Unit) {
        for (g in groups.indices step 6) {
            if (p.x < groups[g]-x || p.x > groups[g+1]+x ||
                p.y < groups[g+2]-y || p.y > groups[g+3]+y ||
                p.z < groups[g+4]-z || p.z > groups[g+5]+z) continue
            val first = g / 6 * GROUP
            for (i in first until minOf(first+GROUP,frames.lastIndex)) {
                val a = frames[i]
                val c = a.center
                val t = a.tangent
                val d = (p.x-c.x)*t.x + (p.y-c.y)*t.y + (p.z-c.z)*t.z
                val w = x*abs(t.x) + y*abs(t.y) + z*abs(t.z)
                if (d >= slabs[2*i]-w && d <= slabs[2*i+1]+w) accept(i)
            }
        }
    }

    private companion object {
        const val GROUP = 8
        const val EPS = 1e-7
    }
}

/**
 * Server geometry for one ride. Build only the strips actually reached by the bodies.
 * Keep sector boundaries even when they fall between profile samples. The upper cut of
 * an open trough has a narrow exposed rim, never a plane across the opening.
 */
internal class RagdollWall(val edge: FrozenEdge, val thickness: Double) {
    // Published fields are immutable but can change between substeps. A
    // cached mesh must never retain the previous pump state on a dry step.
    var field: SlideSurfaceField? = null
    private val strips = arrayOfNulls<WallStrip>(edge.frames.lastIndex)
    private val cuts = edge.placed.filter { it.endAngle > it.startAngle }
    private val closed = cuts.sumOf { (it.endAngle - it.startAngle).toDouble() } >= 359.999

    fun strip(i: Int): WallStrip = strips[i] ?: WallStrip(build(i)).also { strips[i] = it }
    private val bounds = if (cuts.any { it.sector.material == SectorMaterial.BLOCK })
        WallBounds(edge.frames,thickness) else null

    fun nearby(p: Vec3, x: Double, y: Double, z: Double, out: ArrayList<WallTriangle>) {
        bounds?.visit(p,x,y,z) { strip(it).nearby(p,x,y,z,out) }
    }

    private fun folds(t: Vec3, a: Vec3, b: Vec3, c: Vec3, d: Vec3): Boolean {
        fun back(p: Vec3, q: Vec3) = (q.x-p.x)*t.x + (q.y-p.y)*t.y + (q.z-p.z)*t.z < -1e-8
        return back(a,d) || back(b,c)
    }

    private fun build(i: Int): Array<WallTriangle> {
        val first = edge.frames[i]
        val last = edge.frames[i+1]
        val faces = ArrayList<WallTriangle>()
        var material: ResourceLocation? = null
        fun triangle(a: Vec3, b: Vec3, c: Vec3, hint: Vec3, water: RagdollWallFlow?) {
            val n = b.subtract(a).cross(c.subtract(a)).normalize()
            if (!n.lengthSqr().isFinite() || n.lengthSqr() < .99) return
            faces += if (n.dot(hint) >= .0) WallTriangle(a,b,c,n,material,water)
                     else WallTriangle(a,c,b,n.scale(-1.0),material,water)
        }
        fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, hint: Vec3, water: RagdollWallFlow? = null) {
            triangle(a,b,c,hint,water)
            triangle(a,c,d,hint,water)
        }
        fun Frame.at(deg: Double, extra: Double): Vec3 {
            val r = SlideAnchorLiftContract.outerRadius(radius.toDouble(), extra, wallMultiplier(deg.toFloat()).toDouble())
            return center.add(radial(Math.toRadians(deg)).scale(r))
        }
        fun solid(index: Int): Boolean {
            if (!closed && index !in cuts.indices) return false
            return cuts[index.mod(cuts.size)].sector.material == SectorMaterial.BLOCK
        }
        for ((index,cut) in cuts.withIndex()) {
            if (!solid(index)) continue
            material = cut.sector.blockId
            val start = cut.startAngle.toDouble()
            val end = cut.endAngle.toDouble()
            val cells = ceil((end - start) * SlideProfile.SAMPLES / 360.0).toInt().coerceIn(1, SlideProfile.SAMPLES)
            var a = first.at(start,.0)
            var d = last.at(start,.0)
            var ao = first.at(start,thickness)
            var outerD = last.at(start,thickness)
            if (!solid(index-1)) quad(a,d,outerD,ao,first.radial(Math.toRadians(start-90)))
            for (j in 1..cells) {
                val angle = start + (end - start) * j / cells
                val b = first.at(angle,.0)
                val c = last.at(angle,.0)
                val bo = first.at(angle,thickness)
                val co = last.at(angle,thickness)
                val radial = b.subtract(first.center)
                val from = start + (end-start)*(j-1)/cells
                quad(a,b,c,d,radial.scale(-1.0),
                    RagdollWallFlow(this,i,Math.toRadians(from),Math.toRadians(angle),b,d))
                quad(ao,bo,co,outerD,radial)
                // A tight bend can send the inner side backwards along the
                // tangent. At a join the two strips then leave the thickness
                // of the ring exposed from the opposite side. Cover just
                // that annular patch, never the open centre of the tube.
                if (i == 0) {
                    val t = first.tangent
                    if (edge.openStart) quad(a,b,bo,ao,t.scale(-1.0))
                    else if (folds(t,a,b,c,d)) quad(a,b,bo,ao,t)
                }
                if (i == strips.lastIndex) {
                    val t = last.tangent
                    if (edge.openEnd) quad(d,c,co,outerD,t)
                    else if (folds(t,a,b,c,d)) quad(d,c,co,outerD,t.scale(-1.0))
                }
                a = b
                d = c
                ao = bo
                outerD = co
            }
            if (!solid(index+1)) quad(a,d,outerD,ao,first.radial(Math.toRadians(end+90)))
        }
        return faces.toTypedArray()
    }
}
