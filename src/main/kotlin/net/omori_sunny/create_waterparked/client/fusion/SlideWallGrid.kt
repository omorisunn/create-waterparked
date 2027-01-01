package net.omori_sunny.create_waterparked.client.fusion

import net.omori_sunny.create_waterparked.client.flywheel.TubeLighting

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.instance.InstancerProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.*
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh as Mesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame as Frame
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.V
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import java.util.TreeSet
import kotlin.math.*

/** Geometry in the tube vertex shader's frame coordinates. One list per frame/layer, not per tile. */
internal object SlideWallGrid {
    class Patch(val frame: Int, val glass: Boolean, val vertices: List<V>)
    private class Ring(val lat: Vec3, val up: Vec3, val placed: List<PlacedSector>) {
        fun material(direction: Vec3): ResourceLocation? {
            val angle = Math.toDegrees(atan2(direction.dot(up),direction.dot(lat))).toFloat()
            return WaterslideSectorLayout.sectorAt(placed,angle)?.sector?.takeUnless { it.material == SectorMaterial.OPEN }?.blockId
        }
    }
    private fun ring(level: Level?, bc: BezierConnection, at: BlockPos, peer: BlockPos, tangent: Vec3): Ring? {
        if (level == null || !level.hasChunkAt(at)) return null
        val anchor = level.getBlockEntity(at) as? WaterslideAnchorBlockEntity ?: return null
        val next = anchor.anchorPeerCurvesView.entries.singleOrNull { it.key != peer && it.value != null && WaterslideTrackMaterials.isWaterslide(it.value) } ?: return null
        val other = if (next.value.isPrimary) next.value else next.value.secondary()
        if (!level.hasChunkAt(next.key) || other.bePositions.first == bc.bePositions.first && other.bePositions.second == bc.bePositions.second) return null
        val space = SlideSpace.ofLevelAndSub(level,at)
        if (space != SlideSpace.ofLevelAndSub(level,peer) || space != SlideSpace.ofLevelAndSub(level,next.key)) return null
        val first = other.bePositions.first == at
        val hereFirst = bc.bePositions.first == at
        val center = bc.getPosition(if (hereFirst) 0.0 else 1.0)
        if (center.distanceToSqr(other.getPosition(if (first) 0.0 else 1.0)) > 1e-6) return null
        val frames = Mesh.sampleSegments(level,other,anchor.radius,anchor.radius,Vec3.atLowerCornerOf(at),space is SlideSpace.SubLevel)
        if (frames.isEmpty()) return null
        val tan = if (first) frames.first().prevTangent else frames.last().currTangent
        val lat = if (first) frames.first().prevLateral else frames.last().currLateral
        if (tan.dot(tangent) * (if (first == hereFirst) -1 else 1) < .995) return null
        return Ring(lat,tan.cross(lat).normalize(),WaterslideSectorLayout.place(anchor.sectorConfigFor(next.key)))
    }
    private fun at(prefix: DoubleArray, x: Double): Double {
        val index = prefix.binarySearch(x)
        if (index >= 0) return index.toDouble()
        val j = (-index-1).coerceIn(1,prefix.lastIndex)
        return j-1 + ((x-prefix[j-1])/(prefix[j]-prefix[j-1]).coerceAtLeast(1e-12)).coerceIn(0.0,1.0)
    }
    private fun axisCuts(a: Double,b: Double,half: Boolean): TreeSet<Double> {
        val out = sortedSetOf(a,b)
        val step = if (half) .5 else 1.0
        var n = (floor(a/step)+1)*step
        while (n < b-1e-6) { if (n > a+1e-6) out += n; n += step }
        return out
    }
    private fun longitudinal(f: Frame,a: Double,b: Double): DoubleArray {
        val h = f.prevSpine.distanceTo(f.currSpine)/3
        val x = f.prevTangent.scale(h); val z = f.currTangent.scale(h)
        val y = f.currSpine.subtract(f.prevSpine).subtract(x).subtract(z)
        val out = DoubleArray(9)
        fun speed(t: Double) = x.scale((1-t)*(1-t)).add(y.scale(2*t*(1-t))).add(z.scale(t*t)).length()
        for (i in 1..8) out[i] = out[i-1]+speed(i/8.0)+speed((i-1)/8.0)
        for (i in out.indices) out[i] = a+(b-a)*out[i]/out.last().coerceAtLeast(1e-9)
        return out
    }
    fun build(level: Level?, bc: BezierConnection, cfg: WaterslideSectorConfig, frames: List<Frame>, arcs: FloatArray): List<Patch> {
        if (frames.isEmpty()) return emptyList()
        val placed = WaterslideSectorLayout.place(cfg)
        val connected = placed.mapNotNull { p ->
            val id = p.sector.blockId?.takeIf { p.sector.material != SectorMaterial.OPEN } ?: return@mapNotNull null
            val tiles = Mesh.spriteFor(id)?.let(FusionCompat::tiles) ?: return@mapNotNull null
            id to tiles
        }.toMap()
        if (connected.isEmpty()) return emptyList()
        val first = frames.first(); val last = frames.last()
        val a = bc.bePositions.first; val b = bc.bePositions.second
        val top = ring(level,bc,a,b,first.prevTangent); val bottom = ring(level,bc,b,a,last.currTangent)
        val cuts = Mesh.crossSections().coerceAtLeast(3)
        val radius = (first.prevRadius+last.currRadius)*.5
        val profile = frames[frames.size/2].midProfile
        val prefix = DoubleArray(cuts+1)
        fun xy(deg: Double, shape: FloatArray?): Vec3 {
            val mult = if (shape == null) 1.0 else SlideProfile.multiplierAt(shape,deg.toFloat()).toDouble()
            val rad = Math.toRadians(deg)
            return Vec3(cos(rad)*mult,sin(rad)*mult,0.0)
        }
        fun angle(i: Double) = 90.0 + 360.0*i/cuts
        for (i in 1..cuts) prefix[i] = prefix[i-1]+radius*xy(angle(i.toDouble()),profile).distanceTo(xy(angle(i-1.0),profile))
        val perimeter = prefix.last(); val length = arcs.last().toDouble()
        if (perimeter <= 0 || length <= 0) return emptyList()
        fun toU(deg: Float): Double {
            val raw = WaterslideSectorLayout.normalize(deg-90f)*cuts/360.0
            val i = floor(raw).toInt().coerceIn(0,cuts-1)
            return prefix[i]+(raw-i)*(prefix[i+1]-prefix[i])
        }
        fun dir(u: Double,lat: Vec3,tan: Vec3): Vec3 {
            val rad = Math.toRadians(angle(at(prefix,((u%perimeter)+perimeter)%perimeter)))
            return lat.scale(cos(rad)).add(tan.cross(lat).scale(sin(rad)))
        }
        fun material(u: Double) = WaterslideSectorLayout.sectorAt(placed,angle(at(prefix,((u%perimeter)+perimeter)%perimeter)).toFloat())
            ?.sector?.takeUnless { it.material == SectorMaterial.OPEN }?.blockId
        val half = connected.values.any { it.layout == FusionLayout.PIECED }
        val boundaries = axisCuts(0.0,perimeter,false)
        for (p in placed) if (material(toU(p.startAngle)-1e-5) != material(toU(p.startAngle)+1e-5)) boundaries.add(toU(p.startAngle))
        for (p in placed) if (material(toU(p.endAngle)-1e-5) != material(toU(p.endAngle)+1e-5)) boundaries.add(toU(p.endAngle))
        val uCuts = axisCuts(0.0,perimeter,half)
        uCuts.addAll(boundaries); prefix.forEach(uCuts::add)
        fun cutNeighbor(ring: Ring?,lat: Vec3,tan: Vec3) {
            if (ring == null) return
            val up = tan.cross(lat)
            fun cut(deg: Float) {
                val rad = Math.toRadians(deg.toDouble())
                val axis = ring.lat.scale(cos(rad)).add(ring.up.scale(sin(rad)))
                val mapped = Math.toDegrees(atan2(axis.dot(up),axis.dot(lat))).toFloat()
                uCuts.add(toU(mapped))
            }
            for (p in ring.placed) { cut(p.startAngle); cut(p.endAngle) }
        }
        cutNeighbor(top,first.prevLateral,first.prevTangent)
        cutNeighbor(bottom,last.currLateral,last.currTangent)
        if (half) for ((left,right) in boundaries.zipWithNext()) {
            if (right-left > .5) { uCuts += left+.5; uCuts += right-.5 }
        }
        val out = ArrayList<Patch>()
        for (fi in frames.indices) {
            val f = frames[fi]; val start = arcs[fi].toDouble(); val end = arcs[fi+1].toDouble()
            if (end <= start) continue
            val ts = longitudinal(f,start,end)
            val vCuts = axisCuts(start,end,half)
            if (half && length-.5 > start && length-.5 < end) vCuts += length-.5
            for (i in 1..3) vCuts += ts[2*i]
            val layers = HashMap<Boolean,ArrayList<V>>()
            for ((u0,u1) in uCuts.zipWithNext()) {
                if (u1-u0 < 1e-6) continue
                val u = (u0+u1)*.5
                val id = material(u) ?: continue
                val tiles = connected[id] ?: continue
                val left = boundaries.floor(u)-1e-5; val right = boundaries.ceiling(u)+1e-5
                val l = material(left)==id; val r = material(right)==id
                val deg0 = angle(at(prefix,u0)); val deg1 = angle(at(prefix,u1))
                val mid = xy((deg0+deg1)*.5,null)
                val glass = tiles.translucent || Mesh.isTranslucent(id)
                val verts = layers.getOrPut(glass) { ArrayList() }
                for ((v0,v1) in vCuts.zipWithNext()) {
                    if (v1-v0 < 1e-6) continue
                    val v = (v0+v1)*.5
                    fun t(x: Double) = v >= 1.0 || top?.material(dir(x,first.prevLateral,first.prevTangent)) == id
                    fun btm(x: Double) = floor(v)+1 < length-1e-6 || bottom?.material(dir(x,last.currLateral,last.currTangent)) == id
                    val mask = (if (t(u)) 1 else 0) or (if (r) 4 else 0) or (if (btm(u)) 16 else 0) or (if (l) 64 else 0) or
                        (if (t(right)) 2 else 0) or (if (btm(right)) 8 else 0) or (if (btm(left)) 32 else 0) or (if (t(left)) 128 else 0)
                    val shiftU = when {
                        !r && l -> 1-boundaries.ceiling(u)
                        !l && r -> -boundaries.floor(u)
                        else -> -floor(u)
                    }
                    val shiftV = if (!btm(u) && v >= 1) 1-length else -floor(v)
                    val q = (if (u+shiftU >= .5) 1 else 0)+(if (v+shiftV >= .5) 2 else 0)
                    val rect = tiles.tiles[tiles.layout.tile(mask,q)] ?: continue
                    fun point(rightSide: Boolean, lower: Boolean, inner: Boolean) {
                        val s = if (lower) v1 else v0
                        val ratio = (at(ts,s)/8).toFloat()
                        val p = xy(if (rightSide) deg1 else deg0,SlideProfile.blend(f.prevProfile,f.currProfile,ratio))
                        val sign = if (inner) -1 else 1
                        val uu = (if (rightSide) u1 else u0)+shiftU
                        val vv = s+shiftV
                        verts.add(V(p.x.toFloat(),p.y.toFloat(),ratio*.5f,1f,1f,1f,1f,rect.u(uu.toFloat()),rect.v(vv.toFloat()),
                            OverlayTexture.NO_OVERLAY,0,mid.x.toFloat()*sign,mid.y.toFloat()*sign,0f))
                    }
                    point(false,false,true); point(false,true,true); point(true,true,true); point(true,false,true)
                    point(false,false,false); point(true,false,false); point(true,true,false); point(false,true,false)
                }
            }
            for ((glass,vertices) in layers) if (vertices.isNotEmpty()) out += Patch(fi,glass,vertices)
        }
        return out
    }
    fun instantiate(patches: List<Patch>, frames: List<Frame>, provider: InstancerProvider,
                    out: MutableList<WaterslideTubeInstance>, ghost: Boolean, lighting: TubeLighting) {
        for (p in patches) {
            val f = frames[p.frame]
            val model = Mesh.connectedModel(p.vertices,p.glass,ghost)
            val inst = provider.instancer(WaterslideTubeInstanceType.INSTANCE,model).createInstance()
            out.add(inst)
            inst.setSegment(f.prevSpine,f.currSpine,f.prevTangent,f.currTangent,f.prevLateral,f.currLateral,f.prevRadius,f.currRadius)
            inst.wallThickness = ModConfig.wallThickness()
            inst.lightSegment(p.frame, lighting)
            if (ghost) inst.color(1f,1f,1f,.35f)
            inst.setChanged()
        }
    }
}
