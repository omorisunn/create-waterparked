package net.omori_sunny.create_waterparked.game.flow.solver

import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.network.WaterslideSupportApplyPayload as Apply
import net.omori_sunny.create_waterparked.client.flywheel.SupportTriangles
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import kotlin.math.*

/** Run the production assembler and both renderers' common quad emitter without a client or Level. */
object SupportGeometryTest {
    private val x = Vec3(1.0, 0.0, 0.0)
    private val y = Vec3(0.0, 1.0, 0.0)
    private val z = Vec3(0.0, 0.0, 1.0)
    private val solid = WaterslideSectorConfig.defaultConfig()
    private val beam = WaterslideSupportPart.BEAM
    private val bracket = WaterslideSupportPart.BRACKET
    private fun near(a: Double, b: Double, tol: Double = 1e-7) = check(abs(a - b) <= tol) { "$a != $b" }
    private fun SupportFace.points() = listOf(a,b,c,d)
    private fun SupportFace.uv() = requireNotNull(chart).let { listOf(it.a,it.b,it.c,it.d) }
    private fun cross(a: Vec3, b: Vec3, c: Vec3) = b.subtract(a).cross(c.subtract(a))
    private class Vertex(val p: Vec3, val n: Vec3, val u: Double, val v: Double)

    /** No reverse copies, lost fragments, zero-area padding, atlas escapes, or bad tangent bases. */
    private fun rendered(f: SupportFace, isometric: Boolean) {
        val vertices = ArrayList<Vertex>()
        SupportTriangles.emit(f, Vec3.ZERO) { p, n, u, v ->
            near(n.length(), 1.0)
            check(u in 0f..1f && v in 0f..1f)
            for (s in listOf(u,v)) {
                val atlas = SupportTriangles.atlas(s, .6875f, .6953125f)
                check(atlas > .6875f && atlas < .6953125f)
            }
            vertices += Vertex(p, n, u.toDouble(), v.toDouble())
        }
        check(vertices.isNotEmpty() && vertices.size % 4 == 0)
        var area = 0.0
        fun triangle(a: Vertex, b: Vertex, c: Vertex) {
            val normal = cross(a.p,b.p,c.p)
            check(normal.length() > 1e-13)
            for (v in listOf(a,b,c)) check(normal.dot(v.n) > 0.0)
            area += normal.length()
            val det = (b.u-a.u)*(c.v-a.v) - (b.v-a.v)*(c.u-a.u)
            check(abs(det) > 1e-15) { "Degenerate texture basis on ${f.part}" }
            if (isometric) for ((s,t) in listOf(a to b, b to c, c to a)) {
                near(hypot(t.u-s.u, t.v-s.v), s.p.distanceTo(t.p), 2e-6)
            }
        }
        for ((a,b,c,d) in vertices.chunked(4)) {
            triangle(a,b,c); triangle(a,c,d)
        }
        near(area, cross(f.a,f.b,f.c).length() + cross(f.a,f.c,f.d).length())
    }

    /** A consistently oriented, closed mesh uses each edge once in each direction. A positive
     * signed volume then distinguishes exterior winding from a globally inside-out shell. */
    private fun closed(faces: List<SupportFace>) {
        val edges = HashSet<Pair<Vec3, Vec3>>()
        var volume = 0.0
        for (face in faces) {
            val points = face.points()
            for (i in points.indices) check(edges.add(points[i] to points[(i+1)%4])) { "Duplicate face edge" }
            val abc = cross(face.a,face.b,face.c); val acd = cross(face.a,face.c,face.d)
            check(abc.dot(acd) > 0.0)
            volume += face.a.dot(abc.add(acd)) / 6.0
            rendered(face, face.part == beam || face.chart!!.endCap)
        }
        check(edges.all { (a,b) -> b to a in edges }) { "Unsealed support edge" }
        check(volume > 0.0)
    }

