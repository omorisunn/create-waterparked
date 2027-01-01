package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalAccess
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.flow.api.ArcSpan
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector4f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.random.Random

object PortalProjectionTest {
    private val x = Vec3(1.0, .0, .0)
    private val y = Vec3(.0, 1.0, .0)
    private val z = Vec3(.0, .0, 1.0)
    private val a = PortalFrame(Vec3(2.5e7,64.0,-2.5e7),x.reverse(),y,z.reverse(),2.0)
    private val b = PortalFrame(Vec3(-2.5e7,90.0,2.5e7),z.reverse(),y,x,2.0)

    private fun Vec3.vertex() = Vector4f(x.toFloat(),y.toFloat(),z.toFloat(),1f)

    private fun stepBoundary() {
        val map = PortalTransform(a, b)
        for (side in listOf(-1.0, 1.0)) {
            fun point(depth: Double) = a.center.add(a.normal.scale(depth * side))
            for (depth in listOf(-5e-9, .0, 5e-9)) {
                val end = point(depth)
                check(map.crossing(point(-.11), end) == 1.0)
                check(map.crossing(end, point(.11)) == null)
                check(map.crossing(point(-.11).add(y.scale(2.1)), end.add(y.scale(2.1))) == null)
            }
            check(map.crossing(point(-.11), point(-2e-8)) == null)
            check(map.crossing(point(-.125), point(.125)) == .5)
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        stepBoundary()
        oneWayViews()
        for (flipped in listOf(false,true)) for (side in listOf(-1.0,1.0)) {
            val tx = PortalTransform(a,b,flipped)
            val entrance = a.center.add(a.offset(.4,.2))
            val exit = tx.point(entrance)
            val before = entrance.add(a.normal.scale(side * .015))
            val approaching = checkNotNull(PortalProjection.stableEye(tx,entrance,before))
            check(a.depth(approaching)*side > .0)
            val arriving = checkNotNull(PortalProjection.stableEye(tx.inverse(),exit,before))
            check(b.depth(arriving)*side*tx.sign < .0)
            check(PortalProjection.stableEye(tx,entrance,null) == null)
            check(PortalProjection.stableEye(tx,before,entrance) === before)
        }
        val random = Random(89241)
        repeat(512) { i ->
            val direction = if (i%2==0) 1.0 else -1.0
            val map = PortalTransform(a,b,i%4<2)
            val eye = a.center.add(z.scale(direction*random.nextDouble(1.1,20.0)))
            val camera = Matrix4f().rotateXYZ(random.nextFloat()-.5f,random.nextFloat()-.5f,
                random.nextFloat()-.5f).rotateY(if (direction > 0) 0f else Math.PI.toFloat())
            val view = PortalProjection.view(camera,Quaternionf(map.rotation()))
            val p = Matrix4f().perspective(.82f+random.nextFloat(),1.78f,.05f,512f)
                .translate(.01f,-.02f,.0f).rotateZ(random.nextFloat()*.15f)
            val clipped = checkNotNull(PortalProjection.clipped(p,view,map,eye))
            val frustum = PortalProjection.frustum(view, clipped, map.point(eye))
            val aa = checkNotNull(PortalProjection.clipped(p,view,map,eye,540))
            for (d in listOf(-.1,.0,.1)) {
                val point = a.center.add(a.offset(.2,-.2,d*direction))
                val left = p.transform(camera.transform(point.subtract(eye).vertex()))
                val local = view.transform(map.point(point).subtract(map.point(eye)).vertex())
                val right = clipped.transform(Vector4f(local))
                val filtered = aa.transform(Vector4f(local))
                val box = AABB.ofSize(map.point(point), .01, .01, .01)
                if (d < 0) check(!frustum.isVisible(box)) { "Visible behind the oblique exit" }
                if (d > 0 && abs(right.x) < right.w && abs(right.y) < right.w)
                    check(frustum.isVisible(box)) { "Clipped a visible exit point" }
                for (pixel in listOf(right,filtered)) {
                    check(pixel.w > 0f)
                    check(abs(left.x-pixel.x)<2e-5 && abs(left.y-pixel.y)<2e-5 && abs(left.w-pixel.w)<2e-5)
                    if (d<0) check(pixel.z < -pixel.w)
                    if (d>0) check(pixel.z in -pixel.w..pixel.w)
                }
                if (d==.0) check(abs(right.z+right.w) < 2e-5)
            }
        }
        val map = PortalTransform(a,a)
        val p = Matrix4f().perspective(1.2f,1.8f,.05f,512f)
        // Looking across the wall at the crossing, an AA tap just behind
        // the cut still needs wall colour. No tap may escape behind the eye.
        val across = Matrix4f().rotateY((Math.PI*.5).toFloat())
        for (distance in listOf(.002f,.011f,.05f)) {
            val eye = a.center.add(z.scale(distance.toDouble()))
            val main = checkNotNull(PortalProjection.clipped(p,across,map,eye))
            val aa = checkNotNull(PortalProjection.clipped(p,across,map,eye,540))
            fun visible(projection: Matrix4f, behind: Float): Boolean {
                val tap = across.transform(Vector4f(.6f,0f,behind-distance,1f))
                val clip = projection.transform(tap)
                return clip.z in -clip.w..clip.w
            }
            val insideFilter = minOf(.004f,distance*.5f)
            check(!visible(main,insideFilter))
            check(visible(aa,insideFilter))
            check(!visible(aa,minOf(.01f,distance)))
        }
        check(PortalProjection.clipped(p,Matrix4f(),map,a.center.add(z.scale(.01))) == p)
        check(PortalProjection.clipped(p,Matrix4f(),map,a.center.subtract(z)) == null)
        check(PortalProjection.clipped(p,Matrix4f(),map,a.center.add(z.scale(1250.0))) == null)
        check(ModClientConfig.DEFAULT_PORTAL_NESTING == 3)
        check(ModClientConfig.MAX_PORTAL_NESTING == 8)
        val skipped = PortalVisibility()
        check(skipped.needsView(0, Vec3.ZERO, z) && skipped.visibleNow(0))
        check(skipped.expired(61)) // A branch over budget never starts a GL query.
        waterBand()
        nestedViews()
        PortalApertureChecks.run()
        shader()
        println("PortalProjectionTest passed 512 oblique views, nested views through 9 openings, idle query expiry, reverse and one-way exits, wet apertures, native near plane and shader depth")
    }

    private fun oneWayViews() {
        for (flip in listOf(false,true)) for (direction in listOf(-1,1)) {
            // The sorted host can be the exit. The two views must still
            // refer to the correct sides of the entrance's primary curve.
            val exit = PortalTransform(b,a,flip,checkNotNull(PortalAccess.of(0,direction)))
            val entry = exit.inverse()
            val plane = a.center.add(a.offset(.4,-.2))
            val out = entry.point(plane)
            fun point(d: Double) = plane.add(a.normal.scale(direction*d))
            for (d in listOf(.00001,.00199,.002,.031,2.5,12.0)) {
                val front = point(-d)
                val back = point(d)
                val eye = checkNotNull(PortalProjection.stableEye(entry,front,null))
                check(a.depth(eye)*direction < .0)
                check(PortalProjection.stableEye(entry,back,front) == null)
                check(PortalProjection.stableEye(exit,entry.point(front),null) == null)
                check(PortalProjection.stableEye(exit,entry.point(back),front) == null)
            }
            val before = point(-.125)
            val after = point(.125)
            check(PortalProjection.stableEye(entry,plane,null) == null)
            check(PortalProjection.stableEye(entry,plane,after) == null)
            val clamped = checkNotNull(PortalProjection.stableEye(entry,plane,before))
            check(a.depth(clamped)*direction < .0)
            check(PortalProjection.stableEye(exit,out,before) == null)
            // Detached zoom and leading heads enter only in the permitted
            // direction. A trailing head can finish across the exit plane.
            check(entry.crossing(before,after) != null)
            check(entry.crossing(after,before) == null)
            check(exit.crossing(entry.point(before),entry.point(after)) == null)
            check(exit.crossingGeometry(entry.point(before),entry.point(after)) != null)

            fun axis(v: Vec3) = Vec3(v.z,v.x,v.y)
            fun world(v: Vec3) = axis(v).scale(1.5).add(4.5,-3.0,19.5)
            val moving = exit.map(::world,::axis).inverse()
            check(PortalProjection.stableEye(moving,world(before),null) != null)
            check(PortalProjection.stableEye(moving,world(after),null) == null)
            check(PortalProjection.stableEye(moving.inverse(),world(out),world(before)) == null)
            check(moving.point(world(before)).distanceToSqr(world(entry.point(before))) < 1e-12)
        }
    }

    private fun waterBand() {
        // Independent feeds on a level entrance and a steeper receiving
        // tube. Neither speed nor the pump's run id makes the fluid distinct.
        fun row(depth: Double, angle: Double, half: Double, speed: Double, fluid: String = "water",
                span: ArcSpan = ArcSpan(.0,6.0), floor: Double = 1.32) = PortalWaterBand.Sample(fluid,span,
            SurfaceCrossSection(3.0,angle,half,floor-depth,.014,speed,.0,.0,thickness=depth))
        val down = -PI*.5
        val a = row(.14,down,.75,7.0)
        val b = row(.17,down+2*PI,.68,14.0)
        fun band(end: PortalWaterBand.Sample<String>?, distance: Double = 1.47, offAxis: Double = .12) =
            PortalWaterBand.match(a,end,false,distance,offAxis)
        val joined = checkNotNull(band(b))
        check(abs(joined.angle-down)<1e-8 && abs(joined.half-.68)<1e-8)
        check(joined.solid > .03*1.47/1.15 && joined.reach > joined.solid)
        check(checkNotNull(band(b,.002)).reach < .002)
        check(checkNotNull(band(b,80.0)).reach <= .35)
        check(band(b,1.0,1.2) == null)
        check(band(null) == null && PortalWaterBand.match(null,b,false,1.0,.0) == null)
        check(band(row(.14,down,.8,7.0,"other")) == null)
        check(band(row(.14,down+PI,.8,7.0)) == null)
        check(band(row(.14,down,.8,7.0,floor=.7)) == null)
        check(band(row(.14,down,.8,7.0,span=ArcSpan(3.0,6.0))) == null)
        check(checkNotNull(band(row(.14,down,.8,7.0,span=ArcSpan(1.0,3.01)))).reach <= .01)

        // Reverse links mirror lateral coordinates, never the up axis.
        val left = row(.14,down-.6,.32,5.0)
        val right = row(.14,down+.6,.28,6.0)
        check(PortalWaterBand.match(left,right,false,1.0,.0) == null)
        val mirror = checkNotNull(PortalWaterBand.match(left,right,true,1.0,.0))
        check(abs(mirror.angle-left.row.centerAngle)<1e-8 && abs(mirror.half-.28)<1e-8)
    }

    private fun nestedViews() {
        // The third hall is visible from z=-32.446. An intervening section
        // behind z=-14.5 must not be required to reach the exit.
        val office = PortalPass.Cut(Vec3(-580.5, 38.5, -14.5), z)
        check(office.terrainOrigin().z == -1)
        check(office.offset(Vec3(-580.5, 38.5, -32.446)) < -16)
        for (i in -2..2) {
            val edge = Vec3(.5, .5, i * 16.0)
            check(PortalPass.Cut(edge,z).terrainOrigin().z == i)
            check(PortalPass.Cut(edge,z.reverse()).terrainOrigin().z == i - 1)
        }
        val crop = PortalWindow.Crop(2f,2f,.25f,-.5f)
        val area = PortalWindow.Bounds(-.1f,-.1f,.1f,.4f).crop(crop)
        check(area.intersect(PortalWindow.Bounds(-1f,-1f,.01f,1f),960,540) == null)
        check(area.intersect(PortalWindow.Bounds(.1f,-1f,.1001f,1f),960,540) == null)
        check(area.intersect(PortalWindow.Bounds(.1f,-1f,.2f,1f),960,540) != null)
        val projection = crop.projection(Matrix4f().perspective(1.34f,1.78f,.05f,512f))
        for (mask in 0..15) for (aa in listOf(0,540)) for (oneWay in listOf(false,true)) {
            var source = a
            var eye = a.center.add(z.scale(2.0))
            var orientation = Quaternionf()
            var view = Matrix4f()
            for (index in 0..ModClientConfig.MAX_PORTAL_NESTING) {
                val target = if (index%2==0) b else a
                val side = if (source.depth(eye) < .0) 1 else -1
                val flip = (mask and (1 shl index)) != 0
                val tx = PortalTransform(source,target,flip,checkNotNull(PortalAccess.of(if (oneWay) side else 0,0)))
                val origin = checkNotNull(PortalProjection.stableEye(tx,eye,null))
                val pass = checkNotNull(PortalPass.through(tx,origin,view,orientation,projection,aa))
                if (oneWay) {
                    val blocked = PortalTransform(source,target,flip,checkNotNull(PortalAccess.of(-side,0)))
                    check(PortalProjection.stableEye(blocked,eye,null) == null)
                    check(PortalProjection.stableEye(tx.inverse(),pass.eye,null) == null)
                }
                val front = pass.cut.normal
                check(pass.cut.offset(pass.eye) < -1.99)
                val hit = source.center.add(source.offset(.42,-.19))
                val left = Matrix4f(projection).mul(view).transform(hit.subtract(eye).vertex())
                val right = pass.vp.transform(tx.point(hit).subtract(pass.eye).vertex())
                check(abs(left.x-right.x)<3e-5 && abs(left.y-right.y)<3e-5 && abs(left.w-right.w)<3e-5)
                check(pass.projection === projection)
                check(Matrix4f(pass.view).rotate(pass.orientation).equals(Matrix4f(),1e-5f))
                fun parallel(d: Double) = PortalFrame(target.center.add(front.scale(d)),
                    target.lateral,target.up,target.normal,2.0)
                val rim = PortalRim(tx,8)
                check(!pass.cut.admits(parallel(-1.0),rim))
                check(!pass.cut.admits(parallel(.0),rim))
                check(pass.cut.admits(parallel(.05),rim))
                check(pass.cut.admits(PortalFrame(target.center.subtract(front),target.normal,
                    target.up,target.lateral,2.0),rim))
                source = parallel(2.5)
                eye = pass.eye
                orientation = pass.orientation
                view = pass.view
            }
        }
    }

    private fun shader() {
        check(PortalShaderProjection.restore(null) == null)
        val body = "vec4 q = iProjDiag * p3.xyzz + gbufferProjectionInverse[3];"
        val shader = "vec3 ScreenToView(vec3 pos) { vec3 p3 = pos; $body return q.xyz/q.w; }"
        check(PortalShaderProjection.restore(body) == body)
        val fixed = checkNotNull(PortalShaderProjection.restore(shader))
        check("gbufferProjectionInverse * vec4(p3, 1.0)" in fixed)
        check(PortalShaderProjection.restore(fixed) == fixed)
        val other = shader.replace("gbufferProjectionInverse","vxProjInv")
        check(PortalShaderProjection.restore(other) == other)
        val differentType = shader.replace("vec3 p3 = pos", "vec4 p3 = vec4(pos, 1.)")
        check(PortalShaderProjection.restore(differentType) == differentType)
        val unrelated = "vec3 ScreenToView(vec3 p) { return p; } void other() { vec3 p3 = x; $body }"
        check(PortalShaderProjection.restore(unrelated) == unrelated)
        check(PortalShaderProjection.restore(body + shader + other) == body + fixed + other)
        vibrance()
    }

    private fun vibrance() {
        val header = "#define SPACE_CONVERSIONS_GLSL\n#define worldTimeCounter 1\nfloat sunAngularRadius;"
        val scalar = "float screenSpaceToViewSpace(float depth) { return depth; }"
        for (explicit in listOf(false, true)) {
            val p = if (explicit) "proj" else "gbufferProjection"
            val q = if (explicit) "projInv" else "gbufferProjectionInverse"
            fun argument(matrix: String) = if (explicit) ", mat4 $matrix" else ""
            val functions = """
                vec3 viewSpaceToScreenSpace(vec3 viewPosition${argument(p)}) {
                    vec3 screenPosition = vec3($p[0].x, $p[1].y, $p[2].z) *
                        viewPosition + $p[3].xyz;
                    return screenPosition;
                }
                vec3 screenSpaceToViewSpace(vec3 screenPosition${argument(q)}) {
                    vec3 viewPosition = screenPosition;
                    viewPosition /= $q[2].w * screenPosition.z + $q[3].w;
                    return viewPosition;
                }
            """
            val source = header + functions + scalar
            val fixed = checkNotNull(PortalShaderProjection.restore(source))
            check("dot(vec2($p[0].z, $p[1].z), viewPosition.xy)" in fixed)
            check("dot(vec2($q[0].w, $q[1].w), screenPosition.xy)" in fixed)
            check("vec2($p[0].w, $p[1].w) * $p[2].z" in fixed)
            check("greaterThan(abs(vec2($q[0].w, $q[1].w)), vec2(1e-6))" in fixed)
            check(fixed.endsWith(scalar) && PortalShaderProjection.restore(fixed) == fixed)
            check(PortalShaderProjection.restore(functions) == functions)
            val other = source.replace("screenPosition.z", "screenPosition.x").replace("$p[2].z", "$p[2].y")
            check(PortalShaderProjection.restore(other) == other)
        }
        // The portal looks 18 degrees up into a glass tube. The old shortcut
        // put the denominator through zero across the wall in the lower third.
        val projection = Matrix4f().m00(.70715946f).m11(1.2571725f).m12(-.51681226f)
            .m22(-.5905844f).m23(-1f).m32(-.5360448f).m33(0f)
        fun oblique(p: Matrix4f) = abs(p.m02() * p.m23() - p.m03() * p.m22()) > 1e-6f ||
            abs(p.m12() * p.m23() - p.m13() * p.m22()) > 1e-6f
        fun inverseOblique(q: Matrix4f) = abs(q.m03()) > 1e-6f || abs(q.m13()) > 1e-6f
        for (i in -16..16) {
            val bob = Matrix4f().translate(.003f * i, -.004f * i, 0f)
                .rotateX(.003f * i).rotateZ(-.006f * i).rotateY(.004f * i)
            val normal = Matrix4f().perspective(1.2f, 16f/9f, .05f, 512f).mul(bob)
            val portal = Matrix4f(projection).mul(bob)
            check(!oblique(normal) && !inverseOblique(normal.invert()))
            check(oblique(portal) && inverseOblique(portal.invert()))
        }
        val inv = Matrix4f(projection).invert()
        val xy = Vector4f(.75f, -.82f, .8f, 1f)
        val full = inv.transform(Vector4f(xy))
        val shortcut = inv.m23() * xy.z + inv.m33()
        val corrected = shortcut + inv.m03() * xy.x + inv.m13() * xy.y
        check(shortcut < 0f && corrected > 0f && abs(corrected - full.w) < 1e-5f)
        val z = projection.m22() * full.z + projection.m32() * full.w +
            projection.m02() * full.x + projection.m12() * full.y
        check(abs(z - xy.z) < 1e-5f)
    }
}
