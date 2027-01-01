package net.omori_sunny.create_waterparked.client.editor

import net.minecraft.world.phys.Vec3

/**
 * A one-dimensional handle in slide space. Fix the drag plane on press so
 * an off-centre grab stays under the cursor without changing its starting value.
 * Looking straight along the handle leaves no projected direction.
 * In that case use screen up for the entire gesture, including the release.
 */
internal class SlideAxisDrag(
    private val tip: Vec3,
    outward: Vec3,
    eye: Vec3,
    view: Vec3,
    screenUp: Vec3
) {
    private val axis: Vec3
    private val normal: Vec3
    private val grabOffset: Double

    init {
        val look = view.normalize()
        val radial = outward.normalize()
        val projected = look.subtract(radial.scale(look.dot(radial)))
        if (projected.lengthSqr() >= .09) {
            axis = radial
            normal = projected.normalize()
        } else {
            normal = look
            axis = screenUp.subtract(look.scale(screenUp.dot(look))).normalize()
        }
        grabOffset = position(eye, look)
    }

    private fun position(eye: Vec3, view: Vec3): Double {
        val ray = view.normalize()
        val denominator = ray.dot(normal)
        if (denominator < .025) return Double.NaN
        val origin = eye.subtract(tip)
        val depth = -origin.dot(normal) / denominator
        if (depth < 0) return Double.NaN
        return origin.dot(axis) + ray.dot(axis) * depth
    }

    fun displacement(eye: Vec3, view: Vec3): Double = position(eye, view) - grabOffset
}

internal class SlideRadiusDrag(
    val start: Float, tip: Vec3, outward: Vec3, eye: Vec3, view: Vec3, screenUp: Vec3
) {
    private val grip = SlideAxisDrag(tip, outward, eye, view, screenUp)

    fun radius(eye: Vec3, view: Vec3, quantize: Boolean): Float {
        val shift = grip.displacement(eye, view)
        if (!shift.isFinite()) return Float.NaN
        return (start + if (quantize) Math.round(shift * 20) / 20.0 else shift).toFloat()
    }
}
