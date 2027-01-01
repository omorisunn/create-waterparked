package net.omori_sunny.create_waterparked.client.portal

import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The rendered inner wall consists of straight chords between sector and
 * grid cuts. Draw the intersection of the two rings in the source plane.
 * A client's detail setting never changes the server's collision envelope. */
internal class PortalRim(mapping: PortalTransform, private val sides: Int) {
    private class Shape(frame: PortalFrame) {
        private val wall = frame.wall
        private val radius = frame.radius
        private val profile = frame.profile?.copyOf()
        private val layout = frame.sectors?.copyOf()

        fun matches(frame: PortalFrame) = wall === frame.wall && abs(frame.radius-radius) < 1e-7 &&
            profile.contentEquals(frame.profile) && layout?.startAngle == frame.sectors?.startAngle &&
            layout?.sectors == frame.sectors?.sectors
    }

    private val source = Shape(mapping.from)
    private val target = Shape(mapping.to)
    private val flipped = mapping.flipped
    val points = intersection(ring(mapping.from,sides),ring(mapping.to,sides,flipped))

    fun matches(mapping: PortalTransform, count: Int) = count == sides && mapping.flipped == flipped &&
        source.matches(mapping.from) && target.matches(mapping.to)

    internal class Point(val x: Double, val y: Double) {
        fun cross(p: Point) = x*p.y - y*p.x
        fun lengthSquared() = x*x+y*y
        fun minus(p: Point) = Point(x-p.x, y-p.y)
        fun scale(f: Double) = Point(x*f, y*f)
    }

    companion object {
        private fun direction(angle: Double): Point {
            val rad = Math.toRadians(angle)
            return Point(cos(rad),sin(rad))
        }

        /** Open cells still bound the aperture in the missing part of the
         * wall. Dropping them would seal the gap with one long chord. */
        internal inline fun cells(layout: WaterslideSectorConfig?, sides: Int, visit: (Float, Float) -> Unit) {
            val n = sides.coerceAtLeast(3)
            if (layout == null || layout.sectors.isEmpty()) {
                TubeCells.visit(0f,360f,n) { a,b,_,_,_,_ -> visit(a,b) }
            } else for (sector in WaterslideSectorLayout.place(layout)) {
                TubeCells.visit(WaterslideSectorLayout.normalize(sector.startAngle),sector.endAngle-sector.startAngle,n) {
                    a,b,_,_,_,_ -> visit(a,b)
                }
            }
        }

        internal fun ring(frame: PortalFrame, sides: Int, mirror: Boolean = false): TreeMap<Double,Point> {
            val points = TreeMap<Double,Point>()
            val wall = frame.wall
            if (wall != null) {
                val cut = PortalWallCut.points(wall,frame.sectors,sides)
                if (cut != null) {
                    val scale = frame.radius/wall.radius
                    for (v in cut) {
                        val p = Point((if (mirror) -v.x else v.x)*scale,v.y*scale)
                        val angle = Math.toDegrees(atan2(p.y,p.x))
                        points[if (angle < 0.0) angle+360.0 else angle] = p
                    }
                    return points
                }
            }
            fun vertex(raw: Float) {
                val angle = WaterslideSectorLayout.normalize(if (mirror) 180f-raw else raw).toDouble()
                if (points.containsKey(angle)) return
                val d = direction(angle)
                val r = frame.reach(if (mirror) -d.x else d.x,d.y)
                points[angle] = d.scale(r)
            }
            cells(frame.sectors,sides) { a,b ->
                vertex(a)
                vertex(b)
            }
            return points
        }

        private fun TreeMap<Double,Point>.at(angle: Double): Point {
            get(angle)?.let { return it }
            val a = (lowerEntry(angle) ?: lastEntry()).value
            val b = (higherEntry(angle) ?: firstEntry()).value
            val d = direction(angle)
            return d.scale(a.cross(b)/d.cross(b.minus(a)))
        }

        private fun intersection(a: TreeMap<Double,Point>, b: TreeMap<Double,Point>): List<Point> {
            if (a.size < 3 || b.size < 3) return emptyList()
            val angles = a.keys.toSortedSet()
            angles.addAll(b.keys)
            val result = ArrayList<Point>(angles.size)
            var prevA = a.at(angles.last())
            var prevB = b.at(angles.last())
            for (angle in angles) {
                val pa = a.at(angle)
                val pb = b.at(angle)
                // On each interval the two profiles are line segments. Their
                // nearer edge may switch in the middle, e.g. an oval exit.
                val before = prevA.lengthSquared()-prevB.lengthSquared()
                val after = pa.lengthSquared()-pb.lengthSquared()
                if (before*after < 0.0) {
                    val da = pa.minus(prevA)
                    val db = pb.minus(prevB)
                    val fraction = prevB.minus(prevA).cross(db)/da.cross(db)
                    if (fraction > 1e-8 && fraction < 1.0-1e-8)
                        result.add(Point(prevA.x+da.x*fraction,prevA.y+da.y*fraction))
                }
                result.add(if (after < .0) pa else pb)
                prevA = pa
                prevB = pb
            }
            return result
        }
    }
}
