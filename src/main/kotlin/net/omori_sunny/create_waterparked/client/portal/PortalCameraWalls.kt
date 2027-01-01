package net.omori_sunny.create_waterparked.client.portal

import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import net.minecraft.client.Minecraft
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.TubeRims
import net.omori_sunny.create_waterparked.client.flywheel.tubeConfig
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.flow.solver.SupportFace
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.sin

/** The zoom tests in Camera see solid blocks, but a slide wall is a mesh.
 * Clip the boom against actual rendered facets on each leg. Keep gaps open. */
internal object PortalCameraWalls {
    private val meshes = WeakHashMap<Any,Tube>()
    private const val MARGIN = .13

    internal class Tube(private val segments: List<TubeSegmentFrame>, private val sectors: List<PlacedSector>,
                        val sides: Int, private val rims: TubeRims? = null,
                        val thickness: Float = .1f, val revision: Long = 0L) {
        private val strips = arrayOfNulls<List<SupportFace>>(segments.size)
        // The cubic is inside its control hull. Both handles have length
        // chord/3. Radius and profile can peak at opposite ends of a taper.
        private val bounds = Array(segments.size) { i ->
            val s = segments[i]
            val handle = s.prevSpine.distanceTo(s.currSpine) / 3.0
            val multiplier = maxOf(s.prevProfile?.maxOrNull() ?: 1f, s.currProfile?.maxOrNull() ?: 1f)
            AABB(s.prevSpine,s.currSpine).inflate(handle + multiplier * (maxOf(s.prevRadius,s.currRadius)+thickness))
        }

        private fun TubeRing.vertex(deg: Float, outer: Boolean = false): Vec3 {
            val radians = Math.toRadians(deg.toDouble())
            val surface = point(cos(radians).toFloat(),sin(radians).toFloat(),deg,!outer,thickness)
            if (outer) return surface
            val radius = spine.distanceTo(surface)
            return if (radius <= .01) surface else spine.lerp(surface, maxOf(.01,radius - MARGIN)/radius)
        }

        private fun faces(i: Int): List<SupportFace> {
            strips[i]?.let { return it }
            // Use the very same five rings as the wall shader and portal
            // cut. Only build triangles on spans approached by a camera.
            val steps = TubePolygon.LENGTH_SUBDIVISIONS
            val rings = Array(steps + 1) { TubeRing.at(segments[i],it.toFloat()/steps) }
            val faces = ArrayList<SupportFace>(steps * sides)
            fun side(deg: Float) {
                for (k in 1..steps) {
                    val a = rings[k-1]; val b = rings[k]
                    faces.add(SupportFace(WaterslideSupportPart.BRACKET,a.vertex(deg),b.vertex(deg),
                        b.vertex(deg,true),a.vertex(deg,true)))
                }
            }
            for ((index,sector) in sectors.withIndex()) {
                if (sector.sector.material == SectorMaterial.OPEN) continue
                TubeCells.visit(WaterslideSectorLayout.normalize(sector.startAngle),
                    sector.endAngle-sector.startAngle,sides) { lo,hi,_,_,_,_ ->
                    var a = rings[0].vertex(lo)
                    var d = rings[0].vertex(hi)
                    for (k in 1..steps) {
                        val b = rings[k].vertex(lo)
                        val c = rings[k].vertex(hi)
                        faces.add(SupportFace(WaterslideSupportPart.BRACKET,a,b,c,d))
                        a = b
                        d = c
                    }
                }
                if (sectors[(index+sectors.size-1)%sectors.size].sector.material==SectorMaterial.OPEN)
                    side(sector.startAngle)
                if (sectors[(index+1)%sectors.size].sector.material==SectorMaterial.OPEN)
                    side(sector.endAngle)
            }
            fun cap(cuts: List<TubeRims.Cut>, r: TubeRing, profile: FloatArray?) {
                for (cut in cuts) {
                    val span = cut.span
                    fun vertex(deg: Float, outer: Boolean): Vec3 {
                        val angle = Math.toRadians(deg.toDouble())
                        val m = cut.multiplier(deg,sides,profile)
                        val inner = r.radius-WaterslideTubeMesh.BASE_WALL
                        val size = if (outer) (inner+thickness)*m.toDouble() else maxOf(.01,inner*m-MARGIN)
                        return r.spine.add(r.lateral.scale(cos(angle)*size)).add(r.faceUp.scale(sin(angle)*size))
                    }
                    TubeCells.visit(WaterslideSectorLayout.normalize(span.startAngle),
                        span.endAngle-span.startAngle,sides) { lo,hi,_,_,_,_ ->
                        faces.add(SupportFace(WaterslideSupportPart.BRACKET,vertex(lo,false),vertex(hi,false),
                            vertex(hi,true),vertex(lo,true)))
                    }
                }
            }
            if (rims!=null && i==0) cap(rims.start,rings.first(),segments[i].prevProfile)
            if (rims!=null && i==segments.lastIndex) cap(rims.end,rings.last(),segments[i].currProfile)
            strips[i] = faces
            return faces
        }

        fun clip(from: Vec3, to: Vec3, limit: Double): Double {
            val box = AABB(from,to).inflate(.001)
            var nearest = limit
            for (i in bounds.indices) {
                if (!bounds[i].intersects(box)) continue
                for (face in faces(i)) {
                    val hit = face.hit(from,to) ?: continue
                    nearest = minOf(nearest,hit.fraction)
                }
            }
            return nearest
        }
    }

    fun clip(from: Vec3, to: Vec3): Vec3 {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return to
        val sites = PortalViews.tubes.values
        if (sites.isEmpty()) return to
        val pt = mc.timer.getGameTimeDeltaPartialTick(false)
        val sides = WaterslideTubeMesh.crossSections()
        var fraction = 1.0
        for (end in sites) {
            val pose = Space.renderPoseForAnchor(level,end.a,pt)
            val a = Space.toPlotLocal(pose,from)
            val b = Space.toPlotLocal(pose,to)
            val anchor = level.getBlockEntity(end.a) as? WaterslideAnchorBlockEntity ?: continue
            val bounds = AABB(a,b).inflate(.001)
            if (!anchor.getRenderBoundingBox().intersects(bounds)) continue
            // A stationary flow snapshot is a cache key only. Its 0.5-block
            // physics samples do not include the renderer's banking and exact
            // profile cuts. A moving plot gets fresh local axes each tick.
            val water = if (pose == null) WaterFlowSimulation.resultFor(level,end.curve) else null
            val key = water?.geometry ?: end
            val revision = water?.field?.geometryRev ?: 0L
            val thickness = ModConfig.wallThickness()
            var tube = meshes[key]
            if (tube == null || tube.sides != sides || tube.revision != revision || tube.thickness != thickness) {
                val segments = WaterslideTubeMesh.sampleSegments(level,end.curve,anchor.radius,
                    SlideCurveGeometry.radiusAt(level,end.b),Vec3.ZERO,pose != null)
                val config = tubeConfig(level,anchor,end.b)
                val rims = TubeRims.capture(level,end.curve,config,segments,pose!=null)
                tube = Tube(segments,TubeRims.layout(config),sides,rims,thickness,revision)
                meshes[key] = tube
            }
            fraction = tube.clip(a,b,fraction)
        }
        return if (fraction == 1.0) to else from.lerp(to,fraction)
    }
}
