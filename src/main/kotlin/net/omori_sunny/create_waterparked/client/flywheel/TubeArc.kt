package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/** Match the tube shader's eight trapezoids. At an interior boundary the
 * right-hand speed of one interval is the left-hand speed of the next. */
internal object TubeArc {
    fun length(start: Vec3, end: Vec3, incoming: Vec3, outgoing: Vec3, stop: Float = 1f): Float {
        if (stop == 0f) return 0f
        val h = start.distanceTo(end) / 3.0
        val bx = start.x + incoming.x * h
        val by = start.y + incoming.y * h
        val bz = start.z + incoming.z * h
        val cx = end.x - outgoing.x * h
        val cy = end.y - outgoing.y * h
        val cz = end.z - outgoing.z * h

        fun speed(t: Float): Double {
            val r = 1f - t
            val a = 3.0 * r * r
            val b = 6.0 * r * t
            val c = 3.0 * t * t
            val x = (bx - start.x)*a + (cx - bx)*b + (end.x - cx)*c
            val y = (by - start.y)*a + (cy - by)*b + (end.y - cy)*c
            val z = (bz - start.z)*a + (cz - bz)*b + (end.z - cz)*c
            return sqrt(x*x + y*y + z*z)
        }

        var value = 0.0
        var left = 0f
        var first = speed(left)
        for (i in 1..8) {
            val right = stop * i / 8f
            val last = speed(right)
            value += (first + last) * .5 * (right - left)
            first = last
            left = right
        }
        return value.toFloat()
    }
}
