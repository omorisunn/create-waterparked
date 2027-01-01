package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeCells
import net.omori_sunny.create_waterparked.client.flywheel.TubeRims
import net.omori_sunny.create_waterparked.client.flywheel.TubeRing
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalSection
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.solver.SupportFace
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.*
import kotlin.random.Random

internal object PortalApertureChecks {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val frame = PortalFrame(Vec3.ZERO,x,y,z,1.9)

    fun run() {
        val octagon = PortalRim(PortalTransform(frame,frame),8)
        check(octagon.points.size == 8)
        check(abs(radial(octagon.points,PI/8) - 1.9*cos(PI/8)) < 1e-6)
        check(abs(frame.map({ it.scale(2.0).add(40.0,3.0,5.0) }, { it }).radius-3.8) < 1e-7)
        val tangent = Vec3(.003,.999,-.001).normalize()
        SlideCurveGeometry.tubeSection(Vec3.ZERO,tangent,tangent,tangent,x,z,.7f) { center, axis, side, up ->
            check(abs(side.length()-1) < 1e-8 && abs(axis.dot(side)) < 1e-8)
            check(axis.distanceTo(tangent) < 1e-8 && center.distanceTo(tangent.scale(.7)) < 1e-6)
            check(up.distanceTo(axis.cross(side)) < 1e-8)
        }
        segmentFit()
        triangleFit()
        cameraWalls()
        val face = SupportFace(WaterslideSupportPart.BRACKET,Vec3.ZERO,x,y.add(x.scale(1.5)),y)
        for ((p,t) in listOf(.8 to .2, .2 to .8, .5 to .5)) {
            val point = x.scale(p).add(y.scale(t))
            val hit = checkNotNull(face.hit(point.subtract(z),point.add(z)))
            check(abs(hit.along-t) < 1e-8)
        }
        profiles()
        viewports(octagon)
    }

    private fun cameraWalls() {
        // The midpoint of this two-block cubic bends 0.3 blocks away from
        // the chord. Both the profile and the radius vary along the bend.
        val segment = TubeSegmentFrame(Vec3.ZERO,z.scale(2.0),Vec3(.6,.0,.8),Vec3(-.6,.0,.8),y,y,
            1f,2f,FloatArray(SlideProfile.SAMPLES) { .75f },FloatArray(SlideProfile.SAMPLES) { 1.75f })
        val solid = WaterslideSector(1,SectorMaterial.BLOCK)
        val gap = WaterslideSector(2,SectorMaterial.OPEN)
        val closed = PortalCameraWalls.Tube(listOf(segment),listOf(PlacedSector(solid,0f,360f)),8)
        val open = PortalCameraWalls.Tube(listOf(segment),
            listOf(PlacedSector(solid,0f,180f),PlacedSector(gap,180f,360f)),8)
        val eye = z.add(x.scale(.3))
        val right = eye.add(x.scale(4.0))
        val left = eye.subtract(x.scale(4.0))
        val distance = (1.5 - .1) * 1.25 - .13
        check(abs(closed.clip(eye,right,1.0)*4 - distance) < 1e-6)
        check(abs(open.clip(eye,left,1.0)*4 - distance) < 1e-6)
        check(open.clip(eye,right,1.0) == 1.0)
        check(closed.clip(eye,right,.125) == .125)
        // Reuse the same strip from the opposite side of the wall.
        check(abs(closed.clip(right,eye,1.0)*4 - (4-distance)) < 1e-6)

        val straight = TubeSegmentFrame(Vec3.ZERO,z.scale(2.0),z,z,x,x,1f,1f,null,null)
        val half = PlacedSector(solid,0f,180f)
        val ends = TubeRims(emptyList(),listOf(TubeRims.Cut(half)))
        val rim = PortalCameraWalls.Tube(listOf(straight),listOf(half,PlacedSector(gap,180f,360f)),8,ends)
        val lip = y.scale(.94).add(z)
        check(abs(rim.clip(lip,lip.add(z.scale(2.0)),1.0)-.5)<1e-6)
        check(abs(rim.clip(lip.add(z.scale(2.0)),lip,1.0)-.5)<1e-6)
        check(rim.clip(z,z.scale(3.0),1.0)==1.0)
        check(rim.clip(z.subtract(y.scale(.94)),z.scale(3.0).subtract(y.scale(.94)),1.0)==1.0)
        val edge = x.scale(.94).add(z)
        check(abs(rim.clip(edge.add(y),edge.subtract(y),1.0)-.5)<1e-6)
    }

