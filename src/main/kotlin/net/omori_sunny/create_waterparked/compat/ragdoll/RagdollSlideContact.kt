package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import net.omori_sunny.create_waterparked.game.flow.solver.FlowMath
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.flow.solver.wall
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class Section(shape: FrozenEdge, val frame: Frame, p: Vec3, fallback: Vec3) {
    private val q = p.subtract(frame.center)
    private val radial = q.subtract(frame.tangent.scale(q.dot(frame.tangent)))
    val r = radial.length()
    val normal = if (r > 1e-7) radial.scale(1.0 / r) else fallback
    val angle = atan2(normal.dot(frame.up), normal.dot(frame.lateral))
    val wall = frame.wall(angle)
    val gap = wall - CompatRules.MARGIN - r
    val solid = WaterslideSectorLayout.sectorAt(shape.placed, Math.toDegrees(angle).toFloat())?.sector?.material == SectorMaterial.BLOCK
    val escaped get() = !solid && r > wall
    fun approaching(v: Vec3) = escaped && r - wall <= .55 && v.dot(normal) < .0
    val valid get() = wall > CompatRules.MARGIN && gap.isFinite() && (!solid || gap >= -.5)
}

/** Once-per-tick flow and attachment drive at the torso. Wall contacts run per rigid part. */
internal class RagdollSlideContact(private val shape: FrozenEdge, arc: Double,
                                   p: Vec3, private val v: Vec3, normal: Vec3) {
    val here = Section(shape, shape.frame(arc), p, normal)
    private val tangent = here.frame.tangent
    val axial = v.dot(tangent)
    private var drive = Vec3.ZERO
    private var minAxial = Double.NEGATIVE_INFINITY
    private var maxAxial = Double.POSITIVE_INFINITY

    // Last tick's torso response must not also be applied to the same body by
    // the wall solver. A brake or nearby door gets priority over all six parts.
    var torsoDriven = false
        private set
    val allowsWallDrive get() = axial - 1.0 >= minAxial && axial + 1.0 <= maxAxial

    fun water(film: SurfaceCrossSection, signedSpeed: Double, response: Double, maxAcceleration: Double = 20.0) {
        if (!here.solid) return
        val bottom = if (film.thickness > .0) FlowMath.bottom(here.wall) else film.surfaceRadius
        val wet = CompatRules.contact(here.r, here.angle, film.centerAngle, film.halfAngle, bottom) { x ->
            SurfaceProfileBuilder.surfaceRadiusAt(film, bottom, x)
        }
        val push = CompatRules.wetDelta(signedSpeed,axial,wet,response,maxAcceleration = maxAcceleration)
        if (push != .0) {
            drive = drive.add(tangent.scale(push))
            torsoDriven = true
        }
    }

    /** Aim along the measured hit, as with seated riders. A sweep ending
     * on a second edge still uses the first edge's axes for its last pad. */
    fun pulseAlong(leg: FrozenEdge, to: Double, angle: Double, speed: Double) {
        pulse(if (leg === shape) here.frame else leg.frame(to), angle, speed)
    }

    fun pulse(frame: Frame, angle: Double, speed: Double) {
        if (!angle.isFinite() || !speed.isFinite()) return
        drive = drive.add(frame.tangent.scale(cos(angle) * speed)).add(frame.lateral.scale(sin(angle) * speed))
    }

    /** One loss of axial speed at the centre stripe, preserving lateral motion. */
    fun brake(scale: Double) {
        if (!scale.isFinite()) return
        val limit = abs(axial) * scale.coerceIn(.2, 1.0)
        if (axial > .0) maxAxial = minOf(maxAxial, limit)
        if (axial < .0) minAxial = maxOf(minAxial, -limit)
    }

    /** Signed distance in the current primary direction. A gate only opposes travel towards it. */
    fun door(distance: Double, stop: Double) {
        val gap = abs(distance) - maxOf(CompatRules.RADIUS + .08, stop)
        val allowed = approachSpeed(gap.coerceAtLeast(.0))
        if (distance >= .0) maxAxial = minOf(maxAxial, allowed)
        if (distance <= .0) minAxial = maxOf(minAxial, -allowed)
    }

    /** Flow, gates and powered attachments run once per server tick and share a drive budget. */
    fun driveDelta(): Vec3? {
        if (!here.valid || here.escaped || !v.lengthSqr().isFinite() || !drive.lengthSqr().isFinite()) return null
        if (drive == Vec3.ZERO && axial in minAxial..maxAxial) return Vec3.ZERO
        val boost = drive.limit(MAX_DELTA)
        val target = axial + boost.dot(tangent)
        val axialDelta = target.coerceIn(minAxial, maxAxial) - axial
        return boost.withComponent(tangent, axialDelta)
    }

    // Reserve gate braking before spending the remaining drive budget on lateral pulses.
    private fun Vec3.withComponent(axis: Vec3, value: Double): Vec3 {
        val along = value.coerceIn(-MAX_DELTA, MAX_DELTA)
        val remaining = sqrt(MAX_DELTA * MAX_DELTA - along * along)
        return subtract(axis.scale(dot(axis))).limit(remaining).add(axis.scale(along))
    }

    private fun Vec3.limit(max: Double): Vec3 {
        val size = length()
        return if (size > max) scale(max / size) else this
    }

    companion object {
        const val MAX_DELTA = 4.0

        // Invert d = dt * sum(max(speed - i * brake, 0)). Start braking before a one-tick
        // correction would exceed the cap; reserve half of the budget for other contacts.
        private fun approachSpeed(distance: Double): Double {
            val brake = MAX_DELTA * .5
            val steps = ceil(sqrt(.25 + 2 * distance / (brake * CompatRules.DT)) - .5).coerceAtLeast(1.0)
            return distance / (steps * CompatRules.DT) + brake * (steps - 1) * .5
        }

        fun relativeVelocity(access: SlideSpaceAccess, local: Vec3, world: Vec3, velocity: Vec3): Vec3 =
            access.localVector(world, velocity.subtract(access.worldVelocityAt(local)))

        /** Arc coordinates always follow the published edge, even while the body moves backwards. */
        fun entersBand(from: Double, to: Double, center: Double, left: Double, right: Double, entering: Boolean): Boolean {
            val lo = center - left
            val hi = center + right
            return (entering || from !in lo..hi) && minOf(from, to) <= hi && maxOf(from, to) >= lo
        }
    }
}
