package net.omori_sunny.create_waterparked.content.park

import net.minecraft.world.phys.Vec3

/** Free flight and buoyancy, before the ball resolves its collisions. */
internal object BeachBallMotion {
    const val RADIUS = .375
    const val SAMPLE = .01

    fun drag(wet: Boolean) = if (wet) .94 else .99
    fun vertical(speed: Double, wet: Boolean, depth: Double) =
        if (wet) speed*.85 + ((depth-RADIUS)*.13).coerceIn(-.035,.09) else (speed-.035)*.99

    fun step(velocity: Vec3, wet: Boolean, depth: Double = 0.0): Vec3 {
        val drag = drag(wet)
        return Vec3(velocity.x*drag,vertical(velocity.y,wet,depth),velocity.z*drag)
    }
}