    /** Independent ray/edge test on the completed polygon. */
    private fun radial(points: List<PortalRim.Point>, radians: Double): Double {
        val dx = cos(radians)
        val dy = sin(radians)
        var a = points.last()
        for (b in points) {
            val u = a.x*dy-a.y*dx
            val v = b.x*dy-b.y*dx
            if (u >= 0 && v < 0) {
                val t = u/(u-v)
                return (a.x + (b.x-a.x)*t)*dx + (a.y + (b.y-a.y)*t)*dy
            }
            a = b
        }
        error("missing radial interval")
    }

    private fun segmentFit() {
        val random = Random(182618)
        repeat(256) {
            val origin = Vec3(12_345_678.0,20.0,-3_456_789.0)
            val end = origin.add(.12+random.nextDouble(),random.nextDouble()-1.0,.5)
            val a = Vec3(.001,1.0,-.05).normalize()
            val b = Vec3(random.nextDouble(),-.25,1.0).normalize()
            val chord = end.distanceTo(origin)
            val p = origin.add(a.scale(chord/3))
            val q = end.subtract(b.scale(chord/3))
            val t = random.nextFloat()
            val f = t.toDouble()
            // Independent de Casteljau construction, also checking large plot coordinates.
            val middle = p.lerp(q,f)
            val left = origin.lerp(p,f).lerp(middle,f)
            val right = middle.lerp(q.lerp(end,f),f)
            SlideCurveGeometry.tubeSection(origin,end,a,b,x,z,t) { center, axis, side, up ->
                check(center.distanceTo(left.lerp(right,f)) < 2e-8)
                check(axis.distanceTo(right.subtract(left).normalize()) < 1e-6)
                check(abs(axis.dot(side)) < 1e-8 && abs(up.dot(side)) < 1e-8)
                check(up.distanceTo(axis.cross(side)) < 1e-8)
            }
        }
    }

