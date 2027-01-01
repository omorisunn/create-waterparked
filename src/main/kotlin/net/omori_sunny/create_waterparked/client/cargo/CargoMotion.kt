package net.omori_sunny.create_waterparked.client.cargo

import net.minecraft.world.phys.Vec3
import kotlin.math.min

/** Tick endpoints shared by all render passes, including portal cameras. */
internal class CargoMotion(id: Long, point: Vec3) {
    private var start = point
    private var end = point
    private var up = Vec3(0.0, 1.0, 0.0)
    private var nextUp = up
    private var phase = (id % 360) * (Math.PI / 180.0)
    private var turn = 0.0

    fun position(partial: Double): Vec3 = start.lerp(end, partial)
    fun normal(partial: Double): Vec3 = up.lerp(nextUp, partial).normalize()
    fun yaw(partial: Double): Float = (phase + partial * turn).toFloat()

    fun advance(target: Vec3, step: Vec3, normal: Vec3?) {
        start = end
        up = nextUp
        phase = (phase + turn) % (2 * Math.PI)
        // Integrate the local speed first. Only the residual is a network correction:
        // smoothing the full position would make fast items trail behind the extractor.
        val predicted = start.add(step)
        val error = target.subtract(predicted)
        val gap = error.length()
        val speed = step.length()
        if (speed > 4.0 || gap > maxOf(4.0, speed * 3.0)) {
            // A rebuilt path or a stale load should never sweep through unrelated scenery.
            start = target
            end = target
            if (normal != null) { up = normal; nextUp = normal }
            turn = 0.0
            return
        }
        val correction = if (speed < 1e-6) .35 else min(.4 * speed, maxOf(.002, gap * .3))
        end = if (gap <= correction) target else predicted.add(error.scale(correction / gap))
        if (normal != null) {
            nextUp = if (up.dot(normal) < -.99) normal else up.lerp(normal, .5).normalize()
            if (up.dot(nextUp) < -.99) up = nextUp
        }
        // A fast parcel used to tumble a full turn per ~0.94 blocks and strobe at
        // recording frame rates. Keep a continuous, slow drift about the water normal.
        turn = if (speed < 1e-6) 0.0 else min(.14, start.distanceTo(end) * .16)
    }
}
