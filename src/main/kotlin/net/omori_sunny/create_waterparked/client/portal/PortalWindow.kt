package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import org.joml.Matrix4f
import org.joml.Vector4f
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Bound the actual aperture in clip space. Render only that part of the
 * secondary frustum, at the main view's pixel density. Keep one target size
 * for all perspectives in a frame so a shader pack never ping-pongs sizes. */
internal class PortalWindow private constructor(val x: Float, val y: Float, val tier: Int, val bounds: Bounds) {
    /** Bounds in the current parent target. Rebase at each cropped child. */
    class Bounds(val left: Float, val bottom: Float, val right: Float, val top: Float) {
        fun crop(crop: Crop): Bounds = if (crop === Crop.FULL) this else Bounds(
            maxOf(-1f,left*crop.scaleX+crop.shiftX), maxOf(-1f,bottom*crop.scaleY+crop.shiftY),
            minOf(1f,right*crop.scaleX+crop.shiftX), minOf(1f,top*crop.scaleY+crop.shiftY))

        fun intersect(other: Bounds, width: Int, height: Int): Bounds? {
            val l = maxOf(left,other.left)
            val b = maxOf(bottom,other.bottom)
            val r = minOf(right,other.right)
            val t = minOf(top,other.top)
            // A portal smaller than half a target pixel cannot carry another view.
            if ((r-l)*width < 1f || (t-b)*height < 1f) return null
            return Bounds(l,b,r,t)
        }
    }

    class Crop(val scaleX: Float, val scaleY: Float, val shiftX: Float, val shiftY: Float) {
        fun projection(p: Matrix4f): Matrix4f = if (this === FULL) p else
            Matrix4f().translation(shiftX,shiftY,0f).scale(scaleX,scaleY,1f).mul(p)

        companion object {
            val FULL = Crop(1f,1f,0f,0f)
        }
    }

    fun crop(width: Int, height: Int, w: Int, h: Int): Crop {
        if (w == width && h == height) return Crop.FULL
        // An integral offset keeps texel centres aligned. Iris gets a
        // symmetric frustum even on an odd-sized window.
        fun shift(center: Float, full: Int, cut: Int): Float {
            if (center == 0f) return 0f
            val extra = full - cut
            val offset = ((center*full + extra)*.5f).roundToInt().coerceIn(0,extra)
            return (extra - 2f*offset)/cut
        }
        return Crop(width.toFloat()/w,height.toFloat()/h,shift(x,width,w),shift(y,height,h))
    }

    /** Expand immediately, shrink only after a sustained reduction. */
    class Budget {
        var tier = 0
            private set
        private var smallSince = -1L
        fun reset() { tier = 0; smallSince = -1L }

        fun select(request: Int, now: Long): Int {
            if (request >= tier) {
                tier = request
                smallSince = -1L
            } else if (smallSince < 0L) smallSince = now
            else if (now-smallSince >= 500_000_000L) {
                tier = request
                smallSince = -1L
            }
            return tier
        }
    }

    companion object {
        const val FULL = 8
        private val entire = PortalWindow(0f,0f,FULL,Bounds(-1f,-1f,1f,1f))
        fun dimension(size: Int, tier: Int) = ((size*tier+FULL-1)/FULL).coerceAtLeast(1)

        // Never reduce the pixel density. Preserve some guard space for tiny
        // grandchildren and avoid allocating a succession of 2x1 targets.
        fun nestedDimension(size: Int, tier: Int) = dimension(size,tier).coerceAtLeast(32).coerceAtMost(size)

        fun project(frame: PortalFrame, points: List<PortalRim.Point>, vp: Matrix4f, eye: Vec3,
                    width: Int, height: Int, shader: Boolean): PortalWindow? {
            if (points.isEmpty()) return null
            val origin = frame.center.subtract(eye)
            val p = Vector4f()
            var loX = 1f
            var loY = 1f
            var hiX = -1f
            var hiY = -1f
            var behind = false
            var outside = 31
            for (v in points) {
                val u = frame.lateral
                val t = frame.up
                vp.transform(p.set((origin.x+u.x*v.x+t.x*v.y).toFloat(),
                    (origin.y+u.y*v.x+t.y*v.y).toFloat(), (origin.z+u.z*v.x+t.z*v.y).toFloat(),1f))
                // The composite deliberately skips GL's normal near plane.
                // Only reject if *all* vertices fail the same side or eye plane.
                if (p.w > 0f) outside = outside and 30
                if (p.x >= -p.w) outside = outside and 29
                if (p.x <= p.w) outside = outside and 27
                if (p.y >= -p.w) outside = outside and 23
                if (p.y <= p.w) outside = outside and 15
                if (p.w <= .003f) {
                    behind = true
                    continue
                }
                val x = p.x / p.w
                val y = p.y / p.w
                loX = minOf(loX,x)
                loY = minOf(loY,y)
                hiX = maxOf(hiX,x)
                hiY = maxOf(hiY,y)
            }
            if (outside != 0) return null
            if (behind) return entire
            loX = maxOf(-1f,loX)
            loY = maxOf(-1f,loY)
            hiX = minOf(1f,hiX)
            hiY = minOf(1f,hiY)
            // Some packs reconstruct view rays assuming a centred frustum.
            // Leave room for neighbouring pixels in post-processing kernels.
            val x = if (shader) 0f else (loX+hiX)*.5f
            val y = if (shader) 0f else (loY+hiY)*.5f
            val margin = if (shader) 48f else 6f
            val extent = maxOf(maxOf(abs(loX-x),abs(hiX-x))+margin/width,
                maxOf(abs(loY-y),abs(hiY-y))+margin/height)
            val tiers = ceil(extent*FULL).toInt()
            val tier = when {
                !shader && tiers <= 1 -> 1
                // A centred distant opening also fits a quarter-size Iris
                // target. Keep both axes large enough for the pack's bloom
                // pyramid, even in a small or portrait game window.
                tiers <= 2 && (!shader || minOf(width,height) >= 512) -> 2
                tiers <= 4 -> 4
                tiers <= 6 -> 6
                else -> FULL
            }
            return PortalWindow(x,y,tier,Bounds(loX,loY,hiX,hiY))
        }
    }
}
