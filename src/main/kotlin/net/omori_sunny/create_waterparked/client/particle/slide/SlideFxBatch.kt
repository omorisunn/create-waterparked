package net.omori_sunny.create_waterparked.client.particle.slide

import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.Particle
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.client.particle.SplashTranslucent
import net.omori_sunny.create_waterparked.client.particle.WaterslideSplashParticle
import kotlin.math.*

/** A single particle-engine carrier. Admit near/high-contrast faces first, then draw them back to
 * front. Both passes reuse the same index chains, with no comparator, boxed keys or vertex lists. */
internal class SlideFxBatch(level: ClientLevel, private val fx: FxEmitter) : Particle(level,.0,.0,.0) {
    var heartbeat = fx.tick; private set
    private val candidates = IntArray(12)
    private val depths = IntArray(128)
    private val link = IntArray(fx.pool.active.size)
    private val distance = DoubleArray(link.size)
    private val bucket = IntArray(link.size)
    private val faces = IntArray(link.size)
    private val opacity = IntArray(link.size)
    private val atlas = arrayOfNulls<TextureAtlasSprite>(5*12)
    private val quad = SplashSpecialGeometry()
    private var cx = .0; private var cy = .0; private var cz = .0
    private var u0 = 0f; private var u1 = 0f; private var v0 = 0f; private var v1 = 0f
    private var rgba = 0; private var packed = 0

    override fun getRenderType(): ParticleRenderType = SplashTranslucent
    override fun getRenderBoundingBox(partialTick: Float): AABB = AABB.INFINITE
    override fun tick() { heartbeat = fx.tick }

    override fun render(buffer: VertexConsumer, camera: Camera, partialTick: Float) {
        if (!fx.enabled || !isAlive || !partialTick.isFinite()) return
        val t = partialTick.coerceIn(0f,1f).toDouble()
        val p = fx.pool
        candidates.fill(-1); depths.fill(-1); faces.fill(0)
        // SpriteSet is rebound in place on reload; never reuse the previous frame's atlas UVs.
        for (set in WaterslideSplashParticle.sets.indices) {
            val sprites = WaterslideSplashParticle.sets[set]
            val count = SplashFrames.frameCount(set)
            for (j in 0 until count) atlas[set*12+j] = sprites?.get(j,count-1)
        }
        for (k in 0 until p.count) select(camera,t,p.active[k])
        var coverage = .0
        for (lane in candidates.indices) {
            var next = candidates[lane]
            while (next >= 0) {
                val i = next; next = link[i]
                val d = distance[i]
                val mist = p.kind[i] == SlideFxPool.MIST
                val area = if (mist) .045/(d*d) else .0
                if (area > .016 || coverage+area > .055) continue
                val cost = if (p.kind[i] == SlideFxPool.CROWN) {
                    val lobes = if (d > 22 || fx.detail >= 2) 4 else if (d > 12 || fx.detail > 0) 6 else 8
                    fx.budget.drawGroup(lobes,4)
                } else if (fx.budget.draw(1)) 1 else 0
                if (cost == 0) continue
                coverage += area; faces[i] = cost
                link[i] = depths[bucket[i]]; depths[bucket[i]] = i
            }
        }
        for (j in depths.lastIndex downTo 0) {
            var i = depths[j]
            while (i >= 0) { draw(buffer,camera,t,i); i = link[i] }
        }
    }

    private fun center(cam: Camera, t: Double, i: Int) = with(fx.pool) {
        val eye = cam.position
        cx = px[i] + (x[i]-px[i])*t - eye.x
        cy = py[i] + (y[i]-py[i])*t - eye.y
        cz = pz[i] + (z[i]-pz[i])*t - eye.z
    }

