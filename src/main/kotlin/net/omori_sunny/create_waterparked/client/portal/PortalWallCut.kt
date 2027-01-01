package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.client.portal.PortalRim.Point
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalSection.Wall
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.TubePolygon
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.sin

/** Cross the same two triangles as the renderer, in the portal's own
 * coordinate system. This outline survives both directions of a link,
 * plot motion and evictions from the renderer's small paired-rim cache. */
internal object PortalWallCut {
    private class Outline(val sides: Int, val sectors: WaterslideSectorConfig?, val points: List<Point>?)
    private val cache = WeakHashMap<Wall,Outline>()

    fun points(wall: Wall, layout: WaterslideSectorConfig?, sides: Int): List<Point>? {
        val old = cache[wall]
        if (old != null && old.sides == sides && old.sectors?.startAngle == layout?.startAngle &&
            old.sectors?.sectors == layout?.sectors) return old.points
        val cut = intersect(wall,layout,sides)
        cache[wall] = Outline(sides,layout?.copyOf(),cut)
        return cut
    }

    private fun intersect(wall: Wall, layout: WaterslideSectorConfig?, sides: Int): List<Point>? {
        val a = wall.a
        val b = wall.b
        val segment = TubeSegmentFrame(a.center,b.center,a.tangent,b.tangent,a.lateral,b.lateral,
            a.radius,b.radius,a.profile,b.profile)
        val step = TubePolygon.LENGTH_SUBDIVISIONS.toFloat()
        val prev = TubeRing.at(segment,wall.step / step)
        val next = TubeRing.at(segment,(wall.step+1) / step)
        val points = ArrayList<Point>(sides*2)
        fun vertex(ring: TubeRing, angle: Float): Vec3 {
            val deg = if (angle == 360f) 0f else angle
            val rad = Math.toRadians(deg.toDouble())
            return ring.point(cos(rad).toFloat(),sin(rad).toFloat(),deg,true,0f)
        }
        fun edge(p: Vec3, q: Vec3): Point? {
            // A folded tube can present multiple cuts on one ray. Keep its
            // nominal rim rather than extrapolating a triangle beyond its edge.
            if (p.z >= .0 || q.z <= .0) return null
            val t = p.z/(p.z-q.z)
            return Point(p.x+(q.x-p.x)*t,p.y+(q.y-p.y)*t)
        }
        PortalRim.cells(layout,sides) { lo,hi ->
            // A = prev(lo), B = next(lo), C = next(hi), D = prev(hi).
            // AB and DC are longitudinal edges. AC contributes a real
            // corner midway across a twisted or changing-profile facet.
            val start = vertex(prev,lo)
            val end = vertex(next,hi)
            val left = edge(start,vertex(next,lo)) ?: return null
            val diagonal = edge(start,end) ?: return null
            val right = edge(vertex(prev,hi),end) ?: return null
            if (left.cross(diagonal) <= .0 || diagonal.cross(right) <= .0) return null
            points.add(left)
            points.add(diagonal)
            points.add(right)
        }
        return points.takeIf { it.size >= 3 }
    }
}