    private fun checkBeam(faces: List<SupportFace>, n: Vec3) {
        val sides = faces.filter { it.part == beam && !it.chart!!.endCap }
        check(sides.size == 4)
        val axis = sides.first().d.subtract(sides.first().a).normalize()
        val center = n.scale(-.5)
        for ((i,side) in sides.withIndex()) {
            val base = side.a.subtract(center)
            check(maxOf(abs(base.x),abs(base.y),abs(base.z)) <= .500001)
            val edge = side.b.subtract(side.a)
            near(edge.subtract(axis.scale(edge.dot(axis))).length(), Lift.BEAM_SIZE)
            near(side.d.subtract(side.a).normalize().dot(axis), 1.0)
            val uv = side.uv(); val next = sides[(i+1)%4].uv()
            near(uv[1].u-uv[0].u, Lift.BEAM_SIZE)
            near(uv[3].v-uv[0].v, side.a.distanceTo(side.d))
            near(uv[1].v,next[0].v); near(uv[2].v,next[3].v)
            if (i == 3) near(uv[1].u + next[0].u, 2.0) else near(uv[1].u, next[0].u)
        }
        // The visible end must actually enter the bracket, not just point in its direction.
        val skin = faces.filter { it.part == bracket }
        fun interpolate(p: List<Vec3>, s: Double, t: Double) = p[0].lerp(p[1],s).lerp(p[3].lerp(p[2],s),t)
        val base = sides.map { it.a }; val head = sides.map { it.d }
        check((0..8).any { i -> (0..8).any { j ->
            val from = interpolate(base,i/8.0,j/8.0); val to = interpolate(head,i/8.0,j/8.0)
            SupportGeometry.pick(skin,from,to) != null
        } }) { "Beam misses saddle" }
        closed(faces.filter { it.part == beam })
    }

    private fun checkShell(faces: List<SupportFace>) {
        val shell = faces.filter { it.part == bracket }
        closed(shell)
        val shared = HashMap<Vec3, SupportUV>()
        for (face in shell) {
            val uv = face.uv()
            if (uv[0].normal == null) continue
            val points = face.points()
            for (i in 0..3) {
                val j = (i+1)%4
                val old = shared.putIfAbsent(points[i], uv[i])
                if (old != null) {
                    near(old.u, uv[i].u)
                    near(old.v, uv[i].v)
                }
                val raw = face.c.subtract(face.a).cross(face.d.subtract(face.b))
                val expected = raw.scale(1.0 / raw.length())
                near(checkNotNull(uv[i].normal).dot(expected), 1.0)
                val length = points[i].distanceTo(points[j])
                val alongArc = (i % 2 == 0) == (abs(uv[0].u-uv[1].u) > abs(uv[0].u-uv[3].u))
                if (alongArc) near(abs(uv[j].u-uv[i].u), length, .0004 * length + 1e-8)
                else near(abs(uv[j].v-uv[i].v), length)
            }
        }
        check(shared.isNotEmpty())
    }

    private fun pick(faces: List<SupportFace>, part: WaterslideSupportPart) {
        val hitFace = faces.first { f ->
            val chart = requireNotNull(f.chart)
            f.part == part && !chart.endCap && (part == beam || chart.a.normal != null)
        }
        val at = hitFace.a.add(hitFace.b).add(hitFace.c).scale(1.0/3)
        val normal = cross(hitFace.a,hitFace.b,hitFace.c).normalize()
        val hit = checkNotNull(SupportGeometry.pick(faces, at.add(normal.scale(.001)), at.subtract(normal.scale(.001))))
        check(hit.face === hitFace && hit.normal.dot(normal) > .99999)
        near(hit.point.distanceTo(at), 0.0)
    }

