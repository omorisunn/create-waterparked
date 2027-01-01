package net.omori_sunny.create_waterparked.client.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.parkwork.Jet
import net.omori_sunny.create_waterparked.content.parkwork.NozzleMotion
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** A stream has two moving cross sections. Adjacent spans share the same four
 * corners, so bending at the crest cannot open a crack in either side.
 * Texture space is two blocks square and repeats every 32 texels. */
internal class JetMesh(private val sink: Sink) {
    fun interface Sink {
        fun vertex(x: Float,y: Float,z: Float,u: Float,v: Float,
                   nx: Float,ny: Float,nz: Float,shine: Int)
    }

    private class Ring {
        var x = .0
        var y = .0
        var z = .0
        var sx = .0
        var sz = .0
        var bx = .0
        var by = .0
        var bz = .0
        var scale = 1.0
        var glint = 0

        fun set(px: Double,py: Double,pz: Double,dx: Double,dy: Double,dz: Double, previous: Ring? = null) {
            scale = 1.0
            glint = 0
            x = px
            y = py
            z = pz
            val h2 = dx*dx+dz*dz
            if (h2 < 1e-14) {
                // Keep the last horizontal direction when an arc turns into
                // a vertical fall. A fixed X tangent would invert a southbound
                // rim and cancel two face normals at the join.
                sx = previous?.sx ?: 1.0
                sz = previous?.sz ?: .0
                val sign = if (dy >= .0) 1.0 else -1.0
                bx = sz*sign
                by = .0
                bz = -sx*sign
                return
            }
            val h = sqrt(h2)
            val inv = 1.0/sqrt(h2+dy*dy)
            sx = -dz/h
            sz = dx/h
            bx = sz*dy*inv
            by = -h*inv
            bz = -sx*dy*inv
        }
    }

    private var a = Ring()
    private var b = Ring()
    private var radius = .0
    private var widthUV = .0
    private var phase = .0
    private var sides = 4
    private var density = .5

    fun stream(jet: Jet, face: Direction, stop: Double, time: Double, near: Boolean,
               port: NozzleMotion.Port? = null) {
        val pressure = port?.pressure(time) ?: 1.0
        val end = minOf(jet.end,stop) * if (jet.straightUp) pressure else 1.0
        if (!end.isFinite() || end <= .0) return
        val vx = (-jet.dx*face.stepZ-jet.dz*face.stepX)/16
        val vz = (jet.dx*face.stepX-jet.dz*face.stepZ)/16
        val originX = .5-(jet.x*face.stepZ+jet.z*face.stepX)/16
        val originZ = .5+(jet.x*face.stepX-jet.z*face.stepZ)/16
        start(jet.width/16, time, .5, near)
        a.set(originX,jet.y/16,originZ,vx,jet.dy/16,vz)
        if (port != null) a.scale = pressure
        // A one-tick chord deviates from the ballistic trajectory by at most
        // 1/64 block. Keep arc samples fixed as the advancing front moves.
        // Only vertical plumes need extra rings to round the shoulder.
        val rings = if (port != null && jet.straightUp && near) 5 else 1
        val dt = if (near) 1.0 else 2.0
        var i = 0
        var t = .0
        while (t < end) {
            ++i
            t = if (jet.vertical) (if (i == rings) end else end*i/rings) else minOf(t+dt,end)
            b.set(originX+vx*t,jet.height(t)/16,originZ+vz*t,vx,(jet.dy-2*t)/16,vz)
            if (port != null) {
                val flow = if (jet.straightUp) pressure else port.at(time,jet,t)
                b.profile(jet,time,t,end,flow,near)
            }
            span()
        }
        if (jet.straightUp && near) cap()
    }

    private fun Ring.profile(jet: Jet, time: Double, t: Double, end: Double, flow: Double, near: Boolean) {
        if (flow <= .0) { scale = .0; return }
        // At the apex the jet spreads out, then thins as gravity accelerates
        // the falling water. Anchor the ripples to the outlet and flight time,
        // independent of clipping, texture wraps and frame rate.
        val crest = if (jet.straightUp) t/end else 2*t/jet.dy
        val ripple = if (near) .045*sin(t*1.6-time*.36+jet.x*.3-jet.z*.2) else .0
        if (jet.straightUp) {
            val shoulder = maxOf(.0,1-abs(crest-.8)*4)
            val cap = if (crest == 1.0) .55 else 1.0
            scale = flow*(1-.25*crest+.32*shoulder+ripple)*cap
            if (crest >= .79) glint = 1
        } else {
            val crown = maxOf(.0,1-abs(crest-1))
            scale = flow*(1+.16*crown-.30*(crest-1).coerceIn(.0,1.0)+ripple)
            if (crown > .75) glint = 1
        }
    }

