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
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.network.SpillwaySlicePayload
import kotlin.math.*

/** Tessellate only water sheets, after geometry/atlas clipping. Noise coordinates are independent
 * of the sprite; a moving UV wrap therefore never resets the field. Reuse both shared corners. */
internal inline fun WaterFlecks.Curtain.grid(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double,v1: Double,
        u0: Double,u1: Double,x0: Double,x1: Double,t0: Double,t1: Double,argb: Int,
        launch: Double, micro: Boolean, reverse: Boolean,
        emit: (Vec3,Double,Double,Int,Boolean)->Unit) {
    val cols=maxOf(1,ceil(abs(x1-x0)*8).toInt())
    var left=a; var right=b; var ta=t0; var va=v0
    do {
        // Anchor cuts at the lip, not the scrolling atlas edge. Otherwise crossing a row-count
        // threshold would shift every sample in a bucket segment at once.
        val cut=(floor(ta*32+1e-8)+1)/32
        val tb=if (cut>=t1-1e-9) t1 else cut
        val f=if (tb==t1) 1.0 else (tb-t0)/(t1-t0)
        val endLeft=if (tb==t1) d else a.lerp(d,f); val endRight=if (tb==t1) c else b.lerp(c,f)
        val vb=if (tb==t1) v1 else v0+(v1-v0)*f
        // A micro fall tops out near 12 microcells/s; map that to the slide's fast threshold.
        val sa=if (micro) 2.5*WaterFlecks.microSpeed(ta) else WaterFlecks.fallSpeed(launch,ta)
        val sb=if (micro) 2.5*WaterFlecks.microSpeed(tb) else WaterFlecks.fallSpeed(launch,tb)
        var p=left; var q=endLeft; var u=u0
        var cp=tint(argb,x0,ta,sa); var cq=tint(argb,x0,tb,sb)
        for (i in 1..cols) {
            val g=i.toDouble()/cols
            val r=if (i==cols) right else left.lerp(right,g); val s=if (i==cols) endRight else endLeft.lerp(endRight,g)
            val x=if (i==cols) x1 else x0+(x1-x0)*g; val next=if (i==cols) u1 else u0+(u1-u0)*g
            val cr=tint(argb,x,ta,sa); val cs=tint(argb,x,tb,sb)
            emit(p,u,va,cp,false); emit(r,next,va,cr,false); emit(s,next,vb,cs,false); emit(q,u,vb,cq,false)
            if (reverse) {
                emit(q,u,vb,cq,true); emit(s,next,vb,cs,true); emit(r,next,va,cr,true); emit(p,u,va,cp,true)
            }
            p=r; q=s; u=next; cp=cr; cq=cs
        }
        left=endLeft; right=endRight; ta=tb; va=vb
    } while (ta<t1)
}

