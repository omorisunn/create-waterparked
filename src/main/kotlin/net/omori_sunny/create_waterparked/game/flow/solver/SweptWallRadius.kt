package net.omori_sunny.create_waterparked.game.flow.solver

import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import kotlin.math.max

/**
 * Bound a wall throughout one frame interval. Radius and angular multipliers
 * interpolate separately, so their product can peak between the two frames.
 * The linear blend of the two profile maxima bounds every angular sample.
 */
internal fun sweptWallRadius(a: Frame, b: Frame,
                             ma: Float = a.maxMultiplier, mb: Float = b.maxMultiplier): Double {
    val endpoints = max(a.radius*ma,b.radius*mb).toDouble()
    // A missing profile takes the other frame's shape throughout the open
    // interval (SlideProfile.blendShared), while the exact knot stays circular.
    if (a.profile == null) return max(endpoints,(a.radius*mb).toDouble())
    if (b.profile == null) return max(endpoints,(b.radius*ma).toDouble())
    val dr = b.radius.toDouble()-a.radius
    val dm = mb.toDouble()-ma
    if (dr*dm >= 0.0) return endpoints
    val t = -(a.radius*dm + ma*dr) / (2*dr*dm)
    if (t <= 0.0 || t >= 1.0) return endpoints
    return max(endpoints,(a.radius+dr*t)*(ma+dm*t))
}