    private fun straight(radius: Float, angle: Double, n: Vec3, reverse: Boolean, height: Double, offset: Double) {
        val travel = z.scale(cos(angle)).add(n.scale(sin(angle)))
        val tangent = if (reverse) travel.scale(-1.0) else travel
        val (lat, up) = SlideCurveGeometry.stableFrame(tangent)
        val center = n.scale(radius + Lift.BRACKET_GAP + Lift.BRACKET_THICKNESS + height).add(x.scale(offset))
        val frames = (0..4).map { Frame(it / 4f, center.add(travel.scale(it * .25)), tangent, lat, up, radius) }
        val faces = SupportGeometry.assemble(Vec3.ZERO, n, listOf(frames to solid), .1)
        checkShell(faces); checkBeam(faces,n)
        // Signed scale relative to an octagon, including between its vertices.
        fun octagonalRadius(radial: Vec3): Double {
            val theta = atan2(radial.dot(up), radial.dot(lat))
            val half = PI / 8.0
            val facet = (floor(theta / (2 * half)) * 2 + 1) * half
            return radial.length() * cos(theta - facet) / cos(half)
        }
        for (f in faces.filter { it.part == beam }) for (i in 0..8) for (j in 0..8) {
            val delta = f.a.lerp(f.b, i/8.0).lerp(f.d.lerp(f.c, i/8.0), j/8.0).subtract(center)
            val s = delta.dot(travel)
            if (s in .0..1.0) check(octagonalRadius(delta.subtract(travel.scale(s))) >= Lift.innerRadius(radius.toDouble()))
        }
        for (f in faces.filter { it.part == bracket && it.chart!!.a.normal != null }) {
            val p = f.a.subtract(center)
            val radial = p.subtract(travel.scale(p.dot(travel)))
            val projected = octagonalRadius(radial)
            val outward = projected > radius + Lift.BRACKET_GAP + Lift.BRACKET_THICKNESS / 2
            val direction = radial.normalize().scale(if (outward) 1.0 else -1.0)
            check(cross(f.a,f.b,f.c).dot(direction) > 0.0 && cross(f.a,f.c,f.d).dot(direction) > 0.0)
        }
    }