/** World-space water. Adjacent sheet strips share edges but terminate at their own first collision. */
internal class WaterRibbons(private val pose: PoseStack.Pose, buffers: MultiBufferSource, private val light: Int,
                            private val overlay: Int, color: Int, private val time: Double,
                            renderType: RenderType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)) {
    private val out = buffers.getBuffer(renderType)
    private val atlas = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
    private val flow = atlas.apply(ResourceLocation.withDefaultNamespace("block/water_flow"))
    private val still = atlas.apply(ResourceLocation.withDefaultNamespace("block/water_still"))
    private fun water(rgb: Int) = (((rgb shr 16 and 255)+70)/2 shl 16) or
        (((rgb shr 8 and 255)+235)/2 shl 8) or ((rgb and 255)+255)/2
    private val baseRgb=water(color)
    private var renderer: JetRenderer? = null
    private fun quad(a: Vec3,b: Vec3,c: Vec3,d: Vec3,v0: Double = 0.0,v1: Double = 1.0,stream: Boolean = false,
                     u0: Double = 0.0,u1: Double? = null,curtain: WaterFlecks.Curtain? = null,
                     x0: Double = .0,x1: Double = 1.0,t0: Double = .0,t1: Double = .0,launch: Double = 1.25) {
        val n = b.subtract(a).cross(d.subtract(a)).normalize()
        val sprite = if (stream) flow else still
        val argb=baseRgb or ((if (stream) 212 else 192) shl 24)
        fun emit(p: Vec3,u: Double,v: Double,tint: Int = argb) {
            out.addVertex(pose,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
                .setColor(tint)
                .setUv(sprite.getU(u.coerceIn(.001,.999).toFloat()),sprite.getV(v.coerceIn(.001,.999).toFloat()))
                .setOverlay(overlay).setLight(light).setNormal(pose,n.x.toFloat(),n.y.toFloat(),n.z.toFloat())
        }
        if (curtain!=null) {
            curtain.grid(a,b,c,d,v0,v1,u0,u1 ?: minOf(1.0,a.distanceTo(b)),x0,x1,t0,t1,argb,launch,false,false) {
                p,u,v,tint,_ -> emit(p,u,v,tint)
            }
            return
        }
        emit(a,u0,v0); emit(b,u1 ?: if (stream) minOf(1.0,a.distanceTo(b)) else 1.0,v0)
        emit(c,u1 ?: if (stream) minOf(1.0,c.distanceTo(d)) else 1.0,v1); emit(d,u0,v1)
    }
    /** A patch covers one block. Stay inside its 16px tile at all four corners. */
    fun foam(p: Vec3, packedLight: Int, seed: Int, alpha: Int) {
        val sprite = atlas.apply(FOAM)
        val frame = ((time.toLong()+seed) shr 1).toInt() and 3
        val u = (frame and 1)*.5f
        val v = (frame shr 1)*.5f
        val color = (alpha shl 24) or 0xffffff
        for (i in 0..3) {
            val corner = (i+(seed ushr 3)) and 3
            val x = if (i < 2) -.5f else .5f
            val z = if (i == 0 || i == 3) -.5f else .5f
            val tu = u + if (corner < 2) .001f else .499f
            val tv = v + if (corner == 0 || corner == 3) .001f else .499f
            out.addVertex(pose,p.x.toFloat()+x,p.y.toFloat(),p.z.toFloat()+z)
                .setColor(color).setUv(sprite.getU(tu),sprite.getV(tv))
                .setOverlay(overlay).setLight(packedLight).setNormal(pose,0f,1f,0f)
        }
    }

    /** Three adjoining sections. Share the same time fraction at the seams. */
    fun whirlpool(arc: WhirlpoolArc, x: Double, z: Double, alpha: Int) {
        val sprite = atlas.apply(WHIRLPOOL)
        val f = time-kotlin.math.floor(time)
        val color = (alpha shl 24) or 0xffffff
        val y = (-1.0/9+.013).toFloat()
        fun edge(i: Int, outer: Boolean) {
            val a = arc.from[i]
            val b = arc.to[i]
            val dx = if (outer) a.outerX+(b.outerX-a.outerX)*f else a.innerX+(b.innerX-a.innerX)*f
            val dz = if (outer) a.outerZ+(b.outerZ-a.outerZ)*f else a.innerZ+(b.innerZ-a.innerZ)*f
            val u = (.5 + (i.toDouble()/WhirlpoolArc.SEGMENTS-.5)*arc.extent).coerceIn(.001,.999)
            val v = arc.row*.25f + if (outer) .249f else .001f
            out.addVertex(pose,(x+dx).toFloat(),y,(z+dz).toFloat())
                .setColor(color).setUv(sprite.getU(u.toFloat()),sprite.getV(v))
                .setOverlay(overlay).setLight(light).setNormal(pose,0f,1f,0f)
        }
        for (i in 0 until WhirlpoolArc.SEGMENTS) if (arc.mask and (1 shl i) != 0) {
            edge(i,false)
            edge(i+1,false)
            edge(i+1,true)
            edge(i,true)
        }
    }

    fun stream(jet: Jet, face: Direction, end: Double, near: Boolean, port: NozzleMotion.Port? = null) {
        if (!jet.sheet) {
            val jetRenderer = renderer ?: JetRenderer(pose,out,light,overlay,baseRgb).also { renderer = it }
            jetRenderer.mesh.stream(jet,face,end,time,near,port)
            return
        }
        val curtain = WaterFlecks.Curtain(0,time)
        var phase = (-time/12).mod(1.0)
        var t = .0
        var a = ParkworkFlow.point(jet,t,face)
        val side = Vec3(-face.stepZ.toDouble(),.0,face.stepX.toDouble()).scale(jet.width/32)
        while (t < end) {
            val next = minOf(end,t+if (jet.dy > 0) 1.0 else 2.0)
            val b = ParkworkFlow.point(jet,next,face)
            val length = a.distanceTo(b)
            var used = .0
            while (used < length-1e-6) {
                val len = minOf(1.0-phase,length-used)
                val from = a.lerp(b,used/length)
                val to = a.lerp(b,(used+len)/length)
                quad(from.subtract(side),from.add(side),to.add(side),to.subtract(side),phase,phase+len,true,
                    curtain=curtain,x0=(jet.x-jet.width*.5)/16,x1=(jet.x+jet.width*.5)/16,
                    t0=(t+(next-t)*used/length)/16,t1=(t+(next-t)*(used+len)/length)/16,launch=abs(jet.dz))
                phase = (phase+len).mod(1.0)
                used+=len
            }
            a=b
            t=next
        }
    }

    private fun point(x: Double, y: Double, z: Double, face: Direction) =
        Vec3(.5-(x*face.stepZ+z*face.stepX)/16,y/16,.5+(x*face.stepX-z*face.stepZ)/16)

    /** V follows flight time, not a uniform world offset: ds/dt grows with the falling speed.
     * Both the atlas wraps and the tessellation lattice are shared by every strip. */
    fun spillway(s: SpillwayShell,frame: SpillwaySlicePayload,base: Int,sample: (Int,Int)->Pair<Int,Int>) {
        val alpha=WaterFlecks.spillwayAlpha(frame.strength) shl 24
        val curtain=WaterFlecks.Curtain(base,time)
        val zBack=s.z1-if (s.back) 3 else 0
        val slope=1.85*frame.fill/255.0/(s.n*16-3)
        val up=Vec3(s.face.stepX*slope,1.0,s.face.stepZ*slope).normalize()
        val phase=(-time*.115).mod(1.0)
        val right=s.face.clockWise
        for ((i,strip) in SpillwayLayout.strips(s.start,s.end).withIndex()) {
            val jet=strip.jet(s.z0)
            val l=sample(strip.x0,s.z0); val r=sample(strip.x1,s.z0)
            val lb=sample(strip.x0,zBack); val rb=sample(strip.x1,zBack)
            // Split each collision strip into 2px lanes. Keep geometry and light samples per
            // original row, not per lane, so long curtains need no per-vertex Vec3 or Pair.
            fun span(a: Vec3,b: Vec3,va: Double,vb: Double,na: Vec3,nb: Vec3,ta: Double,tb: Double,
                     da: Float = 0f,db: Float = 0f) {
                val sa=WaterFlecks.fallSpeed(-jet.dz,ta); val sb=WaterFlecks.fallSpeed(-jet.dz,tb)
                fun vertex(p: Vec3,x: Int,v: Double,n: Vec3,t: Double,speed: Double,depth: Float) {
                    val w=(x-strip.x0).toFloat()/strip.width
                    fun interpolate(l0: Int,r0: Int,l1: Int,r1: Int): Int {
                        val first=FastColor.ARGB32.lerp(w,l0,r0)
                        return if (depth==0f) first else FastColor.ARGB32.lerp(depth,first,FastColor.ARGB32.lerp(w,l1,r1))
                    }
                    val tint=curtain.tint(alpha or water(interpolate(l.first,r.first,lb.first,rb.first)),x/16.0,t,speed)
                    val lit=interpolate(l.second,r.second,lb.second,rb.second)
                    val offset=(x-(strip.x0+strip.x1)*.5)/16
                    val u=(base.mod(2)+x/16.0)*.5
                    out.addVertex(pose,(p.x+right.stepX*offset).toFloat(),p.y.toFloat(),(p.z+right.stepZ*offset).toFloat())
                        .setColor(tint).setUv(flow.getU(u.coerceIn(.001,.999).toFloat()),flow.getV(v.coerceIn(.001,.999).toFloat()))
                        .setOverlay(overlay).setLight(lit).setNormal(pose,n.x.toFloat(),n.y.toFloat(),n.z.toFloat())
                }
                for (x in strip.x0 until strip.x1 step 2) {
                    val end=minOf(strip.x1,x+2)
                    vertex(a,x,va,na,ta,sa,da); vertex(a,end,va,na,ta,sa,da)
                    vertex(b,end,vb,nb,tb,sb,db); vertex(b,x,vb,nb,tb,sb,db)
                }
            }
            val start=ParkworkFlow.point(jet,0.0,s.face)
            fun top(z: Double) = start.add(s.face.stepX*(s.z0-z)/16,slope*(s.depth+z)/16,s.face.stepZ*(s.z0-z)/16)
            // The top is upstream of the lip. Use the actual launch speed in pixels per second.
            fun travel(z: Double) = (s.depth+z)/(16*jet.dz)
            fun depth(z: Double) = ((z-s.z0)/(zBack-s.z0)).toFloat()
            var z=s.z0.toDouble()
            var v=(phase-(s.depth+z)/32).mod(1.0)
            while (z<zBack-1e-7) {
                if (v<1e-7) v=1.0
                val cut=floor(z+1e-7)+1
                val next=minOf(zBack.toDouble(),z+v*32,cut)
                val a=top(z); val b=top(next); val end=v-(next-z)/32
                span(b,a,end,v,up,up,travel(next),travel(z),depth(next),depth(z))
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
                span(a,b,v,end,n0,n1,t/16,next/16)
                t=next; v=end
            }
        }
    }

    fun bucket(spec: WorkSpec, face: Direction, angle: Double, fill: Double, ends: IntArray) {
        val flowing = ends.any { it != 0 }
        val curtain=if (flowing) WaterFlecks.Curtain(0,time) else null
        val width=spec.jets.first().width*spec.jets.size/16
        val launch=abs(spec.jets.first().dz)
        BucketSheet.parkwork(spec,face,angle,fill,ends,time,BucketSheet.TimedSink { a,b,c,d,v0,v1,u0,u1,t0,t1 ->
            quad(a,b,c,d,v0,v1,flowing,u0,u1,curtain,(u0-.5)*width,(u1-.5)*width,t0,t1,launch)
        })
    }
    fun weir(spec: WorkSpec, face: Direction, fill: Double) {
        val r=spec.size.span*8.0; val y=9.04+1.85*fill; val x=r-2.04
        quad(point(-x,y,r-3.02,face),point(x,y,r-3.02,face),point(x,9.04,-r,face),point(-x,9.04,-r,face),
            u1=1.0,curtain=WaterFlecks.Curtain(0,time),x0=-x/16,x1=x/16,t0=-(2*r-3.02)/(16*1.25))
    }
    fun drain(spec: WorkSpec, box: AABB, fill: Double) {
        val n=spec.size.span; val r=(8*n-2.0)/16; val y=box.maxY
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
        // One outlet at the original anchor. Added strips flow toward it without stretching the vortex.
        fun wing(dx: Int,dz: Int,length: Double) {
            var u=.0
            fun point(d: Double,s: Double) = Vec3(.5+dx*(r+d)-dz*s,y,.5+dz*(r+d)+dx*s)
            val phase=(-time/55).mod(1.0)*.45
            while (u<length) {
                val v=minOf(u+1,length)
                var a= -r
                while (a<r) {
                    val b=minOf(a+1,r)
                    quad(point(u,a),point(u,b),point(v,b),point(v,a),phase,phase+.55*(v-u),true)
                    a=b
                }
                u=v
            }
        }
        wing(-1,0,.5-r-box.minX); wing(1,0,box.maxX-.5-r)
        wing(0,-1,.5-r-box.minZ); wing(0,1,box.maxZ-.5-r)
    }
    companion object {
        private val WHIRLPOOL = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/park_whirlpool")
        private val FOAM = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/park_foam")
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
