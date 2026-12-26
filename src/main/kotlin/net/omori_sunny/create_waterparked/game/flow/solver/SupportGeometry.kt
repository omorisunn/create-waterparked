package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import kotlin.math.*

/** Plot-absolute vertices. The same diagonal must be used by rendering and picking. */
data class SupportFace(val part: WaterslideSupportPart,val a: Vec3,val b: Vec3,val c: Vec3,val d: Vec3) {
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
            val normal = u.cross(v).normalize().scale(if (det < 0) -1.0 else 1.0)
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
    private fun Frame.at(angle: Double,extra: Double): Vec3 {
        val radius = Lift.outerRadius(radius.toDouble(),ModConfig.wallThickness().toDouble(),
            wallMultiplier(Math.toDegrees(angle).toFloat()).toDouble())
        return center.add(radial(angle).scale(radius+extra))
    }
    @JvmStatic fun pick(faces: List<SupportFace>,from: Vec3,to: Vec3): SupportHit? =
        faces.asSequence().mapNotNull { it.hit(from,to) }.minByOrNull { it.fraction }

    @JvmStatic fun build(level: Level,be: WaterslideAnchorBlockEntity): List<SupportFace> {
        if (!be.isSupportVisible(beam)) return emptyList()
        val foot = Lift.supportFoot(be.blockPos,be.mountingFace)
        val n = Vec3.atLowerCornerOf(be.mountingFace.normal)
        val faces = ArrayList<SupportFace>()
        val skin = ArrayList<SupportFace>()
        for ((peer,raw) in be.anchorPeerCurvesView.entries.sortedBy { it.key.asLong() }) {
            if (!level.hasChunkAt(peer)) continue
            val bc = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
            val a = bc.bePositions.first; val b = bc.bePositions.second
            val config = (level.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.sectorConfigFor(b) ?: continue
            val base = SlideCurveGeometry.sampleFrames(level,bc,SlideCurveGeometry.radiusAt(level,a),
                SlideCurveGeometry.radiusAt(level,b),.25,false)
            val ring = if (be.blockPos == a) base else base.asReversed()
            val start = ring.firstOrNull() ?: continue
            if (abs(n.dot(start.tangent)) > .999) continue
            val down = atan2(-n.dot(start.up),-n.dot(start.lateral))
            var length = 0.0
            val strip = arrayListOf(start)
            for (i in 1..ring.lastIndex) {
                val p = ring[i-1]; val q = ring[i]; val ds = p.center.distanceTo(q.center)
                if (ds <= 1e-8) continue
                val t = min(1.0,(Lift.BRACKET_LENGTH-length)/ds)
                val tangent = p.tangent.lerp(q.tangent,t).normalize()
                val lat = p.up.lerp(q.up,t).cross(tangent).normalize()
                strip += Frame(p.t,p.center.lerp(q.center,t),tangent,lat,tangent.cross(lat),
                    (p.radius+(q.radius-p.radius)*t).toFloat(),net.omori_sunny.create_waterparked.game.SlideProfile.blendShared(p.profile,q.profile,t.toFloat()))
                length += t*ds
                if (length >= Lift.BRACKET_LENGTH-1e-7) break
            }
            if (strip.size < 2) continue
            val arcs = ArrayList<Pair<Double,Double>>()
            for (placed in WaterslideSectorLayout.place(config)) {
                if (placed.sector.material == SectorMaterial.OPEN) continue
                val width = Math.toRadians((placed.endAngle-placed.startAngle).toDouble())
                val first = unwrap(Math.toRadians(placed.startAngle.toDouble()),down)
                for (turn in -1..1) {
                    val lo = max(first+turn*2*PI,down-PI/3); val hi = min(first+turn*2*PI+width,down+PI/3)
                    if (hi > lo+1e-6) arcs += lo to hi
                }
            }
            for ((lo,hi) in arcs) {
                val steps = ceil((hi-lo)/Math.toRadians(5.0)).toInt().coerceAtLeast(1)
                val inner = Lift.BRACKET_GAP; val outer = inner+Lift.BRACKET_THICKNESS
                for (j in 0 until steps) {
                    val u = lo+(hi-lo)*j/steps; val v = lo+(hi-lo)*(j+1)/steps
                    for (i in 1..strip.lastIndex) {
                        val p = strip[i-1]; val q = strip[i]
                        val outside = SupportFace(bracket,p.at(u,outer),p.at(v,outer),q.at(v,outer),q.at(u,outer))
                        if (listOf(outside.a,outside.b,outside.c,outside.d).any { it.subtract(foot).dot(n) < -1e-5 }) continue
                        faces += outside; skin += outside
                        faces += SupportFace(bracket,p.at(v,inner),p.at(u,inner),q.at(u,inner),q.at(v,inner))
                        if (i == 1) faces += SupportFace(bracket,p.at(u,inner),p.at(v,inner),outside.b,outside.a)
                        if (i == strip.lastIndex) faces += SupportFace(bracket,q.at(v,inner),q.at(u,inner),outside.d,outside.c)
                        if (j == 0 && arcs.none { abs(it.second-lo)<1e-6 }) faces += SupportFace(bracket,p.at(u,inner),outside.a,outside.d,q.at(u,inner))
                        if (j == steps-1 && arcs.none { abs(it.first-hi)<1e-6 }) faces += SupportFace(bracket,p.at(v,inner),q.at(v,inner),outside.c,outside.b)
                    }
                }
            }
        }
        val (x,y) = SlideCurveGeometry.stableFrame(n)
        for (face in skin.sortedBy { it.a.add(it.c).scale(.5).distanceToSqr(foot) }) {
            val target = face.a.add(face.b).add(face.c).add(face.d).scale(.25)
            val axis = target.subtract(foot)
            if (axis.dot(n) <= .01) continue
            for (r in listOf(Lift.BEAM_SIZE/2,.13,.075)) {
                val bottom = listOf(x.add(y),x.subtract(y),x.add(y).scale(-1.0),y.subtract(x)).map { foot.add(it.scale(r)) }
                val top = bottom.mapNotNull { pick(skin,it,it.add(axis.scale(2.0)))?.point }
                if (top.size != 4) continue
                for (i in 0..3) {
                    val j = (i+1)%4
                    faces += SupportFace(beam,bottom[i],top[i],top[j],bottom[j])
                }
                return faces
            }
        }
        return faces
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
