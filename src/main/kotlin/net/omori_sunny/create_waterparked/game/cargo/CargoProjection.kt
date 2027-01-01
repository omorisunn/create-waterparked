package net.omori_sunny.create_waterparked.game.cargo

import net.minecraft.world.phys.Vec3

/**
 * World-space fallback when the client's flow mesh is late, clipped or out of view.
 * Both ends derive the same velocity from two transmitted points, in blocks/tick.
 * No extra fields on the wire and no local guess about which branch a parcel takes.
 */
internal class CargoProjection(val tick: Long, val point: Vec3, val moving: Boolean, previous: CargoProjection?) {
    val step: Vec3? = if (!moving || previous?.moving != true || tick - previous.tick !in 1..10) null
        else point.subtract(previous.point).scale(1.0 / (tick - previous.tick)).takeIf { it.lengthSqr() <= 3.0 * 3.0 }

    fun at(age: Int): Vec3 = if (step == null || age <= 0) point else point.add(step.scale(age.coerceAtMost(10).toDouble()))

    // Prime newly visible moving loads, then keep the regular ten-tick heartbeat
    // on straight runs. Correct a diverging chord sooner on bends and ramps.
    fun diverges(now: Long, next: Vec3): Boolean {
        val dt = now - tick
        if (step == null) return dt > 0
        if (dt < 3) return false
        val dx = next.x - point.x - step.x * dt
        val dy = next.y - point.y - step.y * dt
        val dz = next.z - point.z - step.z * dt
        return dx * dx + dy * dy + dz * dz > .25 * .25
    }
}
