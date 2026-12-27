package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import kotlin.math.*

/** Unwrapped surface coordinates in blocks. Only the curved skins share vertex normals. */
data class SupportUV(val u: Double, val v: Double, val normal: Vec3? = null)
data class SupportChart(val a: SupportUV, val b: SupportUV, val c: SupportUV, val d: SupportUV, val endCap: Boolean = false)

/** Plot-absolute vertices. Rendering and picking share diagonal AC. Ray-only faces need no chart. */
data class SupportFace @JvmOverloads constructor(val part: WaterslideSupportPart, val a: Vec3, val b: Vec3,
    val c: Vec3, val d: Vec3, val chart: SupportChart? = null) {
    fun hit(from: Vec3,to: Vec3): SupportHit? {
        val delta = to.subtract(from)
        fun triangle(y: Vec3,z: Vec3): SupportHit? {
            val u = y.subtract(a); val v = z.subtract(a)
            val cross = delta.cross(v); val det = u.dot(cross)
            if (abs(det) < 1e-12) return null
            val rel = from.subtract(a); val x = rel.dot(cross)/det
            if (x < -1e-7 || x > 1.0000001) return null
            val q = rel.cross(u); val f = delta.dot(q)/det
            if (f < -1e-7 || f+x > 1.0000001) return null
            val t = v.dot(q)/det
            if (t <= 1e-7 || t > 1.0) return null
            val raw = u.cross(v)
            val normal = raw.scale((if (det < 0) -1.0 else 1.0) / raw.length())
            return SupportHit(this,t,from.lerp(to,t),normal)
        }
        val first = triangle(b,c) ?: return triangle(c,d)
        val second = triangle(c,d) ?: return first
        return if (first.fraction < second.fraction) first else second
    }
}
data class SupportHit(val face: SupportFace,val fraction: Double,val point: Vec3,val normal: Vec3)

object SupportGeometry {
    private val bracket = WaterslideSupportPart.BRACKET
    private val beam = WaterslideSupportPart.BEAM
    private fun Frame.at(angle: Double,extra: Double, wall: Double = ModConfig.wallThickness().toDouble()): Vec3 {
        val radius = Lift.outerRadius(radius.toDouble(),wall,wallMultiplier(Math.toDegrees(angle).toFloat()).toDouble())
        return center.add(radial(angle).scale(radius+extra))
    }
    @JvmStatic fun pick(faces: List<SupportFace>,from: Vec3,to: Vec3): SupportHit? =
        faces.asSequence().mapNotNull { it.hit(from,to) }.minByOrNull { it.fraction }

