package net.omori_sunny.create_waterparked.client.micro

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.parkwork.BucketSheet
import net.omori_sunny.create_waterparked.client.parkwork.JetRenderer
import net.omori_sunny.create_waterparked.client.parkwork.grid
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.game.flow.api.ClientFluidVisual
import net.minecraft.client.renderer.LightTexture
import kotlin.math.*

/** Vertices are in model pixels. Splitting at each texture wrap keeps every UV inside the sprite. */
internal class MicroWaterMesh(private val pose: PoseStack.Pose, buffers: MultiBufferSource, packedLight: Int,
                              private val overlay: Int, tint: Int, private val cutout: Boolean,
                              flow: Boolean = false, opacity: Int = 199, visual: ClientFluidVisual? = null,
                              private val plainWater: Boolean = cutout,
                              translucentType: RenderType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)) {
    private val light = when (val emission = visual?.lightLevel ?: 0) {
        15 -> LightTexture.FULL_BRIGHT
        else -> LightTexture.pack(maxOf(emission,LightTexture.block(packedLight)),LightTexture.sky(packedLight))
    }
    private val color = visual?.tintArgb ?: tint
    private val alpha = visual?.let { it.tintArgb ushr 24 } ?: opacity
    private val water = cutout || visual?.stillTexture == WATER_STILL
    private val argb = ((if (cutout) 255 else alpha) shl 24) or (color and 0xffffff)
    private val atlas = TextureAtlas.LOCATION_BLOCKS
    private val sprite = Minecraft.getInstance().getTextureAtlas(atlas).apply(when {
        cutout -> ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/micro/flume")
        flow -> requireNotNull(visual).flowingTexture
        else -> requireNotNull(visual).stillTexture
    })
    private val out: VertexConsumer = buffers.getBuffer(if (cutout) RenderType.entityCutout(atlas) else translucentType)
    private var jet: JetRenderer? = null
    private fun uv(x: Double): Float = if (cutout) (.752+.246*x.coerceIn(0.0,1.0)).toFloat() else x.coerceIn(.001,.999).toFloat()
    private fun vertex(p: Vec3, u: Double, v: Double, n: Vec3, tint: Int) {
        out.addVertex(pose,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
            .setColor(tint)
            .setUv(sprite.getU(uv(u)),sprite.getV(uv(v))).setOverlay(overlay).setLight(light)
            .setNormal(pose,n.x.toFloat(),n.y.toFloat(),n.z.toFloat())
    }
    fun quad(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double = 0.0,v1: Double = 1.0,u0: Double = 0.0,u1: Double = 1.0,
             curtain: WaterFlecks.Curtain? = null,t0: Double = .0,t1: Double = .0,
             x0: Double = u0,x1: Double = u1) {
        val n = b.subtract(a).cross(d.subtract(a)).normalize()
        if (curtain!=null) {
            val back=if (cutout) n.reverse() else n
            val base=if (cutout) 0xffb6e5ff.toInt() else argb
            curtain.grid(a,b,c,d,v0,v1,u0,u1,x0,x1,t0,t1,base,.0,true,cutout) { p,u,v,tint,reverse ->
                vertex(p,u,v,if (reverse) back else n,tint)
            }
            return
        }
        vertex(a,u0,v0,n,argb); vertex(b,u1,v0,n,argb); vertex(c,u1,v1,n,argb); vertex(d,u0,v1,n,argb)
        // entityTranslucent already renders both sides; cutout culls the reverse winding.
        if (cutout) {
            val r = n.reverse()
            vertex(d,u0,v1,r,argb); vertex(c,u1,v1,r,argb); vertex(b,u1,v0,r,argb); vertex(a,u0,v0,r,argb)
        }
    }
    fun surface(y: Double, min: Double, max: Double) = quad(Vec3(min,y,max),Vec3(max,y,max),Vec3(max,y,min),Vec3(min,y,min))
    fun spillway(edges: IntRange, y: Double, curtain: WaterFlecks.Curtain? = null) {
        val l = edges.first.toDouble(); val r = edges.last.toDouble()
        val layer=curtain ?: if (water) {
            val mc=Minecraft.getInstance()
            WaterFlecks.Curtain(0,(mc.level?.gameTime ?: 0L).toDouble()+mc.timer.getGameTimeDeltaPartialTick(false))
        } else null
        quad(Vec3(l,y,14.0),Vec3(r,y,14.0),Vec3(r,y,3.0),Vec3(l,y,3.0),.0,.75,l/16,r/16,layer,-.6,-.15)
        quad(Vec3(l,y,3.0),Vec3(r,y,3.0),Vec3(r,2.0,0.0),Vec3(l,2.0,0.0),.75,1.0,l/16,r/16,layer,-.15,.0)
    }
    fun bucketSink(time: Double, flowingWater: Boolean): BucketSheet.Sink {
        if (!flowingWater) return BucketSheet.Sink(::quad)
        val curtain=WaterFlecks.Curtain(0,time)
        return BucketSheet.TimedSink { a,b,c,d,v0,v1,u0,u1,t0,t1 ->
            quad(a,b,c,d,v0,v1,u0,u1,curtain,t0,t1,u0*.5,u1*.5)
        }
    }
    fun core(inset: Double) {
        val hi = 16-inset
        val a = Vec3(inset,inset,7.25); val b = Vec3(hi,inset,7.25)
        val c = Vec3(hi,hi,7.25); val d = Vec3(inset,hi,7.25)
        val e = a.add(0.0,0.0,4.5); val f = b.add(0.0,0.0,4.5)
        val g = c.add(0.0,0.0,4.5); val h = d.add(0.0,0.0,4.5)
        quad(a,d,c,b); quad(e,f,g,h); quad(a,b,f,e); quad(d,h,g,c); quad(a,e,h,d); quad(b,c,g,f)
    }
    fun arm(f: MicroFace,y: Double, endY: Double) {
        fun p(lateral: Double, dist: Double, h: Double) = Vec3(8+dist*f.dx-lateral*f.dz,h,8+dist*f.dz+lateral*f.dx)
        quad(p(-5.97,5.97,y),p(5.97,5.97,y),p(5.97,8.0,endY),p(-5.97,8.0,endY))
    }
    fun glass(fraction: Double) {
        val lo = 6.03; val hi = 9.97
        val y = lo + (hi-lo)*fraction
        val a = Vec3(lo,y,.03); val b = Vec3(hi,y,.03); val c = Vec3(hi,y,15.97); val d = Vec3(lo,y,15.97)
        val i = Vec3(lo,lo,.03); val j = Vec3(hi,lo,.03); val k = Vec3(hi,lo,15.97); val l = Vec3(lo,lo,15.97)
        quad(d,c,b,a); quad(i,j,k,l); quad(i,l,d,a); quad(j,b,c,k)
    }
    fun arrow(outward: Boolean) {
        val sign = if (outward) 1 else -1
        fun p(x: Double,z: Double) = Vec3(8+x,15.04,1.52+sign*z)
        quad(p(-.52,1.4),p(.52,1.4),p(.52,-.15),p(-.52,-.15))
        quad(p(-1.7,-.15),p(1.7,-.15),p(.04,-1.45),p(-.04,-1.45))
    }
    fun stream(path: List<MicroPoint>, width: Double, time: Double, offset: Vec3, sheet: MicroFace?, crossed: Boolean,
               edges: IntRange? = null, curtain: WaterFlecks.Curtain? = null, fixture: WaterFixture? = null) {
        // Only plain water changes skin. Preserve foreign fluids' colour, animation and emission.
        if (plainWater && sheet == null && edges == null && curtain == null) {
            val renderer = jet ?: JetRenderer(pose,out,light,overlay,color).also { jet = it }
            renderer.mesh.micro(path,width,time,offset,crossed,cutout,fixture)
            return
        }
        fun point(p: MicroPoint) = Vec3(p.x*16,p.y*16,p.z*16).add(offset)
        val layer=curtain ?: if (water && (edges!=null || sheet!=null)) WaterFlecks.Curtain(0,time) else null
        val falling=edges!=null || layer!=null
        var phase = (-time/12).mod(1.0)
        var distance = 0.0
        // Invert s = v0*t + g*t²/2. The tracer supplies the actual curved, clipped trajectory.
        fun transport(s: Double) = if (falling) WaterFlecks.microTime(s)/.6 else s
        for (i in 1 until path.size) {
            val a = point(path[i-1]); val b = point(path[i]); val direction = b.subtract(a)
            val arc = direction.length()/16.0
            val start = transport(distance)
            distance += arc
            val len = transport(distance)-start
            if (len <= 1e-6) continue
            val side = (if (sheet != null) Vec3(-sheet.dz.toDouble(),0.0,sheet.dx.toDouble())
                else if (abs(direction.normalize().x) < .9) direction.cross(Vec3(1.0,0.0,0.0)).normalize()
                else direction.cross(Vec3(0.0,0.0,1.0)).normalize()).scale(width*.5)
            var used = 0.0
            while (used < len-1e-6) {
                val at=start+used
                val cut=if (layer!=null) (floor(at*19.2+1e-8)+1)/19.2-at else 1.0 // .6 s × 32 rows/s
                val amount = minOf(1-phase,len-used,cut)
                fun fraction(t: Double) = if (!falling) t/len else (t*(1+2*start+t)/arc).coerceIn(.0,1.0)
                val from = a.lerp(b,fraction(used)); val to = a.lerp(b,fraction(used+amount))
                fun band(v: Vec3) = quad(from.subtract(v),from.add(v),to.add(v),to.subtract(v),phase,phase+amount,
                    (edges?.first ?: 0)/16.0,(edges?.last ?: 16)/16.0,layer,.6*(start+used),.6*(start+used+amount))
                band(side)
                if (crossed && sheet == null) band(side.cross(direction).normalize().scale(width*.5))
                phase = (phase+amount).mod(1.0); used += amount
            }
        }
    }
    private companion object {
        val WATER_STILL = ResourceLocation.withDefaultNamespace("block/water_still")
    }
}
