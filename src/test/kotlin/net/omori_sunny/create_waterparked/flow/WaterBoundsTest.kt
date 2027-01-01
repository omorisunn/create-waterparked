package net.omori_sunny.create_waterparked.flow

import kotlin.random.Random
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterBounds
import net.omori_sunny.create_waterparked.client.water.render.JetVertex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import org.joml.Matrix4f

internal object WaterBoundsTest {
    private fun strips() {
        class Corner(override val p: Vec3, override val n: Vec3) : JetVertex {
            override val bottom = p
        }
        val y = Vec3(.0,1.0,.0)
        val points = listOf(Corner(Vec3(400.0,.0,.0),y),Corner(Vec3(-2.0,-.4,-2.0),y),
            Corner(Vec3(2.0,.1,-2.0),y),Corner(Vec3(-2.0,.5,-3.0),y),Corner(Vec3(2.0,.7,-3.0),y))
        for (origin in listOf(Vec3.ZERO,Vec3(29_999_800.43,160.0,-29_999_800.19))) {
            val box = checkNotNull(WaterBounds.strip(origin,points,1,points.size))
            val view = Frustum(Matrix4f(),Matrix4f().perspective(1.1f,1.0f,.05f,512f))
            view.prepare(origin.x,origin.y,origin.z)
            check(view.isVisible(box))
            check(!view.isVisible(box.move(.0,.0,8.0)))
            check(!view.isVisible(box.move(20.0,.0,.0)))
            // A transported lip can be on-screen while its centre line is outside the view.
            val lip = listOf(Corner(Vec3(.1,.0,-3.0),y),Corner(Vec3(6.0,.0,-3.0),y))
            val centre = lip.first().p.lerp(lip.last().p,.5).add(origin)
            check(!view.isVisible(AABB(centre,centre).inflate(.1)))
            check(view.isVisible(checkNotNull(WaterBounds.strip(origin,lip,0,lip.size))))
            for (i in 1 until points.size) for (j in 1 until points.size) for (k in 0..8) {
                val p = points[i].p.lerp(points[j].p,k/8.0).add(origin)
                check(box.contains(p.add(.0,.04,.0)) && box.contains(p.add(.0,-.04,.0)))
            }
        }
        check(WaterBounds.strip(Vec3.ZERO,points,2,2)==null)
        check(WaterBounds.strip(Vec3.ZERO,listOf(Corner(Vec3(Double.NaN,.0,.0),y)),0,1)==null)
    }

    private fun profileBounds() {
        val z = Vec3(.0,.0,1.0)
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        fun frame(t: Float, r: Float, m: Float?) = Frame(t,z.scale(t.toDouble()),z,x,y,r,
            m?.let { factor -> FloatArray(SlideProfile.SAMPLES) { factor } })
        val a = frame(0f,2f,3f)
        for (b in listOf(frame(1f,6f,1f),frame(1f,6f,null),frame(1f,4f,1.125f))) {
            val frames = listOf(a,b)
            val bounds = checkNotNull(WaterBounds.tube(frames))
            for (i in 0..128) {
                val t = i/128f
                val radius = a.radius+(b.radius-a.radius)*t
                val shape = SlideProfile.blendShared(a.profile,b.profile,t)
                val r = (radius*(shape?.max() ?: 1f)).toDouble()
                check(bounds.contains(Vec3(.0,-r,t.toDouble())))
                check(bounds.contains(Vec3(r,.0,t.toDouble())))
            }
        }
    }

    fun run() {
        profileBounds()
        strips()
        check(WaterBounds.tube(emptyList()) == null && WaterBounds.jets(emptyList()) == null)
        val random = Random(3927)
        fun point() = Vec3(random.nextDouble(-8.0,8.0),random.nextDouble(-8.0,8.0),random.nextDouble(-8.0,8.0))
        repeat(5000) { i ->
            val a = point()
            val b = if (i%3 == 0) a else point()
            val r = if (i%5 == 0) 0.0 else random.nextDouble()
            val raw = AABB(a,b)
            val query = if (i%4 == 0) AABB(raw.maxX+r,-10.0,-10.0,12.0,10.0,10.0) else AABB(point(),point())
            val expected = raw.inflate(r).intersects(query)
            check(WaterBounds.overlaps(query,a,b,r) == expected)
            check(WaterBounds.overlaps(query,raw,r) == expected)
        }
        val z = Vec3(.0,.0,1.0)
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val frames = List(50) { i ->
            Frame(i/49f,point(),z,x,y,1.25f,if (i == 18) floatArrayOf(.5f,2.5f) else null)
        }
        val expected = frames.map { AABB(it.center,it.center) }.reduce(AABB::minmax).inflate(1.25*2.5+.05)
        check(WaterBounds.tube(frames) == expected)
    }
}