    private fun select(cam: Camera, t: Double, i: Int): Unit = with(fx.pool) {
        center(cam,t,i)
        val k = kind[i]
        val d2 = cx*cx+cy*cy+cz*cz
        val look = cam.lookVector
        val depth = cx*look.x + cy*look.y + cz*look.z
        val mist = k == SlideFxPool.MIST
        val crown = k == SlideFxPool.CROWN
        val ribbon = k == SlideFxPool.SHEET || k == SlideFxPool.THREAD
        val radius = if (crown) size[i]*1.6 else if (ribbon) size[i]+.55 else size[i]+.2
        val far = SlideFxPool.range(k,distantImpact[i])
        if (d2 <= .018 || d2 >= far*far || depth < -radius || !fx.inside(cx,cy,cz,radius)) return
        if (mist && depth < .65) return
        val d = sqrt(d2)
        val u = ((age[i]+t)/life[i]).coerceIn(.0,1.0)
        val fade = 1 - u*u*u
        val near = if (mist) ((d-.9)/1.8) else if (crown || ribbon) ((d-.26)/.75) else ((d-.13)/.32)
        val alpha = when (k) {
            SlideFxPool.MIST -> .46*min(1.0,u*6)
            SlideFxPool.FIZZ -> .72
            SlideFxPool.WAKE -> .55
            SlideFxPool.RING, SlideFxPool.BOIL -> .84
            else -> .97
        }
        val a = (255*alpha*fade*near.coerceIn(.0,1.0)*min(1.0,(far-d)/(far*.22))).toInt()
        if (a < 26 || atlas[sprite[i]*12] == null) return
        opacity[i] = a; distance[i] = d; bucket[i] = (depth*2).toInt().coerceIn(0,depths.lastIndex)
        val group = when { crown || k == SlideFxPool.BOIL || k == SlideFxPool.RING -> 0; mist -> 2; else -> 1 }
        val lane = min(3,(d/16).toInt())*3 + group
        link[i] = candidates[lane]; candidates[lane] = i
    }

    private fun draw(out: VertexConsumer, cam: Camera, t: Double, i: Int): Unit = with(fx.pool) {
        center(cam,t,i)
        val k = kind[i]; val u = ((age[i]+t)/life[i]).coerceIn(.0,1.0)
        val j = fx.fusion.mate[i]
        if (j >= 0 && faces[j] != 0) {
            // Both endpoints must have survived this view's culling and budget. Only the visual
            // centres approach one another; the simulated trajectories and bounce planes stay put.
            val dx = px[j]-px[i] + ((x[j]-px[j])-(x[i]-px[i]))*t
            val dy = py[j]-py[i] + ((y[j]-py[j])-(y[i]-py[i]))*t
            val dz = pz[j]-pz[i] + ((z[j]-pz[j])-(z[i]-pz[i]))*t
            val w = fx.fusion.blend(i,t)
            if (w > .0 && dx*dx+dy*dy+dz*dz <= .36) {
                if (i < j) bridge(out,i,j,dx,dy,dz,w)
                cx += dx*.12*w; cy += dy*.12*w; cz += dz*.12*w
            }
        }
        // Keep a bead intact on its first arc. Break it up only on its final descent.
        val clip = if (bounce[i] == 1) min(.7,u*1.5) else if (bounce[i] == 2) .72 else u
        val texture = atlas[sprite[i]*12 + SplashFrames.offset(k) + SplashFrames.frame(clip)] ?: return
        val du = (texture.u1-texture.u0)*.5f; val dv = (texture.v1-texture.v0)*.5f
        val left = texture.u0 + (palette[i] and 1)*du; val top = texture.v0 + (palette[i] ushr 1)*dv
        // A sub-texel inset plus a transparent one-pixel gutter avoids bleeding adjacent materials.
        u0 = left+du*.008f; u1 = left+du*.992f; v0 = top+dv*.008f; v1 = top+dv*.992f
        rgba = (color[i] and 0xffffff) or (opacity[i] shl 24); packed = light[i]
        val r = size[i]
        if (k == SlideFxPool.CROWN) {
            val count = faces[i]
            val start = (seed[i] and 255)*PI/128
            for (j in 0 until count) {
                val variation = (mix(seed[i]+j*151L) and 255)/255.0
                quad.fin(nx[i],ny[i],nz[i],tx[i],ty[i],tz[i],start+2*PI*j/count,count,r,u,variation)
                emit(out)
            }
            return
        }
        if (SlideFxPool.surface(k)) {
            val growth = if (contracted[i]) 1-u else u
            val radius = r*(.26 + .74*growth*(2-growth))
            val wake = k == SlideFxPool.WAKE
            val span = if (wake && attachment[i] >= 0) min(radius,width[i]*.9) else radius
            quad.surface(nx[i],ny[i],nz[i],tx[i],ty[i],tz[i],span,if (wake) span*.52 else span)
        } else {
            val sheet = k == SlideFxPool.SHEET || k == SlideFxPool.THREAD
            val speed = sqrt(vx[i]*vx[i]+vy[i]*vy[i]+vz[i]*vz[i])
            val h = SplashMotion.stretch(r,speed)
            if (!sheet || !quad.ribbon(vx[i],vy[i],vz[i],cx,cy,cz,r,h)) {
                val right = cam.leftVector; val up = cam.upVector
                val mist = k == SlideFxPool.MIST
                val scale = if (mist) r*(.46+1.4*u) else r*(.74+.36*SplashMotion.burst(u))
                val stretch = if (mist || sprite[i] == SplashFrames.BUBBLE) 1.0 else
                    if (bounce[i] == 2) .8 else 1+min(.34,abs(vy[i])*1.15)
                quad.billboard(-right.x.toDouble(),-right.y.toDouble(),-right.z.toDouble(),
                    up.x.toDouble(),up.y.toDouble(),up.z.toDouble(),scale/sqrt(stretch),scale*stretch)
            }
        }
        emit(out)
    }

