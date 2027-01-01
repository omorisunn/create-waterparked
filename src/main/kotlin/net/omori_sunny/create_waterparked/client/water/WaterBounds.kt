package net.omori_sunny.create_waterparked.client.water

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.JetExitInfo
import net.omori_sunny.create_waterparked.game.flow.solver.sweptWallRadius
import net.omori_sunny.create_waterparked.client.water.render.JetVertex
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Accumulate the envelope once per publication, without creating an AABB for every point. */
internal object WaterBounds {
    private class Envelope {
        var x0 = Double.POSITIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var z0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        var z1 = Double.NEGATIVE_INFINITY

        fun add(p: Vec3) {
            x0 = min(x0,p.x); y0 = min(y0,p.y); z0 = min(z0,p.z)
            x1 = max(x1,p.x); y1 = max(y1,p.y); z1 = max(z1,p.z)
        }

        fun box(r: Double) = if (x0 > x1) null else AABB(x0-r,y0-r,z0-r,x1+r,y1+r,z1+r)
    }

    /** Mesh points are relative to the draw origin, including already-transformed
     * carrier jets. Include both skins and the full ripple excursion at every cut. */
    fun strip(origin: Vec3, points: List<JetVertex>, first: Int, end: Int): AABB? {
        if (!origin.x.isFinite() || !origin.y.isFinite() || !origin.z.isFinite()) return null
        val bounds = Envelope()
        var normal = 1.0
        for (i in first until end) {
            val v = points[i]
            bounds.add(v.p)
            normal = max(normal,maxOf(abs(v.n.x),abs(v.n.y),abs(v.n.z)))
        }
        val extent = max(maxOf(abs(bounds.x0),abs(bounds.y0),abs(bounds.z0)),
            maxOf(abs(bounds.x1),abs(bounds.y1),abs(bounds.z1)))
        // The wave is at most .04 blocks along an interpolated normal. Allow
        // additional slack for camera-relative float conversion at distant lips.
        val margin = .125*normal + 4.0*Math.ulp(extent.toFloat())
        if (!margin.isFinite()) return null
        return bounds.box(margin)?.move(origin)
    }

    fun tube(frames: List<Frame>): AABB? {
        val bounds = Envelope()
        var radius = 0.0
        var previous: Frame? = null
        var multiplier = 1f
        for (f in frames) {
            bounds.add(f.center)
            val next = f.maxMultiplier
            radius = if (previous == null) (f.radius*next).toDouble()
                else max(radius,sweptWallRadius(previous,f,multiplier,next))
            previous = f
            multiplier = next
        }
        return bounds.box(radius+.05)
    }

    fun jets(exits: List<JetExitInfo>): AABB? {
        if (exits.isEmpty()) return null
        val bounds = Envelope()
        for (exit in exits) for (point in exit.flight) bounds.add(point.position)
        return bounds.box(0.0)
    }

    fun overlaps(box: AABB, bounds: AABB, r: Double) = box.intersects(
        bounds.minX-r,bounds.minY-r,bounds.minZ-r,bounds.maxX+r,bounds.maxY+r,bounds.maxZ+r)

    fun overlaps(box: AABB, a: Vec3, b: Vec3, r: Double) = box.intersects(
        min(a.x,b.x)-r,min(a.y,b.y)-r,min(a.z,b.z)-r,max(a.x,b.x)+r,max(a.y,b.y)+r,max(a.z,b.z)+r)
}