    /** Micro coordinates are converted to the renderer's existing 1/48-block
     * pose. Two texture pixels per micro-model unit would oversample the stream.
     * At 32 px/block one source pixel spans 1.5 local units. */
    fun micro(path: List<MicroPoint>, width: Double, time: Double, offset: Vec3, near: Boolean, cutout: Boolean,
              fixture: WaterFixture? = null) {
        if (path.size < 2) return
        start(width,time,1.0/48,near)
        if (cutout) sides = 4 // cutout culls the back face of each strip
        // The server probes these short arcs at 32 and 24 steps for cell
        // collisions. Eight fixed intervals suffice at every viewing distance.
        // Keep the lip, crest and last two joins (clipped or vertical) intact.
        val stride = if (path.size <= 8) 1 else when (fixture) {
            WaterFixture.BALL_SPOUT -> 4
            WaterFixture.DIVING_PLATFORM, WaterFixture.WHIRLPOOL_JET, WaterFixture.POLO_GOAL -> 3
            else -> 1
        }
        for (i in path.indices) {
            val p = path[i]
            val from = path[maxOf(i-1,0)]
            val to = path[minOf(i+1,path.lastIndex)]
            if (stride > 1 && i > 1 && i < path.lastIndex-2 && i % stride != 0 &&
                (p.y < from.y || p.y < to.y)) continue
            // Preserve the original high-resolution tangents at every retained sample.
            val ring = if (i == 0) a else b
            ring.set(p.x*16+offset.x,p.y*16+offset.y,p.z*16+offset.z,
                to.x-from.x,to.y-from.y,to.z-from.z,if (i > 0) a else null)
            if (i > 0) span()
        }
    }

    private fun start(width: Double,time: Double,scale: Double,near: Boolean) {
        radius = width*.5
        density = scale
        widthUV = (width*scale).coerceIn(.0,.5)
        phase = (-time/23).mod(1.0)
        // The thinnest shower drops are less than one pixel across. Crossed
        // planes stay visible edge-on and skip the two occluded faces.
        sides = if (near && widthUV >= 1.0/32) 4 else 2
    }

    private fun span() {
        val dx = b.x-a.x
        val dy = b.y-a.y
        val dz = b.z-a.z
        val length = sqrt(dx*dx+dy*dy+dz*dz)*density
        if (length < 1e-8) return
        var used = .0
        if (a.scale == .0 && b.scale == .0) {
            // Preserve the moving texture phase across a gap in a burst.
            phase = (phase+length).mod(1.0)
            used = length
        }
        while (used < length-1e-9) {
            val len = minOf(1.0-phase,length-used)
            val t0 = used/length
            val t1 = (used+len)/length
            if (len > 1e-9) {
                val v0 = phase.toFloat()
                val v1 = (phase+len).toFloat()
                val rim = if (sides == 4) 1 else 0
                face(-1,-rim,1,-rim,0,-1,t0,t1,v0,v1,.0)
                face(rim,-1,rim,1,1,0,t0,t1,v0,v1,.15625)
                if (rim == 1) {
                    face(1,1,-1,1,0,1,t0,t1,v0,v1,.3125)
                    face(-1,1,-1,-1,-1,0,t0,t1,v0,v1,.46875)
                }
            }
            phase += len
            if (phase >= 1.0-1e-9) phase = .0
            used += len
        }
        val swap = a
        a = b
        b = swap
    }

    private fun face(sa: Int,ba: Int,sb: Int,bb: Int,sn: Int,bn: Int,t0: Double,t1: Double,
                     v0: Float,v1: Float,u0: Double) {
        val nx = sn*(a.sx+b.sx)+bn*(a.bx+b.bx)
        val ny = bn*(a.by+b.by)
        val nz = sn*(a.sz+b.sz)+bn*(a.bz+b.bz)
        val n2 = nx*nx+ny*ny+nz*nz
        if (n2 < 1e-12) return
        val inv = 1.0/sqrt(n2)
        val x = (nx*inv).toFloat()
        val y = (ny*inv).toFloat()
        val z = (nz*inv).toFloat()
        // A bright sky-facing edge, a cooler underside and a narrow highlight.
        val tone = minOf(2,maxOf(a.glint,b.glint) + (if (y > .33f) 2 else if (y < -.33f) 0 else 1))
        val ra = radius*a.scale
        val rb = radius*b.scale
        fun vertex(s: Int,h: Int,t: Double,u: Double,v: Float,shine: Int) {
            val px = a.x+ra*(s*a.sx+h*a.bx)
            val py = a.y+ra*h*a.by
            val pz = a.z+ra*(s*a.sz+h*a.bz)
            val qx = b.x+rb*(s*b.sx+h*b.bx)
            val qy = b.y+rb*h*b.by
            val qz = b.z+rb*(s*b.sz+h*b.bz)
            sink.vertex((px+(qx-px)*t).toFloat(),(py+(qy-py)*t).toFloat(),(pz+(qz-pz)*t).toFloat(),
                u.toFloat(),v,x,y,z,shine)
        }
        vertex(sa,ba,t0,u0,v0,tone+1)
        vertex(sb,bb,t0,u0+widthUV,v0,tone)
        vertex(sb,bb,t1,u0+widthUV,v1,tone)
        vertex(sa,ba,t1,u0,v1,tone+1)
    }

    private fun cap() {
        val u = widthUV.toFloat()
        fun corner(s: Double,b: Double,tu: Float,tv: Float) {
            sink.vertex((a.x+s*radius*a.scale).toFloat(),a.y.toFloat(),(a.z-b*radius*a.scale).toFloat(),tu,tv,0f,1f,0f,3)
        }
        corner(-1.0,-1.0,0f,0f)
        corner(1.0,-1.0,u,0f)
        corner(1.0,1.0,u,u)
        corner(-1.0,1.0,0f,u)
    }
}