    private fun bridge(out: VertexConsumer, i: Int, j: Int, dx: Double, dy: Double, dz: Double, w: Double): Unit = with(fx.pool) {
        val alpha = (min(opacity[i],opacity[j])*w).toInt()
        if (alpha < 26) return
        val surface = SlideFxPool.surface(kind[i])
        val ax = if (surface) nx[i] else cx
        val ay = if (surface) ny[i] else cy
        val az = if (surface) nz[i] else cz
        val foot = min(.105, min(size[i],size[j])*.52)*sqrt(w)
        val waist = foot*(.12+.72*w)
        // Use the solid inner pixels of the first bead, not an extra sprite, texture or shader.
        val texture = atlas[SplashFrames.DROP*12] ?: return
        if (!quad.neck(dx,dy,dz,ax,ay,az,foot,waist,false) || !fx.budget.fuse()) return
        val du = (texture.u1-texture.u0)*.5f; val dv = (texture.v1-texture.v0)*.5f
        val left = texture.u0 + (palette[i] and 1)*du; val top = texture.v0 + (palette[i] ushr 1)*dv
        u0 = left+du*.34f; u1 = left+du*.66f; v0 = top+dv*.38f; v1 = top+dv*.62f
        rgba = (color[i] and 0xffffff) or (alpha shl 24); packed = light[i]
        emit(out)
        quad.neck(dx,dy,dz,ax,ay,az,foot,waist,true)
        packed = light[j]; emit(out)
    }

    private fun emit(out: VertexConsumer) {
        val flip = quad.reverse(cx,cy,cz)
        for (n in 0..3) {
            val j = if (flip) 3-n else n
            out.addVertex((cx+quad.x[j]).toFloat(), (cy+quad.y[j]).toFloat(), (cz+quad.z[j]).toFloat())
                .setUv(if (j == 0 || j == 3) u0 else u1, if (j < 2) v1 else v0).setColor(rgba).setLight(packed)
        }
    }
}