    /** Cast independent rays at the renderer's two world-space triangles.
     * Even in a changing oval the silhouette includes the diagonal AC. */
    private fun triangleFit() {
        val origin = Vec3(12_345_678.0,20.0,-3_456_789.0)
        val tangent = Vec3(.18,.02,1.0).normalize()
        val side = Vec3(1.0,.18,-.1836).normalize()
        val oval = FloatArray(SlideProfile.SAMPLES) { 1f+.1f*cos(4*PI*it/SlideProfile.SAMPLES).toFloat() }
        val a = Frame(0f,origin,z,x,y,1f,SlideProfile.CIRCLE)
        val b = Frame(1f,origin.add(.045,.005,.498),tangent,side,tangent.cross(side),1.1f,oval)
        val segment = TubeSegmentFrame(a.center,b.center,a.tangent,b.tangent,a.lateral,b.lateral,
            a.radius,b.radius,a.profile,b.profile)
        val rings = (0..4).map { TubeRing.at(segment,it/4f) }
        val layout = WaterslideSectorConfig().apply {
            startAngle = 27.25f
            sectors.add(WaterslideSector(0,SectorMaterial.OPEN))
            sectors.add(WaterslideSector(1,SectorMaterial.BLOCK))
        }
        fun site(t: Float): PortalFrame {
            val at = TubeRing.at(segment,t)
            val f = PortalFrame(at.spine,at.lateral,at.faceUp,at.lateral.cross(at.faceUp),
                at.radius-.1,SlideProfile.blendShared(a.profile,b.profile,t),layout)
            f.wall = PortalSection.cut(f,a,b,t)
            return f
        }
        check(PortalSection.cut(frame,a,a.copy(t=1f,center=a.center.add(z),radius=2f),.35f) == null)
        for (sides in listOf(5,8,16,32)) {
            val mesh = ArrayList<SupportFace>()
            for (sector in WaterslideSectorLayout.place(layout)) {
                TubeCells.visit(WaterslideSectorLayout.normalize(sector.startAngle),sector.endAngle-sector.startAngle,
                    sides) { lo,hi,_,_,_,_ ->
                    fun p(k: Int,d: Float): Vec3 {
                        val angle = Math.toRadians(d.toDouble())
                        return rings[k].point(cos(angle).toFloat(),sin(angle).toFloat(),d,true,.1f)
                    }
                    for (k in 0..3) mesh.add(SupportFace(WaterslideSupportPart.BRACKET,
                        p(k,lo),p(k+1,lo),p(k+1,hi),p(k,hi)))
                }
            }
            for (k in 0..8) {
                val p = site(k/8f)
                check((p.wall == null) == (k%2 == 0))
                val points = PortalRim.ring(p,sides).values.toList()
                if (p.wall != null) check(points.size >= sides*2)
                val moved = p.map({ v -> Vec3(v.z,v.y,-v.x).scale(1.5) }, { v -> Vec3(v.z,v.y,-v.x) })
                check(p.wall === moved.wall)
                val mirrored = PortalRim.ring(moved,sides,true).values.toList()
                repeat(128) {
                    val angle = (it+.35)*PI/64
                    val to = p.center.add(p.offset(2*cos(angle),2*sin(angle)))
                    val hit = mesh.mapNotNull { it.hit(p.center,to) }.minOf { it.fraction } * 2
                    val r = radial(points,angle)
                    check(abs(r-hit)<2e-6) { "Portal off wall: grid $sides, step $k, angle $angle, $r != $hit" }
                    check(abs(radial(mirrored,PI-angle) - 1.5*hit)<4e-6)
                }
            }
        }
        val from = site(.125f)
        val to = site(.875f)
        val rim = PortalRim(PortalTransform(from,to,true),8)
        val entry = PortalRim.ring(from,8).values.toList()
        val exit = PortalRim.ring(to,8,true).values.toList()
        repeat(256) {
            val angle = (it+.7)*PI/128
            check(abs(radial(rim.points,angle) - min(radial(entry,angle),radial(exit,angle))) < 1e-6)
        }
        from.wall = null
        check(!rim.matches(PortalTransform(from,to,true),8))
    }

    private fun profiles() {
        val random = Random(6721)
        for (sides in 3..32) for (reverse in listOf(true,false)) {
            val layout = WaterslideSectorConfig().apply {
                startAngle = 17.25f
                sectors.add(WaterslideSector(1,SectorMaterial.OPEN))
                sectors.add(WaterslideSector(2,SectorMaterial.BLOCK))
            }
            fun shape() = FloatArray(SlideProfile.SAMPLES) { .65f + random.nextFloat()*.8f }
            val a = PortalFrame(Vec3.ZERO,x,y,z,1.9,shape(),layout)
            val b = PortalFrame(z,x,y,z,1.8,shape())
            val map = PortalTransform(a,b,reverse)
            val rim = PortalRim(map,sides)
            val entry = PortalRim.ring(a,sides).values.toList()
            val exit = PortalRim.ring(b,sides).values.toList()
            check(rim.matches(map,sides) && !rim.matches(map,sides+1))
            repeat(256) {
                val angle = (it+.25)*PI/128
                val limit = min(radial(entry,angle),radial(exit,if (reverse) PI-angle else angle))
                check(abs(radial(rim.points,angle)-limit) < 2e-5) { "$sides $reverse $angle" }
            }
            layout.startAngle++
            check(!rim.matches(map,sides))
            layout.startAngle--
            check(rim.matches(map,sides))
            checkNotNull(b.profile)[4] = .4f
            check(!rim.matches(map,sides))
        }
    }

