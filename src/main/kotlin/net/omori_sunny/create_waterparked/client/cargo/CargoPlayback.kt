package net.omori_sunny.create_waterparked.client.cargo

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.cargo.CargoProjection
import net.omori_sunny.create_waterparked.game.cargo.CargoRules
import net.omori_sunny.create_waterparked.game.flow.api.SlideFlowReadView
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField

/** The server alone selects the next edge, removes loads and commits transfers. */
internal class CargoPlayback(id: Long, first: CargoProjection, s: Double, private var speed: Double) {
    val motion = CargoMotion(id, first.point)
    var projection = first
        private set
    var arc = s
        private set
    private var age = -1
    private var firstFrame = true
    private var surfacePoint: Vec3? = null
    val expired get() = age >= 30

    fun receive(update: CargoProjection, s: Double, velocity: Double) {
        projection = update
        arc = s
        speed = velocity
        age = -1
    }

    fun tick(field: SlideSurfaceField?, view: SlideFlowReadView) {
        age++
        if (expired) return
        if (age in 1..10 && speed != 0.0) {
            val flow = field?.signedSpeedAt(arc)
            if (flow != null) speed = if (flow == 0.0) 0.0 else CargoRules.speed(speed, flow)
            val next = (arc + speed * .05).coerceIn(0.0, field?.length ?: Double.MAX_VALUE)
            if (field != null && flow != null && field.sample(next) == null) speed = 0.0
            else arc = next
        }
        val sample = field?.let { view.surface(it, arc, .5) }
        val point = sample?.let { it.surface.add(it.normal.scale(.15)) }
        val previous = surfacePoint
        // Use the exact displacement around bends. A new keyframe or a missing
        // mesh breaks that pair, so prescribe only the speed and absorb the error.
        val step = when {
            firstFrame || age > 10 || speed == 0.0 -> Vec3.ZERO
            sample == null -> projection.step ?: Vec3.ZERO
            age > 0 && previous != null && point != null -> point.subtract(previous)
            else -> sample.tangent.scale(speed * .05)
        }
        motion.advance(point ?: projection.at(age), step, sample?.normal)
        firstFrame = false
        surfacePoint = point
    }
}
