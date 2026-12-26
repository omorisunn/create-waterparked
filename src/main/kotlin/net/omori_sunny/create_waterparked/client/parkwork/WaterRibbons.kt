package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexFormat
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderStateShard
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FastColor
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.network.SpillwaySlicePayload
import kotlin.math.*

/** World-space water. Adjacent sheet strips share edges but terminate at their own first collision. */
internal class WaterRibbons(private val pose: PoseStack.Pose, buffers: MultiBufferSource, private val light: Int,
                            private val overlay: Int, color: Int, private val time: Double,
                            renderType: RenderType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)) {
    private val out = buffers.getBuffer(renderType)
    private val atlas = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
    private val flow = atlas.apply(ResourceLocation.withDefaultNamespace("block/water_flow"))
    private val still = atlas.apply(ResourceLocation.withDefaultNamespace("block/water_still"))
    private val red = ((color shr 16 and 255)+70)/2
    private val green = ((color shr 8 and 255)+235)/2
    private val blue = ((color and 255)+255)/2
    private fun quad(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double = 0.0,v1: Double = 1.0,stream: Boolean = false,
                     u0: Double = 0.0,u1: Double? = null) {
        val n = b.subtract(a).cross(d.subtract(a)).normalize()
        val sprite = if (stream) flow else still
        fun emit(p: Vec3,u: Double,v: Double) {
            out.addVertex(pose,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
                .setColor(red,green,blue,if (stream) 212 else 192)
                .setUv(sprite.getU(u.coerceIn(.001,.999).toFloat()),sprite.getV(v.coerceIn(.001,.999).toFloat()))
                .setOverlay(overlay).setLight(light).setNormal(pose,n.x.toFloat(),n.y.toFloat(),n.z.toFloat())
        }
        emit(a,u0,v0); emit(b,u1 ?: if (stream) minOf(1.0,a.distanceTo(b)) else 1.0,v0)
        emit(c,u1 ?: if (stream) minOf(1.0,c.distanceTo(d)) else 1.0,v1); emit(d,u0,v1)
    }
    fun stream(jet: Jet, face: Direction, end: Double, near: Boolean) {
        var phase = (-time/12).mod(1.0)
        var t=0.0
        var a=ParkworkFlow.point(jet,t,face)
        val side = if (jet.sheet) Vec3(-face.stepZ.toDouble(),0.0,face.stepX.toDouble()) else {
            val dir = ParkworkFlow.point(jet,1.0,face).subtract(a)
            if (abs(dir.x)+abs(dir.z)<1e-5) Vec3(1.0,0.0,0.0) else Vec3(dir.z,0.0,-dir.x).normalize()
        }.scale(jet.width/32.0)
        while (t<end) {
            val next = minOf(end,t+if (jet.dy>0) 1.0 else 2.0)
            val b = ParkworkFlow.point(jet,next,face)
            val length = a.distanceTo(b)
            val cross = side.cross(b.subtract(a)).normalize().scale(jet.width/32)
            var used = 0.0
            while (used<length-1e-6) {
                val len = minOf(1.0-phase,length-used)
                val from = a.lerp(b,used/length); val to = a.lerp(b,(used+len)/length)
                fun strip(v: Vec3) = quad(from.subtract(v),from.add(v),to.add(v),to.subtract(v),phase,phase+len,true)
                strip(side)
                if (!jet.sheet && near) strip(cross)
                phase = (phase+len).mod(1.0); used+=len
            }
            a=b; t=next
        }
    }
    private fun point(x: Double, y: Double, z: Double, face: Direction) =
        Vec3(.5-(x*face.stepZ+z*face.stepX)/16,y/16,.5+(x*face.stepX-z*face.stepZ)/16)

    /** V follows flight time, not a uniform world offset: ds/dt grows with the falling speed.
     * Both the atlas wraps and the tessellation lattice are shared by every strip. */
    fun spillway(s: SpillwayShell,frame: SpillwaySlicePayload,base: Int,sample: (Int,Int)->Pair<Int,Int>) {
        val alpha=if (frame.strength>0) 170+frame.strength*46/255 else 182
        val curtain=if (frame.strength>0) WaterFlecks.Curtain(base,time) else null
        fun vertex(p: Vec3,u: Double,v: Double,n: Vec3,x: Int,seconds: Double,
                   front: Pair<Int,Int>,back: Pair<Int,Int> = front,depth: Float = 0f) {
            val rgb=if (front==back) front.first else FastColor.ARGB32.lerp(depth,front.first,back.first)
            val lit=if (front==back) front.second else FastColor.ARGB32.lerp(depth,front.second,back.second)
            val water=(((rgb shr 16 and 255)+70)/2 shl 16) or (((rgb shr 8 and 255)+235)/2 shl 8) or ((rgb and 255)+255)/2
            val tint=curtain?.tint(water,x/16.0,seconds) ?: water
            out.addVertex(pose,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
                .setColor(tint shr 16 and 255,tint shr 8 and 255,tint and 255,alpha)
                .setUv(flow.getU(u.coerceIn(.001,.999).toFloat()),flow.getV(v.coerceIn(.001,.999).toFloat()))
                .setOverlay(overlay).setLight(lit).setNormal(pose,n.x.toFloat(),n.y.toFloat(),n.z.toFloat())
        }
        val zBack=s.z1-if (s.back) 3 else 0
        val slope=1.85*frame.fill/255.0/(s.n*16-3)
        val up=Vec3(s.face.stepX*slope,1.0,s.face.stepZ*slope).normalize()
        val phase=(-time*.115).mod(1.0)
        val right=s.face.clockWise
        for ((i,strip) in SpillwayLayout.strips(s.start,s.end).withIndex()) {
            val jet=strip.jet(s.z0)
            val l=sample(strip.x0,s.z0); val r=sample(strip.x1,s.z0)
            val lb=sample(strip.x0,zBack); val rb=sample(strip.x1,zBack)
            val u0=(base.mod(2)+strip.x0/16.0)*.5; val u1=u0+strip.width/32.0
            val side=Vec3.atLowerCornerOf(right.normal).scale(strip.width/32.0)
            val start=ParkworkFlow.point(jet,0.0,s.face)
            fun top(z: Double) = start.add(s.face.stepX*(s.z0-z)/16,slope*(s.depth+z)/16,s.face.stepZ*(s.z0-z)/16)
            // The top is upstream of the lip. Use the actual launch speed in pixels per second.
            fun travel(z: Double) = (s.depth+z)/(16*jet.dz)
            fun depth(z: Double) = ((z-s.z0)/(zBack-s.z0)).toFloat()
            var z=s.z0.toDouble()
            var v=(phase-(s.depth+z)/32).mod(1.0)
            while (z<zBack-1e-7) {
                if (v<1e-7) v=1.0
                val cut=if (curtain==null) zBack.toDouble() else 2*(floor(z*.5+1e-7)+1)
                val next=minOf(zBack.toDouble(),z+v*32,cut)
                val a=top(z); val b=top(next); val end=v-(next-z)/32
                vertex(b.subtract(side),u0,end,up,strip.x0,travel(next),l,lb,depth(next))
                vertex(b.add(side),u1,end,up,strip.x1,travel(next),r,rb,depth(next))
                vertex(a.add(side),u1,v,up,strip.x1,travel(z),r,rb,depth(z))
                vertex(a.subtract(side),u0,v,up,strip.x0,travel(z),l,lb,depth(z))
                z=next; v=end
            }
            val stop=abs(frame.stops.getOrNull(i) ?: continue)/ParkworkFlow.STEPS
            var t=0.0; v=phase
            fun normal(at: Double)=Vec3(2*at*s.face.stepX,-jet.dz,2*at*s.face.stepZ).normalize()
            while (t<stop-1e-7) {
                if (v>=1.0-1e-7) v=0.0
                val next=minOf(stop,(floor(t*2+1e-7)+1)*.5,t+(1-v)/.36)
                val a=ParkworkFlow.point(jet,t,s.face); val b=ParkworkFlow.point(jet,next,s.face)
                val end=v+(next-t)*.36; val n0=normal(t); val n1=normal(next)
                vertex(a.subtract(side),u0,v,n0,strip.x0,t/16,l); vertex(a.add(side),u1,v,n0,strip.x1,t/16,r)
                vertex(b.add(side),u1,end,n1,strip.x1,next/16,r); vertex(b.subtract(side),u0,end,n1,strip.x0,next/16,l)
                t=next; v=end
            }
        }
    }

    fun bucket(spec: WorkSpec, face: Direction, angle: Double, fill: Double, ends: IntArray) {
        val flowing = ends.any { it != 0 }
        BucketSheet.parkwork(spec,face,angle,fill,ends,time) { a,b,c,d,v0,v1,u0,u1 ->
            quad(a,b,c,d,v0,v1,flowing,u0,u1)
        }
    }
    fun weir(spec: WorkSpec, face: Direction, fill: Double) {
        val r=spec.size.span*8.0; val y=9.04+1.85*fill; val x=r-2.04
        quad(point(-x,y,r-3.02,face),point(x,y,r-3.02,face),point(x,9.04,-r,face),point(-x,9.04,-r,face))
    }
    fun drain(spec: WorkSpec, fill: Double) {
        val n=spec.size.span; val r=(8*n-2.05)/16; val y=(5.05+6.7*fill)/16
        fun edge(i: Int,inner: Boolean): Vec3 {
            val a=i*Math.PI/8
            val radius = if (inner) (.045+n*.015) else r/max(abs(sin(a)),abs(cos(a)))
            val turn = a+if (inner) .5 else 0.0
            return Vec3(.5+radius*cos(turn),if (inner) y-.12*fill else y,.5+radius*sin(turn))
        }
        for (i in 0 until 16) {
            val phase = ((i/16.0+time/55).mod(1.0))*.45
            quad(edge(i,false),edge(i+1,false),edge(i+1,true),edge(i,true),phase,.55+phase,true)
        }
    }
    companion object {
        /** Color-only entity-translucent pass drawn after vanilla translucent terrain so pool water remains visible behind curtains. */
        val TRANSLUCENT_COLOR_ONLY: RenderType = RenderType.create(
            "create_waterparked:parkwork_water_translucent",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            131072,
            false,
            true,
            RenderType.CompositeState.builder()
                .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTextureState(RenderStateShard.TextureStateShard(TextureAtlas.LOCATION_BLOCKS, false, false))
                .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                .setCullState(RenderStateShard.NO_CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                .createCompositeState(false)
        )
    }
}
