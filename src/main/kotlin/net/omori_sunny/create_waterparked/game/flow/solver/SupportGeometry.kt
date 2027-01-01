package net.omori_sunny.create_waterparked.game.flow.solver

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import kotlin.math.*

/** Unwrapped surface coordinates in blocks. Adjacent facets share UVs but keep their own normals. */
data class SupportUV(val u: Double, val v: Double, val normal: Vec3? = null)
data class SupportChart(val a: SupportUV, val b: SupportUV, val c: SupportUV, val d: SupportUV, val endCap: Boolean = false)

/** Plot-absolute vertices. Rendering and picking share diagonal AC. Ray-only faces need no chart. */
data class SupportFace @JvmOverloads constructor(val part: WaterslideSupportPart, val a: Vec3, val b: Vec3,
    val c: Vec3, val d: Vec3, val chart: SupportChart? = null) {
    fun hit(from: Vec3,to: Vec3): SupportHit? {
        val delta = to.subtract(from)
        fun triangle(y: Vec3,z: Vec3, second: Boolean): SupportHit? {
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
            // a,b belong to one ring and c,d to the next. Keep their
            // barycentric weight even when the face is tapered or twisted.
            return SupportHit(this,t,from.lerp(to,t),normal,(if (second) x+f else f).coerceIn(.0,1.0))
        }
        val first = triangle(b,c,false) ?: return triangle(c,d,true)
        val second = triangle(c,d,true) ?: return first
        return if (first.fraction < second.fraction) first else second
    }
}
data class SupportHit @JvmOverloads constructor(val face: SupportFace,val fraction: Double,val point: Vec3,
                                                val normal: Vec3,val along: Double = .0)

object SupportGeometry {
    private val bracket = WaterslideSupportPart.BRACKET
    private val beam = WaterslideSupportPart.BEAM
    private fun Frame.at(angle: Double,extra: Double, wall: Double = ModConfig.wallThickness().toDouble()): Vec3 {
        val radius = Lift.outerRadius(radius.toDouble(),wall,wallMultiplier(Math.toDegrees(angle).toFloat()).toDouble())
        return center.add(radial(angle).scale(radius+extra))
    }
    @JvmStatic fun pick(faces: List<SupportFace>,from: Vec3,to: Vec3): SupportHit? =
        faces.asSequence().mapNotNull { it.hit(from,to) }.minByOrNull { it.fraction }

    @JvmStatic @JvmOverloads
    fun build(level: Level, be: WaterslideAnchorBlockEntity, sides: Int = TubePolygon.DEFAULT_SIDES): List<SupportFace> =
        build(level, be, sides, WaterslideAnchorBlockEntity::sectorConfigFor) { curve ->
            SupportTube.frames(level, curve, SlideCurveGeometry.radiusAt(level, curve.bePositions.first),
                SlideCurveGeometry.radiusAt(level, curve.bePositions.second), Sable.HELPER.getContaining(be) != null)
        }

    // Only the editor substitutes proposed frames and sectors. Authoritative
    // support hits always use committed anchor state.
    internal fun build(level: Level, be: WaterslideAnchorBlockEntity, sides: Int,
                       sectors: (WaterslideAnchorBlockEntity, BlockPos) -> WaterslideSectorConfig,
                       frames: (BezierConnection) -> List<Frame>): List<SupportFace> {
        if (!be.isSupportVisible(beam)) return emptyList()
        val foot = Lift.supportFoot(be.blockPos,be.mountingFace)
        val n = Vec3.atLowerCornerOf(be.mountingFace.normal)
        val legs = ArrayList<Pair<List<Frame>, WaterslideSectorConfig>>()
        for ((peer,raw) in be.anchorPeerCurvesView.entries.sortedBy { it.key.asLong() }) {
            if (!level.hasChunkAt(peer)) continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
            val a = bc.bePositions.first; val b = bc.bePositions.second
            val config = sectors(level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: continue, b)
            val base = frames(bc)
            legs += (if (be.blockPos == a) base else base.asReversed()) to config
        }
        return assemble(foot, n, legs, ModConfig.wallThickness().toDouble(), sides)
    }