    private fun polygonFit() {
        // A wide octagon showed the most daylight between the old circular
        // saddle and the middle of a flat face. Pick this face from outside.
        val center = y.scale(7.0)
        val straight = (0..2).map { Frame(it/2f, center.add(z.scale(it*.25)), z, x, y, 5f) }
        val mesh = SupportGeometry.assemble(Vec3.ZERO, y, listOf(straight to solid), .1)
        // A ghost wall on this anchor occupies [-.5, .5] along the slide.
        val end = mesh.filter { it.part == bracket }.flatMap { listOf(it.a, it.b, it.c, it.d) }.maxOf { it.z }
        check(end in .49..(.5 - Lift.BRACKET_GAP + 1e-7)) { "Support cap intersects the wall face at $end" }
        val arc = SupportTube.arcs(solid, -PI / 2, 8).single()
        check(arc.size == 5) // 210, 225, 270, 315, 330 degrees
        val direction = straight.first().radial(-3 * PI / 8)
        val origin = center.add(z.scale(.125))
        val hit = checkNotNull(SupportGeometry.pick(mesh, origin.add(direction.scale(6.0)), origin))
        check(hit.face.part == bracket)
        near(hit.normal.dot(direction), 1.0)
        near(hit.point.distanceTo(origin), (5 + Lift.BRACKET_GAP + Lift.BRACKET_THICKNESS) * cos(PI / 8))
        val opening = WaterslideSectorConfig().apply {
            startAngle = 260f
            sectors += WaterslideSector(0, SectorMaterial.OPEN, type = SectorType.FIXED, widthDegrees = 20f)
            sectors += WaterslideSector(1, SectorMaterial.BLOCK)
        }
        val split = SupportGeometry.assemble(Vec3.ZERO, y, listOf(straight to opening), .1)
        checkShell(split)
        check(SupportGeometry.pick(split.filter { it.part == bracket }, origin.subtract(y.scale(6.0)), origin) == null)
        check(SupportTube.arcs(solid, .0, 8).single().size == 5) // no break across zero

        // Verify even the clipped ends lie on rendered wall chords. Compare
        // against the renderer itself on a banked, tapered, oval bend.
        val oval = FloatArray(SlideProfile.SAMPLES) { 1f + .25f * cos(it * 4 * PI / SlideProfile.SAMPLES).toFloat() }
        val tangent = Vec3(.2, .1, 1.0).normalize()
        val lateral = Vec3(.9, .2, -.2).normalize()
        val a = Frame(.0f, center, z, x, y, 2f)
        val b = Frame(1f, center.add(.07, .03, .64), tangent, lateral, tangent.cross(lateral), 2.25f, oval)
        val segment = TubeSegmentFrame(a.center, b.center, a.tangent, b.tangent, a.lateral, b.lateral,
            a.radius, b.radius, a.profile, b.profile)
        val samples = SupportTube.subdivide(listOf(a,b))
        check(samples.size == 5)
        for (i in samples.indices) {
            val ring = TubeRing.at(segment, i / 4f)
            fun vertex(angle: Float): Vec3 {
                val rad = Math.toRadians(angle.toDouble())
                return ring.point(cos(rad).toFloat(), sin(rad).toFloat(), angle, false, .1f)
            }
            for (count in listOf(3, 5, 6, 7, 8, 12, 16, 32)) {
                val chords = mutableListOf<Pair<Vec3,Vec3>>()
                TubeCells.visit(0f, 360f, count) { lo, hi, _, _, _, _ -> chords += vertex(lo) to vertex(hi) }
                val rim = SupportTube.arcs(solid, -PI / 2, count).single()
                for ((lo, hi) in rim.zipWithNext()) {
                    val p = lo.at(samples[i], .0, .1)
                    val q = hi.at(samples[i], .0, .1)
                    check(chords.any { (v, w) ->
                        val d = w.subtract(v)
                        fun onChord(r: Vec3): Boolean {
                            val t = r.subtract(v).dot(d) / d.lengthSqr()
                            return v.lerp(w, t.coerceIn(.0, 1.0)).distanceTo(r) < 2e-6
                        }
                        onChord(p) && onChord(q)
                    }) { "Off the rendered wall at step $i, sides $count" }
                }
            }
        }
    }