    private fun viewports(rim: PortalRim) {
        val random = Random(7713)
        val p = Matrix4f().perspective(1.2f,1.778f,.05f,256f)
        check(PortalWindow.project(frame,rim.points,p,z.reverse(),960,540,false) == null)
        check(PortalWindow.project(frame,rim.points,p,x.scale(24.0).add(z),960,540,true) == null)
        check(PortalWindow.project(frame,rim.points,p,z,960,540,false)?.tier == 8)
        check(PortalWindow.project(frame,rim.points,p,z.scale(40.0),960,540,false)?.tier == 1)
        check(PortalWindow.project(frame,rim.points,p,z.scale(40.0),960,540,true)?.tier == 2)
        check(PortalWindow.project(frame,rim.points,p,z.scale(40.0),854,480,true)?.tier == 4)
        check(PortalWindow.project(frame,rim.points,p,z.scale(40.0),400,720,true)?.tier == 4)
        // Nested ordinary passes crop repeatedly. Verify the exact pixel
        // centre of every doorway, including odd windows and portrait mode.
        for ((initialWidth,initialHeight) in listOf(853 to 481, 409 to 721, 1933 to 1087)) {
            var width = initialWidth
            var height = initialHeight
            var projection = Matrix4f(p)
            var area = PortalWindow.Bounds(-1f,-1f,1f,1f)
            var offsetX = 0f
            var offsetY = 0f
            for (depth in 1..8) {
                val eye = Vec3(.21*depth, -.12*depth, 4.0*depth)
                val window = checkNotNull(PortalWindow.project(frame,rim.points,projection,eye,width,height,false))
                val w = PortalWindow.nestedDimension(width,window.tier)
                val h = PortalWindow.nestedDimension(height,window.tier)
                val crop = window.crop(width,height,w,h)
                check(w in 1..width && h in 1..height)
                offsetX += (width-w-w*crop.shiftX)*.5f
                offsetY += (height-h-h*crop.shiftY)*.5f
                check(abs(offsetX-kotlin.math.round(offsetX)) < .001f && abs(offsetY-kotlin.math.round(offsetY)) < .001f)
                area = checkNotNull(area.intersect(window.bounds,width,height)).crop(crop)
                projection = crop.projection(projection)
                for (point in rim.points) {
                    val pos = Vector4f((point.x-eye.x).toFloat(),(point.y-eye.y).toFloat(),-eye.z.toFloat(),1f)
                    val root = p.transform(Vector4f(pos))
                    val sub = projection.transform(pos)
                    check(abs((root.x/root.w+1)*initialWidth*.5f - (sub.x/sub.w+1)*w*.5f - offsetX) < .001f)
                    check(abs((root.y/root.w+1)*initialHeight*.5f - (sub.y/sub.w+1)*h*.5f - offsetY) < .001f)
                    check(abs(sub.x) <= sub.w*1.00001f && abs(sub.y) <= sub.w*1.00001f)
                }
                width = w
                height = h
            }
            check(width*height < initialWidth*initialHeight/8)
        }
        val budget = PortalWindow.Budget()
        check(budget.select(1,0) == 1 && budget.select(8,1) == 8)
        check(budget.select(2,2) == 8 && budget.select(2,500_000_002) == 2)
        repeat(512) {
            val width = random.nextInt(401,2561)
            val height = random.nextInt(300,1441)
            val eye = z.scale(random.nextDouble(.01,65.0))
            val vp = Matrix4f(p).rotateZ(random.nextFloat()).rotateY(random.nextFloat()*1.8f-.9f)
            val shader = random.nextBoolean()
            val screen = PortalWindow.project(frame,rim.points,vp,eye,width,height,shader)
            for (point in rim.points) {
                val v = Vector4f(point.x.toFloat(),point.y.toFloat(),-eye.z.toFloat(),1f)
                val main = vp.transform(Vector4f(v))
                if (abs(main.x)>main.w || abs(main.y)>main.w) continue
                val tier = checkNotNull(screen).tier
                val w = PortalWindow.dimension(width,tier)
                val h = PortalWindow.dimension(height,tier)
                val crop = screen.crop(width,height,w,h)
                if (shader) check(crop.shiftX==0f && crop.shiftY==0f)
                val result = crop.projection(vp).transform(v)
                check(abs(result.x/result.w) <= 1.00001f && abs(result.y/result.w) <= 1.00001f)
                check(abs(result.x/result.w - (main.x/main.w*crop.scaleX + crop.shiftX)) < 2e-6f)
                check(abs(result.y/result.w - (main.y/main.w*crop.scaleY + crop.shiftY)) < 2e-6f)
                check(abs(result.z-main.z) < 1e-5 && abs(result.w-main.w)<1e-5)
            }
        }
    }
}