    private class Corner(val p: Vec3, val uv: SupportUV)
    private class Seat(val point: Vec3, val inward: Vec3, val across: Vec3)
    private enum class FootCut { FLUSH, INSET, OFFSET_INSET }

    /** Frames retain the primary frame axes, even when traversed from the secondary end. */
    internal fun assemble(foot: Vec3, n: Vec3, legs: List<Pair<List<Frame>, WaterslideSectorConfig>>,
                          wall: Double, sides: Int = TubePolygon.DEFAULT_SIDES): List<SupportFace> {
        require(sides in TubePolygon.allowedSides)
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
        val referenceTangent = strips[0].first[0].tangent
        for ((strip, config) in strips) {
            val start = strip.first()
            val down = if (abs(n.dot(start.tangent)) > .999999) -PI/2 else atan2(-n.dot(start.up), -n.dot(start.lateral))
            val reverse = strip[1].center.subtract(start.center).dot(start.tangent) < 0
            // Traversal decides winding. The primary tangent decides the sense of increasing
            // ring angle, which must agree at both sides of a shared anchor.
            val arcSign = if (start.tangent.dot(referenceTangent) < 0.0) -1.0 else 1.0
            for (arc in SupportTube.arcs(config, down, sides)) {
                val steps = arc.lastIndex
                val outer = skin(strip, arc, wall, arcSign, true)
                val inner = skin(strip, arc, wall, arcSign, false)
                val mid = strip.indices.minBy { abs(strip[it].center.distanceTo(start.center) - Lift.BRACKET_LENGTH / 2) }
                fun seat(i: Int): Seat {
                    // The nearest point may be in the middle of a wide facet.
                    // Snapping to a vertex would pull the post sideways.
                    val frame = strip[i]
                    val row = outer[i]
                    val towards = foot.subtract(frame.center)
                    val across = frame.tangent.cross(towards).normalize()
                    var best = Double.POSITIVE_INFINITY
                    var point = row.first().p
                    var inward = frame.center.subtract(point).normalize()
                    for (j in 0 until steps) {
                        val a = row[j].p
                        val edge = row[j+1].p.subtract(a)
                        if (edge.lengthSqr() < 1e-14) continue
                        // Project from the tube centre towards the mount. At a
                        // symmetric corner both incident faces share this seat.
                        val span = edge.dot(across)
                        val t = if (abs(span) > 1e-10)
                            (frame.center.subtract(a).dot(across) / span).coerceIn(.0, 1.0)
                        else (foot.subtract(a).dot(edge) / edge.lengthSqr()).coerceIn(.0, 1.0)
                        val contact = a.add(edge.scale(t))
                        val distance = if (across.lengthSqr() > .0) abs(contact.subtract(frame.center).dot(across))
                            else contact.distanceToSqr(foot)
                        if (distance >= best) continue
                        best = distance
                        point = contact
                        inward = if (t < 1e-6 || t > 1.0 - 1e-6) frame.center.subtract(point).normalize()
                            else frame.tangent.cross(edge).normalize()
                    }
                    return Seat(point, inward, inward.cross(frame.tangent))
                }
                seats += seat(mid)
                rims += seat(0)
                rims += seat(strip.lastIndex)

                fun quad(a: Corner, b: Corner, c: Corner, d: Corner, flip: Boolean,
                         cap: Boolean = false, skin: Boolean = false): SupportFace {
                    val y = if (reverse != flip) d else b
                    val w = if (reverse != flip) b else d
                    val normal = if (skin) {
                        // Vec3.normalize zeroes small areas on short end cuts.
                        val cross = c.p.subtract(a.p).cross(w.p.subtract(y.p))
                        cross.scale(1.0 / max(1e-15, cross.length()))
                    } else null
                    fun uv(v: Corner) = if (normal != null) v.uv.copy(normal = normal) else v.uv
                    return SupportFace(bracket, a.p, y.p, c.p, w.p, SupportChart(uv(a), uv(y), uv(c), uv(w), cap))
                }
                for (i in 0 until strip.lastIndex) {
                    val o = outer[i]; val p = outer[i+1]; val h = inner[i]; val q = inner[i+1]
                    for (k in 0 until steps) {
                        outside += quad(o[k], o[k+1], p[k+1], p[k], false, skin = true)
                        inside += quad(h[k], h[k+1], q[k+1], q[k], true, skin = true)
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
        val bores = legs.map { (ring, config) -> Bore(ring, config, sides) }
        for (group in listOf(seats, rims)) for (seat in group.sortedBy { it.point.distanceToSqr(foot) }) {
            if (FootCut.entries.any { addBeam(faces, outside, inside, foot, n, seat, bores, it) }) return faces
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

    /** At the half-block cut, interpolate the wall vertices themselves.
     * Interpolating an orientation and drawing a new ring would leave a gap
     * at the end of a bent, banked or tapered bracket. */
    private class Slice(val a: Frame, val b: Frame = a, val t: Double = .0) {
        val center = if (a === b) a.center else a.center.lerp(b.center, t)
        val tangent = if (a === b) a.tangent else a.tangent.lerp(b.tangent, t).normalize()
        val lateral = if (a === b) a.lateral else a.up.lerp(b.up, t).cross(tangent).normalize()
        val up = if (a === b) a.up else tangent.cross(lateral)

        fun at(node: SupportTube.RimPoint, extra: Double, wall: Double): Vec3 {
            val from = node.at(a, extra, wall)
            return if (a === b) from else from.lerp(node.at(b, extra, wall), t)
        }
    }

    private fun strip(ring: List<Frame>): List<Slice> {
        var remaining = Lift.BRACKET_LENGTH
        val strip = arrayListOf(Slice(ring.first()))
        for (i in 1..ring.lastIndex) {
            val p = ring[i-1]; val q = ring[i]
            val ds = p.center.distanceTo(q.center)
            if (ds <= 1e-8) continue
            if (ds > remaining + 1e-7) {
                strip += Slice(p, q, remaining / ds)
                break
            }
            strip += Slice(q)
            remaining -= ds
            if (remaining < 1e-7) break
        }
        return strip
    }

    /** One texture repeat per block measured along the actual polygon edges.
     * Anchor the U coordinate at the centre, including on asymmetric cuts. */
    private fun skin(strip: List<Slice>, arc: List<SupportTube.RimPoint>, wall: Double,
                     arcSign: Double, outer: Boolean): Array<Array<Corner>> {
        val extra = Lift.BRACKET_GAP + if (outer) Lift.BRACKET_THICKNESS else 0.0
        val points = Array(strip.size) { i -> Array(arc.size) { j -> strip[i].at(arc[j], extra, wall) } }
        val length = DoubleArray(arc.size)
        return Array(strip.size) { i ->
            val row = points[i]
            val u = DoubleArray(arc.size)
            for (j in 1..arc.lastIndex) u[j] = u[j-1] + row[j].distanceTo(row[j-1])
            Array(arc.size) { j ->
                if (i > 0) length[j] += row[j].distanceTo(points[i-1][j])
                Corner(row[j], SupportUV(.5 + arcSign * (u[j] - u.last() * .5), length[j]))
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
                        foot: Vec3, n: Vec3, seat: Seat, legs: List<Bore>,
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

    // Include the nominal bore across open gaps so a post cannot bridge
    // the rider's path. A polygon's extreme projection lies at a vertex.
    private class Bore(val ring: List<Frame>, config: WaterslideSectorConfig, sides: Int) {
        private class Vertex(val deg: Float) {
            val x = cos(Math.toRadians(deg.toDouble()))
            val y = sin(Math.toRadians(deg.toDouble()))
        }

        private val vertices = buildList {
            for (sector in WaterslideSectorLayout.place(config))
                TubePolygon.visit(WaterslideSectorLayout.normalize(sector.startAngle),
                    sector.endAngle - sector.startAngle, sides) { lo, _, _, _, _, _ -> add(Vertex(lo)) }
        }

        fun extent(f: Frame, d: Vec3): Double {
            val x = -d.dot(f.lateral)
            val y = -d.dot(f.up)
            var extreme = .0
            for (v in vertices) extreme = max(extreme, (x * v.x + y * v.y) * f.wallMultiplier(v.deg))
            return extreme * Lift.innerRadius(f.radius.toDouble())
        }
    }

    /** Require a separating plane between the prism and every nearby pair
     * of bore rings, including the part beyond the saddle. */
    private fun clearsTube(legs: List<Bore>, base: Vec3, points: List<Vec3>, cut: Vec3): Boolean {
        val reach = points.maxOf { it.length() }
        for (bore in legs) for (i in 1..bore.ring.lastIndex) {
            val p = bore.ring[i-1]; val q = bore.ring[i]
            val a = p.center.subtract(base); val b = q.center.subtract(base)
            val ra = Lift.innerRadius(p.radius.toDouble(), p.maxMultiplier.toDouble())
            val rb = Lift.innerRadius(q.radius.toDouble(), q.maxMultiplier.toDouble())
            if (a.length() > reach + max(ra, rb) + a.distanceTo(b)) continue
            fun separated(d: Vec3): Boolean {
                val low = min(a.dot(d) - bore.extent(p, d), b.dot(d) - bore.extent(q, d))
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

    /** Only the broad phase uses the hydraulic samples. A circular proxy in
     * front of a flat wall would hide the middle of the bracket from clicks. */
    internal fun wallBlocks(edge: FrozenEdge, from: Vec3, to: Vec3, sides: Int, access: SlideSpaceAccess): Boolean {
        val ray = AABB(from, to).inflate(1e-5)
        val wall = ModConfig.wallThickness().toDouble()
        fun overlaps(p: Frame, q: Frame): Boolean {
            val r = (max(p.radius, q.radius) + wall) * max(p.maxMultiplier, q.maxMultiplier)
            return AABB(p.center, q.center).inflate(r).intersects(ray)
        }
        if ((1..edge.frames.lastIndex).none { overlaps(edge.frames[it-1], edge.frames[it]) }) return false
        val a = BlockPos.of(edge.key.primaryStart)
        val b = BlockPos.of(edge.key.primaryEnd)
        val anchor = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity
        val curve = anchor?.anchorPeerCurvesView?.get(b)
        val frames = if (curve == null || access is ContraptionSlideSpaceAccess) edge.frames else
            SupportTube.frames(access.level, if (curve.isPrimary) curve else curve.secondary(),
                SlideCurveGeometry.radiusAt(access, a), SlideCurveGeometry.radiusAt(access, b),
                access is SubSlideSpaceAccess, lips = true)
        for (i in 1..frames.lastIndex) {
            val p = frames[i-1]; val q = frames[i]
            if (!overlaps(p, q)) continue
            for (sector in edge.placed) {
                if (sector.sector.material == SectorMaterial.OPEN) continue
                TubePolygon.visit(WaterslideSectorLayout.normalize(sector.startAngle),
                    sector.endAngle - sector.startAngle, sides) { lo, hi, u, v, _, _ ->
                    val x = Math.toRadians(lo.toDouble())
                    val y = Math.toRadians(hi.toDouble())
                    fun hit(a: Vec3, b: Vec3, c: Vec3, d: Vec3) = SupportFace(bracket, a, b, c, d).hit(from, to) != null
                    val a0 = p.at(x, .0, wall); val a1 = p.at(y, .0, wall)
                    val b0 = q.at(x, .0, wall); val b1 = q.at(y, .0, wall)
                    if (hit(a0,a1,b1,b0)) return true
                    val c0 = p.at(x, .0, .0); val c1 = p.at(y, .0, .0)
                    val d0 = q.at(x, .0, .0); val d1 = q.at(y, .0, .0)
                    if (hit(c0,c1,d1,d0)) return true
                    if (edge.placed.size > 1 && u <= 1e-6f && hit(a0,c0,d0,b0)) return true
                    if (edge.placed.size > 1 && v >= .999999f && hit(a1,c1,d1,b1)) return true
                    if (i == 1 && hit(a0,a1,c1,c0)) return true
                    if (i == frames.lastIndex && hit(b0,b1,d1,d0)) return true
                }
            }
        }
        return false
    }
}