    private fun wireRoundTrip() {
        fun request(sides: Int) = Apply(BlockPos(1, 2, 3), bracket, InteractionHand.MAIN_HAND, Direction.DOWN,
            7L, ResourceLocation.withDefaultNamespace("overworld"), null, 14L, 1, 42, sides)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE)
        try {
            var legacyLength = 0
            for (sides in listOf(8, 2, 7, 12, 32)) {
                buf.clear()
                val sent = request(sides)
                Apply.STREAM_CODEC.encode(buf, sent)
                if (sides == 8) {
                    legacyLength = buf.readableBytes()
                    check(buf.getInt(legacyLength - 4) == sent.stackId)
                } else check(buf.readableBytes() == legacyLength + 1)
                val received = Apply.STREAM_CODEC.decode(buf)
                check(received.sides == sides && received.stackId == sent.stackId)
                check(!buf.isReadable)
            }
            for (invalid in listOf(-1, 0, 1, 33, 264)) {
                check(runCatching { Apply.STREAM_CODEC.encode(buf, request(invalid)) }.isFailure)
            }
        } finally {
            buf.release()
        }
    }

    fun run() {
        wireRoundTrip()
        polygonFit()
        val face = SupportFace(beam, Vec3.ZERO, x, x.add(y), y, SupportChart(
            SupportUV(.0,.0), SupportUV(1.0,.0), SupportUV(1.0,1.0), SupportUV(.0,1.0)))
        val normals = mutableListOf<Vec3>()
        SupportTriangles.emit(face, Vec3.ZERO) { _, n, _, _ -> normals += n }
        check(normals.size == 4 && normals.all { it.dot(z) > .999 }) { "Duplicate or reversed winding: $normals" }
        val wide = x.add(y).normalize().scale(2.5)
        val tall = z.scale(4.75)
        rendered(SupportFace(beam, Vec3.ZERO, wide, wide.add(tall), tall, SupportChart(
            SupportUV(-.5,-1.25), SupportUV(2.0,-1.25), SupportUV(2.0,3.5), SupportUV(-.5,3.5))), true)
        for (reverse in listOf(false,true)) for (n in listOf(y,y.scale(-1.0))) {
            for (r in listOf(.25f, 1.5f, 5f)) {
                straight(r, .0, n, reverse, .1, .0)
                straight(r, .48, n, reverse, .1, .0)
                straight(r, -.48, n, reverse, 1.6, .75)
            }
            straight(1.5f, 1.0, n, reverse, 2.6, .75)
            straight(1.5f, PI / 2, n, reverse, 2.6, .0)
        }
        val bend = (0..4).map { i ->
            val t = i * .05
            val tangent = Vec3(sin(t), 0.0, cos(t))
            val center = Vec3(5 * (1-cos(t)), 3.0, 5*sin(t))
            Frame(i/4f, center, tangent, y.cross(tangent), y, 1.2f + i * .02f)
        }
        val split = WaterslideSectorConfig().apply {
            startAngle = 258f
            repeat(3) { sectors += WaterslideSector(it, SectorMaterial.BLOCK) }
        }
        val faces = SupportGeometry.assemble(Vec3.ZERO, y, listOf(bend to split), .1)
        checkShell(faces); checkBeam(faces,y)
        pick(faces, bracket); pick(faces, beam)
        // The material split at 258° is a real edge in the wall, not a gap.
        val plain = SupportGeometry.assemble(Vec3.ZERO, y, listOf(bend to solid), .1)
        check(faces.size > plain.size)
        fun sides(all: List<SupportFace>) = all.count { it.part == bracket && !it.chart!!.endCap && it.chart!!.a.normal == null }
        check(sides(faces) == sides(plain))
        val oval = FloatArray(SlideProfile.SAMPLES) { 1f + .25f * cos(it * 4 * PI / SlideProfile.SAMPLES).toFloat() }
        val shaped = SupportGeometry.assemble(Vec3.ZERO, y, listOf(bend.map { it.copy(profile = oval) } to solid), .1)
        checkShell(shaped); checkBeam(shaped,y)
        val open = WaterslideSectorConfig().apply { sectors += WaterslideSector(1, SectorMaterial.OPEN) }
        check(SupportGeometry.assemble(Vec3.ZERO, y, listOf(bend to open), .1).isEmpty())
        val joined = SupportGeometry.assemble(Vec3.ZERO, y, listOf(bend to solid,
            bend.map { it.copy(center = it.center.multiply(1.0,1.0,-1.0), tangent = it.tangent.multiply(-1.0,1.0,1.0)) } to solid), .1)
        check(joined.none { f -> f.part == bracket && f.chart!!.endCap && f.points().all { abs(it.z) < 1e-7 } })
        // Both peers may be primary, with opposing tangent/lateral axes at their shared ring.
        val legs = listOf(1.0, -1.0).map { sign ->
            (0..4).map { Frame(it/4f, y.scale(3.0).add(z.scale(it*.25*sign)), z.scale(sign), x.scale(sign), y, 1.5f) } to solid
        }
        val junction = SupportGeometry.assemble(Vec3.ZERO, y, legs, .1)
        check(junction.none { f -> f.part == bracket && f.chart!!.endCap && f.points().all { abs(it.z) < 1e-7 } })
        val shared = HashMap<Pair<Long,Long>,Double>()
        for (f in junction.filter { it.part == bracket && it.chart!!.a.normal != null }) {
            for ((p,uv) in f.points().zip(f.uv())) if (abs(p.z) < 1e-7) {
                val old = shared.putIfAbsent((p.x*1e6).roundToLong() to (p.y*1e6).roundToLong(),uv.u)
                if (old != null) near(old,uv.u)
            }
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        run()
        println("SupportGeometryTest OK")
    }
}
