package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import dev.engine_room.flywheel.api.instance.InstancerProvider
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.client.water.render.WetCoverage
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Cross sections exposed at the ends of a tube. Only wall thickness is capped,
 * never a rider's passage. Both renderers use the same clipped angular intervals. */
internal class TubeRims(val start: List<Cut>, val end: List<Cut>) {
    data class Cut(val owner: PlacedSector, val span: PlacedSector = owner) {
        /** A cut inside an existing polygon face lies on its chord. Bending the
         * cut out to the circumcircle would put a spike on every off-grid rim. */
        fun multiplier(angle: Float, sides: Int, profile: FloatArray?): Float {
            fun radius(a: Float) = if (profile==null) 1f else SlideProfile.multiplierAt(profile,a)
            if (owner==span || sides<3) return radius(angle)
            val step = 360f/sides
            val grid = 90f + floor((angle-90f)/step)*step
            val before = WaterslideSectorLayout.normalize(angle-owner.startAngle)
            val after = owner.endAngle-owner.startAngle-before
            val lo = maxOf(.0f,grid,angle-before)
            val hi = minOf(360f,grid+step,angle+after)
            if (angle-lo<=EPS || hi-angle<=EPS) return radius(angle)
            return WetCoverage.wallRay(radius(lo).toDouble(),radius(hi).toDouble(),
                Math.toRadians((angle-lo).toDouble()),Math.toRadians((hi-angle).toDouble())).toFloat()
        }
    }

    fun instantiate(config: WaterslideSectorConfig, frames: List<TubeSegmentFrame>, provider: InstancerProvider,
                    output: MutableList<WaterslideTubeInstance>, ghost: Boolean, mirror: Float, atlas: Float,
                    light: (Boolean, Vec3)->Int) {
        fun add(cuts: List<Cut>, first: Boolean, tip: Vec3, tangent: Vec3, lateral: Vec3,
                radius: Float, profile: FloatArray?) {
            if (cuts.isEmpty()) return
            val packed = light(first, tip)
            for (cap in WaterslideTubeMesh.capModels(config,radius,profile,cuts,first)) {
                val sprite = WaterslideTubeMesh.spriteInfoFor(cap.blockId) ?: continue
                val model = if (ghost) cap.preview else cap.model
                val rim = provider.instancer(WaterslideTubeInstanceType.INSTANCE,model).createInstance()
                rim.setSegment(tip,tip.add(tangent.scale(.001)),tangent,tangent,lateral,lateral,radius,radius)
                rim.wallThickness = ModConfig.wallThickness()
                rim.mirror = mirror
                rim.spriteU0 = sprite[0]; rim.spriteU1 = sprite[1]
                rim.spriteV0 = sprite[2]; rim.spriteV1 = sprite[3]
                rim.texW = sprite[4]; rim.texH = sprite[5]; rim.borderPx = sprite[6]
                rim.waterAtlasUV = atlas
                rim.lightingFrame = if (first) START_LIGHT else END_LIGHT
                if (ghost) rim.color(1f,1f,1f,.35f)
                rim.light(packed).setChanged()
                output += rim
            }
        }
        val a = frames.first()
        val b = frames.last()
        add(start,true,a.prevSpine,a.prevTangent,a.prevLateral,a.prevRadius,a.prevProfile)
        add(end,false,b.currSpine,b.currTangent,b.currLateral,b.currRadius,b.currProfile)
    }