    @JvmStatic fun build(level: Level,be: WaterslideAnchorBlockEntity): List<SupportFace> {
        if (!be.isSupportVisible(beam)) return emptyList()
        val foot = Lift.supportFoot(be.blockPos,be.mountingFace)
        val n = Vec3.atLowerCornerOf(be.mountingFace.normal)
        val legs = ArrayList<Pair<List<Frame>, WaterslideSectorConfig>>()
        for ((peer,raw) in be.anchorPeerCurvesView.entries.sortedBy { it.key.asLong() }) {
            if (!level.hasChunkAt(peer)) continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
            val a = bc.bePositions.first; val b = bc.bePositions.second
            val config = (level.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.sectorConfigFor(b) ?: continue
            val base = SlideCurveGeometry.sampleFrames(level,bc,SlideCurveGeometry.radiusAt(level,a),
                SlideCurveGeometry.radiusAt(level,b),.25,false)
            legs += (if (be.blockPos == a) base else base.asReversed()) to config
        }
        return assemble(foot, n, legs, ModConfig.wallThickness().toDouble())
    }

    private class Corner(val p: Vec3, val uv: SupportUV)
    private class Seat(val point: Vec3, val inward: Vec3, val across: Vec3)
    private enum class FootCut { FLUSH, INSET, OFFSET_INSET }

    /** Frames retain the primary frame axes, even when traversed from the secondary end. */
    internal fun assemble(foot: Vec3, n: Vec3, legs: List<Pair<List<Frame>, WaterslideSectorConfig>>,
                          wall: Double): List<SupportFace> {
        val faces = ArrayList<SupportFace>()
        val outside = ArrayList<SupportFace>()
        val inside = ArrayList<SupportFace>()
        val seats = ArrayList<Seat>()
        val rims = ArrayList<Seat>()
        val startCaps = ArrayList<List<SupportFace>>()
        val strips = legs.mapNotNull { (ring, config) ->
            if (ring.size < 2) null else strip(ring).takeIf { it.size >= 2 }?.let { it to config }
        }
        if (strips.isEmpty()) return emptyList()
        // Use one grid at a shared mouth. Bound chord sag so the inner skin clears large tubes.
        val r = strips.maxOf { (strip, _) -> strip.maxOf {
            Lift.outerRadius(it.radius.toDouble(), wall, it.maxMultiplier.toDouble())
        } } + Lift.BRACKET_GAP + Lift.BRACKET_THICKNESS
        val step = min(Math.toRadians(5.0), 2 * acos(1 - Lift.CHORD_ERROR / r))
        val referenceTangent = strips[0].first[0].tangent
        for ((strip, config) in strips) {
            val start = strip.first()
            val down = if (abs(n.dot(start.tangent)) > .999999) -PI/2 else atan2(-n.dot(start.up), -n.dot(start.lateral))
            val reverse = strip[1].center.subtract(start.center).dot(start.tangent) < 0
            // Traversal decides winding. The primary tangent decides the sense of increasing
            // ring angle, which must agree at both sides of a shared anchor.
            val arcSign = if (start.tangent.dot(referenceTangent) < 0.0) -1.0 else 1.0
            for ((lo, hi) in arcs(config, down)) {
                val steps = 2 * ceil((hi - lo) / (2 * step)).toInt().coerceAtLeast(1)
                val angles = DoubleArray(steps + 1) { lo + (hi - lo) * it / steps }
                val outer = skin(strip, angles, wall, arcSign, true)
                val inner = skin(strip, angles, wall, arcSign, false)
                val mid = strip.indices.minBy { abs(strip[it].center.distanceTo(start.center) - Lift.BRACKET_LENGTH / 2) }
                val j = angles.indices.minBy { outer[mid][it].p.distanceToSqr(foot) }
                fun seat(i: Int): Seat {
                    val contact = outer[i][j]
                    return Seat(contact.p, contact.uv.normal!!.scale(-1.0), strip[i].tangent.cross(strip[i].radial(angles[j])))
                }
                seats += seat(mid)
                rims += seat(0)
                rims += seat(strip.lastIndex)

                fun quad(a: Corner, b: Corner, c: Corner, d: Corner, flip: Boolean, cap: Boolean = false): SupportFace {
                    val y = if (reverse != flip) d else b
                    val w = if (reverse != flip) b else d
                    return SupportFace(bracket, a.p, y.p, c.p, w.p, SupportChart(a.uv, y.uv, c.uv, w.uv, cap))
                }
                for (i in 0 until strip.lastIndex) {
                    val o = outer[i]; val p = outer[i+1]; val h = inner[i]; val q = inner[i+1]
                    for (k in 0 until steps) {
                        outside += quad(o[k], o[k+1], p[k+1], p[k], false)
                        inside += quad(h[k], h[k+1], q[k+1], q[k], true)
                    }
                    for (k in intArrayOf(0, steps)) {
                        fun side(pt: Corner, u: Double) = Corner(pt.p, SupportUV(u, pt.uv.v))
                        faces += quad(side(h[k], 0.0), side(o[k], Lift.BRACKET_THICKNESS),
                            side(p[k], Lift.BRACKET_THICKNESS), side(q[k], 0.0), k == steps)
                    }
                }
                for (i in intArrayOf(0, strip.lastIndex)) {
                    val frame = strip[i]
                    val o = outer[i]; val h = inner[i]
                    // Planar ring ends: the ring's own basis preserves every edge, including thickness.
                    fun end(pt: Corner): Corner {
                        val delta = pt.p.subtract(frame.center)
                        return Corner(pt.p, SupportUV(delta.dot(frame.lateral), delta.dot(frame.up)))
                    }
                    val cap = List(steps) { k -> quad(end(h[k]), end(h[k+1]), end(o[k+1]), end(o[k]), i != 0, true) }
                    if (i != 0) faces += cap
                    else {
                        // Two continuous legs make one strap, not a pair of coincident internal lids.
                        val opposite = startCaps.indexOfFirst { other -> adjoining(other, cap) }
                        if (opposite < 0) startCaps += cap else startCaps.removeAt(opposite)
                    }
                }
            }
        }
        for (cap in startCaps) faces += cap
        faces += outside
        faces += inside
        for (group in listOf(seats, rims)) for (seat in group.sortedBy { it.point.distanceToSqr(foot) }) {
            if (FootCut.entries.any { addBeam(faces, outside, inside, foot, n, seat, legs, it) }) return faces
        }
        // If the edited tube itself crosses the mount, do not run a post through the bore.
        return faces
    }

    private fun adjoining(a: List<SupportFace>, b: List<SupportFace>): Boolean {
        if (a.size != b.size) return false
        fun near(p: Vec3, q: Vec3) = p.distanceToSqr(q) < 1e-14
        val aligned = near(a.first().a, b.first().a)
        return a.indices.all { i ->
            val p = a[i]; val q = b[if (aligned) i else a.lastIndex - i]
            if (aligned) near(p.a,q.a) && near(p.b,q.d) && near(p.c,q.c) && near(p.d,q.b)
            else (near(p.a,q.b) && near(p.b,q.a) && near(p.c,q.d) && near(p.d,q.c)) ||
                (near(p.a,q.d) && near(p.d,q.a) && near(p.c,q.b) && near(p.b,q.c))
        }
    }

    private fun strip(ring: List<Frame>): List<Frame> {
        var length = 0.0
        val strip = arrayListOf(ring.first())
        for (i in 1..ring.lastIndex) {
            val p = ring[i-1]; val q = ring[i]; val ds = p.center.distanceTo(q.center)
            if (ds <= 1e-8) continue
            val t = min(1.0, (Lift.BRACKET_LENGTH - length) / ds)
            val tangent = p.tangent.lerp(q.tangent, t).normalize()
            val lat = p.up.lerp(q.up, t).cross(tangent).normalize()
            strip += Frame(p.t + (q.t - p.t) * t.toFloat(), p.center.lerp(q.center, t), tangent, lat, tangent.cross(lat),
                (p.radius + (q.radius - p.radius) * t).toFloat(), SlideProfile.blendShared(p.profile, q.profile, t.toFloat()))
            length += t * ds
            if (length >= Lift.BRACKET_LENGTH - 1e-7) break
        }
        return strip
    }

    /** Join contiguous material sectors, including across 0 degrees. Only OPEN gaps get side caps. */
    private fun arcs(config: WaterslideSectorConfig, down: Double): List<Pair<Double, Double>> {
        val pieces = ArrayList<Pair<Double, Double>>()
        for (placed in WaterslideSectorLayout.place(config)) {
            if (placed.sector.material == SectorMaterial.OPEN) continue
            val width = Math.toRadians((placed.endAngle - placed.startAngle).toDouble())
            val first = unwrap(Math.toRadians(placed.startAngle.toDouble()), down)
            for (turn in -1..1) {
                val lo = max(first + turn*2*PI, down - PI/3)
                val hi = min(first + turn*2*PI + width, down + PI/3)
                if (hi > lo + 1e-6) pieces += lo to hi
            }
        }
        val merged = ArrayList<Pair<Double, Double>>()
        for ((lo, hi) in pieces.sortedBy { it.first }) {
            val last = merged.lastOrNull()
            if (last == null || lo > last.second + 1e-6) merged += lo to hi
            else merged[merged.lastIndex] = last.first to max(last.second, hi)
        }
        return merged
    }

    /** One continuous chart per skin. Measure each generator independently on a bend and anchor U
     * at the arc centre so changing radius does not drag the whole pattern to one side. */
    private fun skin(strip: List<Frame>, angles: DoubleArray, wall: Double, arcSign: Double, outer: Boolean): Array<Array<Corner>> {
        val extra = Lift.BRACKET_GAP + if (outer) Lift.BRACKET_THICKNESS else 0.0
        val points = Array(strip.size) { i -> Array(angles.size) { j -> strip[i].at(angles[j], extra, wall) } }
        val length = DoubleArray(angles.size)
        return Array(strip.size) { i ->
            val row = points[i]
            val arc = DoubleArray(angles.size)
            for (j in 1..angles.lastIndex) {
                val ds = if (strip[i].profile == null) (angles[j] - angles[j-1]) * row[j].distanceTo(strip[i].center)
                    else row[j].distanceTo(row[j-1])
                arc[j] = arc[j-1] + ds
            }
            Array(angles.size) { j ->
                if (i > 0) length[j] += row[j].distanceTo(points[i-1][j])
                val across = row[min(j+1, row.lastIndex)].subtract(row[max(j-1, 0)])
                val along = points[min(i+1, points.lastIndex)][j].subtract(points[max(i-1, 0)][j])
                val radial = strip[i].radial(angles[j])
                val normal = across.cross(along).normalize().let { if (it.lengthSqr() == 0.0) radial else it }
                val oriented = if ((normal.dot(radial) > 0) == outer) normal else normal.scale(-1.0)
                Corner(row[j], SupportUV(.5 + arcSign * (arc[j] - arc[angles.lastIndex / 2]), length[j], oriented))
            }
        }
    }

    /** Clip the shell triangles against the *whole* square prism. A corner ray missing a short or
     * sloping bracket must never change the beam's section. A linear cut reaches its minimum at a
     * clipped vertex, so even the middle of the curved skin is protected, not just four corners. */
    private fun firstPlane(skin: List<SupportFace>, base: Vec3, x: Vec3, y: Vec3, cut: Vec3): Double {
        val half = Lift.BEAM_SIZE / 2
        val planes = arrayOf(x, y, x.scale(-1.0), y.scale(-1.0))
        var first = Double.POSITIVE_INFINITY
        fun triangle(a: Vec3, b: Vec3, c: Vec3) {
            var poly = listOf(a, b, c)
            for (plane in planes) {
                if (poly.all { it.dot(plane) <= half }) continue
                if (poly.all { it.dot(plane) > half }) return
                val next = ArrayList<Vec3>(6)
                var p = poly.last(); var d = p.dot(plane) - half
                for (q in poly) {
                    val e = q.dot(plane) - half
                    if (d * e < 0.0) next += p.lerp(q, d / (d - e))
                    if (e <= 0.0) next += q
                    p = q; d = e
                }
                poly = next
            }
            for (p in poly) first = min(first, p.dot(cut))
        }
        for (f in skin) {
            val a = f.a.subtract(base); val b = f.b.subtract(base)
            val c = f.c.subtract(base); val d = f.d.subtract(base)
            if (planes.any { a.dot(it) > half && b.dot(it) > half && c.dot(it) > half && d.dot(it) > half }) continue
            triangle(a, b, c); triangle(a, c, d)
        }
        return first
    }

    private fun addBeam(faces: MutableList<SupportFace>, outer: List<SupportFace>, inner: List<SupportFace>,
                        foot: Vec3, n: Vec3, seat: Seat, legs: List<Pair<List<Frame>, WaterslideSectorConfig>>,
                        footCut: FootCut): Boolean {
        val delta = seat.point.subtract(foot)
        val height = delta.dot(n)
        if (height <= .001) return false
        val half = Lift.BEAM_SIZE / 2
        // A very short post can sit directly below the saddle instead of lying almost flat.
        val offset = delta.subtract(n.scale(height))
        val shift = (offset.length() - height * .35).coerceIn(0.0, .5 - half * sqrt(2.0))
        // A steep mitre can be wider than the anchor. In that case seat a square end entirely
        // inside the block instead. The visible shaft has the same orthogonal section either way.
        val inset = footCut != FootCut.FLUSH
        val base = when (footCut) {
            FootCut.FLUSH -> foot.add(offset.normalize().scale(shift)).subtract(n.scale(Lift.BRACKET_GAP))
            FootCut.INSET -> foot.subtract(n.scale(half * sqrt(2.0) + Lift.BRACKET_GAP))
            FootCut.OFFSET_INSET -> {
                val away = n.scale(seat.inward.dot(n)).subtract(seat.inward).normalize()
                foot.add(away.scale(.5 - half * sqrt(2.0))).subtract(n.scale(half * sqrt(2.0) + Lift.BRACKET_GAP))
            }
        }
        val axis = seat.point.subtract(base).normalize()
        val y = axis.cross(seat.across).normalize().let { if (it.lengthSqr() == 0.0) SlideCurveGeometry.stableFrame(axis).second else it }
        val x = y.cross(axis)
        val corners = arrayOf(x.add(y), y.subtract(x), x.add(y).scale(-1.0), x.subtract(y)).map { it.scale(half) }
        val bottom = if (inset) corners else corners.map { it.add(axis.scale(-it.dot(n) / axis.dot(n))) }
        val blockCenter = foot.subtract(n.scale(.5))
        if (bottom.any { val p = it.add(base.subtract(blockCenter)); maxOf(abs(p.x), abs(p.y), abs(p.z)) > .5 + 1e-8 }) return false
        // At a grazing approach use a bevel rather than extending the tangent plane to infinity.
        val cut = if (axis.dot(seat.inward) >= .65) seat.inward else axis.add(seat.inward).normalize()
        if (cut.dot(axis) < .1) return false
        val contact = firstPlane(outer, base, x, y, cut)
        val limit = firstPlane(inner, base, x, y, cut)
        val depth = min(contact + Lift.BRACKET_THICKNESS * .4, limit - Lift.BRACKET_GAP)
        if (!depth.isFinite() || depth <= contact) return false
        val top = corners.map { it.add(axis.scale((depth - it.dot(cut)) / axis.dot(cut))) }
        if (corners.indices.any { top[it].subtract(bottom[it]).dot(axis) < .0001 }) return false
        if (top.all { it.add(base.subtract(foot)).dot(n) <= 0.0 }) return false
        if (!clearsTube(legs, base, bottom + top, cut)) return false
        for (i in corners.indices) {
            val j = (i + 1) % 4
            // Centre the 1.6-block perimeter on a mirror boundary: U(0) == U(4) after folding.
            val u = 1.0 + (i - 2) * Lift.BEAM_SIZE
            val v = u + Lift.BEAM_SIZE
            faces += SupportFace(beam, base.add(bottom[i]), base.add(bottom[j]), base.add(top[j]), base.add(top[i]),
                SupportChart(SupportUV(u, bottom[i].dot(axis)), SupportUV(v, bottom[j].dot(axis)),
                    SupportUV(v, top[j].dot(axis)), SupportUV(u, top[i].dot(axis))))
        }
        fun cap(points: List<Vec3>, normal: Vec3) {
            val along = points[1].subtract(points[0]).normalize()
            val across = normal.cross(along)
            fun uv(p: Vec3) = SupportUV(p.dot(along), p.dot(across))
            val (a,b,c,d) = points
            faces += SupportFace(beam, base.add(a), base.add(b), base.add(c), base.add(d),
                SupportChart(uv(a), uv(b), uv(c), uv(d), true))
        }
        cap(bottom.asReversed(), (if (inset) axis else n).scale(-1.0))
        cap(top, cut)
        return true
    }

    /** An edited, descending leg can pass through the mount itself, beyond the end of the strap.
     * Require a separating plane between the prism and every nearby pair of bore rings. The
     * support function of a tilted circle in direction d is R * |d cross tangent|. */
    private fun clearsTube(legs: List<Pair<List<Frame>, WaterslideSectorConfig>>, base: Vec3,
                           points: List<Vec3>, cut: Vec3): Boolean {
        val reach = points.maxOf { it.length() }
        for ((ring, _) in legs) for (i in 1..ring.lastIndex) {
            val p = ring[i-1]; val q = ring[i]
            val a = p.center.subtract(base); val b = q.center.subtract(base)
            val ra = Lift.innerRadius(p.radius.toDouble(), p.maxMultiplier.toDouble())
            val rb = Lift.innerRadius(q.radius.toDouble(), q.maxMultiplier.toDouble())
            if (a.length() > reach + max(ra, rb) + a.distanceTo(b)) continue
            fun separated(d: Vec3): Boolean {
                val low = min(a.dot(d) - p.boreExtent(d, ra), b.dot(d) - q.boreExtent(d, rb))
                return points.all { it.dot(d) < low }
            }
            if (separated(cut) || separated(p.tangent) || separated(q.tangent.scale(-1.0))) continue
            val t = b.subtract(a).normalize()
            val radial = a.subtract(t.scale(a.dot(t)))
            if (separated(radial) || separated(t) || separated(t.scale(-1.0))) continue
            if (points.none { v -> val d = a.subtract(v); separated(d.subtract(t.scale(d.dot(t)))) }) return false
        }
        return true
    }

    private fun Frame.boreExtent(d: Vec3, maxRadius: Double): Double {
        val r = profile ?: return maxRadius * d.cross(tangent).length()
        val towards = atan2(-d.dot(up), -d.dot(lateral))
        val step = 2 * PI / r.size
        var extent = 0.0
        // Bound the projection of each linearly interpolated profile interval, not the circle
        // through its largest lobe (which would rule out supports on the short side of an oval).
        for (j in r.indices) {
            val delta = abs(unwrap((j + .5) * step, towards) - towards)
            val projection = cos(max(0.0, delta - step * .5))
            extent = max(extent, projection * max(r[j], r[(j+1) % r.size]))
        }
        return Lift.innerRadius(radius.toDouble()) * extent * d.cross(tangent).length()
    }

    /** Test only segments near the ray, and never close an OPEN sector with a proxy cylinder. */
    internal fun wallBlocks(edge: FrozenEdge,from: Vec3,to: Vec3): Boolean {
        val ray = AABB(from,to).inflate(1e-5)
        for (i in 1..edge.frames.lastIndex) {
            val p = edge.frames[i-1]; val q = edge.frames[i]
            val wall = ModConfig.wallThickness().toDouble()
            val r = (max(p.radius,q.radius)+wall)*max(p.maxMultiplier,q.maxMultiplier)
            if (!AABB(p.center,q.center).inflate(r).intersects(ray)) continue
            for (sector in edge.placed) {
                if (sector.sector.material == SectorMaterial.OPEN) continue
                val start = Math.toRadians(sector.startAngle.toDouble())
                val width = Math.toRadians((sector.endAngle-sector.startAngle).toDouble())
                val count = ceil(width*24/PI).toInt().coerceIn(1,96)
                for (k in 0 until count) {
                    val a = start+width*k/count; val b = start+width*(k+1)/count
                    if (SupportFace(bracket,p.at(a,.0),p.at(b,.0),q.at(b,.0),q.at(a,.0)).hit(from,to) != null) return true
                }
            }
        }
        return false
    }
}