    companion object {
        // Negative frame IDs use one packed light across the entire face.
        const val START_LIGHT = -2
        const val END_LIGHT = -3

        private const val EPS = .001f
        private val open = WaterslideSector(-1,SectorMaterial.OPEN)

        /** Skip collapsed sectors; a gap after fixed-width sectors is open too. */
        fun layout(config: WaterslideSectorConfig): List<PlacedSector> {
            val limit = config.startAngle+360f
            val out = ArrayList<PlacedSector>()
            for (p in WaterslideSectorLayout.place(config)) {
                if (p.startAngle>=limit) break
                val end = min(p.endAngle,limit)
                if (end-p.startAngle>EPS) out += if (end==p.endAngle) p else p.copy(endAngle=end)
            }
            val last = out.lastOrNull()?.endAngle ?: config.startAngle
            if (limit-last>EPS) out += PlacedSector(open,last,limit)
            return out
        }

        inline fun exposed(ownGlass: Boolean, other: WaterslideSector, glass: (ResourceLocation)->Boolean): Boolean {
            val id = other.blockId ?: return true
            return other.material==SectorMaterial.OPEN || !ownGlass && glass(id)
        }

        /** Map the other primary frame onto this one before subtracting its
         * solids. Two primary starts or two primary ends reverse the winding. */
        fun cut(own: List<PlacedSector>, other: List<PlacedSector>, rotation: Float, mirror: Boolean,
                glass: (ResourceLocation)->Boolean): List<Cut> {
            val out = ArrayList<Cut>()
            for (p in own) {
                if (p.sector.material==SectorMaterial.OPEN) continue
                val translucent = glass(p.sector.blockId ?: continue)
                for (q in other) {
                    if (!exposed(translucent,q.sector,glass)) continue
                    val start = rotation + if (mirror) -q.endAngle else q.startAngle
                    val width = q.endAngle-q.startAngle
                    val s = p.startAngle + WaterslideSectorLayout.normalize(start-p.startAngle)
                    // Check both copies, including an arc that wraps through zero.
                    for (turn in 0..1) {
                        val lo = max(p.startAngle,s-360f*turn)
                        val hi = min(p.endAngle,s-360f*turn+width)
                        if (hi-lo>EPS) out += Cut(p,PlacedSector(p.sector,lo,hi))
                    }
                }
            }
            return out
        }

        fun capture(level: Level, curve: BezierConnection, config: WaterslideSectorConfig,
                    frames: List<TubeSegmentFrame>, rails: Boolean): TubeRims {
            val own = layout(config)
            fun end(first: Boolean,tangent: Vec3,lateral: Vec3): List<Cut> {
                val at = if (first) curve.bePositions.first else curve.bePositions.second
                val peer = if (first) curve.bePositions.second else curve.bePositions.first
                val be = level.getBlockEntity(at) as? WaterslideAnchorBlockEntity ?: return emptyList()
                if (be.legCount()==1) return own.filter { it.sector.material!=SectorMaterial.OPEN }.map { Cut(it) }
                val next = be.anchorPeerCurvesView.entries.singleOrNull { it.key!=peer && it.value!=null &&
                    WaterslideTrackMaterials.isWaterslide(it.value) } ?: return emptyList()
                val other = layout(tubeConfig(level,be,next.key))
                if (other.none { exposed(false,it.sector,WaterslideTubeMesh::isTranslucent) }) return emptyList()
                val raw = next.value ?: return emptyList()
                val adjacent = WaterslideRadiusEdit.previewCurve(level,if (raw.isPrimary) raw else raw.secondary())
                val start = adjacent.bePositions.first==at
                val axis = SlideCurveGeometry.TangentSampler(adjacent)
                // Match sampleSegments' lateral sign through vertical bends. We
                // need only the axes, never another copy of the full tube mesh.
                val count = adjacent.getSegmentCount().coerceAtLeast(1)
                var lat = Vec3.ZERO
                for (i in 0..(if (start) 0 else count)) {
                    val t = if (i==0) .0f else if (i==count) 1f else adjacent.getSegmentT(i)
                    val tan = axis(t)
                    val v = if (rails) SlideCurveGeometry.railLateral(adjacent,t,tan,level)
                        else SlideCurveGeometry.stableFrame(tan).first
                    lat = if (v.dot(lat)<.0) v.scale(-1.0) else v
                }
                val up = tangent.cross(lateral).normalize()
                val rotation = Math.toDegrees(atan2(lat.dot(up),lat.dot(lateral))).toFloat()
                return cut(own,other,rotation,first==start,WaterslideTubeMesh::isTranslucent)
            }
            return TubeRims(end(true,frames.first().prevTangent,frames.first().prevLateral),
                end(false,frames.last().currTangent,frames.last().currLateral))
        }
    }
}
