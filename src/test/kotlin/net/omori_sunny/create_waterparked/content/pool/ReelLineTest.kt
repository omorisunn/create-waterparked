package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.park.RescueAid
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

class ReelLineTest {
    @Test
    fun finalFlightStepStopsAtTheThreeDimensionalRopeLimit() {
        val random = Random(91)
        val spool = Vec3(-2035.3, 64.5, 3011.0)
        val reach = RescueAid.REEL_REACH
        repeat(3000) {
            fun vector() = Vec3(random.nextDouble(-1.0, 1.0), random.nextDouble(-1.0, 1.0), random.nextDouble(-1.0, 1.0))
            val start = spool.add(vector().normalize().scale(random.nextDouble(0.0, reach)))
            val velocity = vector().scale(4.0)
            val result = ReelLine.limit(spool, start, velocity)
            val unrestricted = start.add(velocity)
            if (unrestricted.distanceTo(spool) <= reach) check(result == unrestricted)
            else {
                check(abs(result.distanceTo(spool) - reach) < 1e-8)
                check(result.subtract(start).cross(velocity).length() < 1e-8)
                check(result.subtract(start).dot(velocity) in 0.0..velocity.lengthSqr())
            }
        }
        val rim = spool.add(.0, -reach, .0)
        check(ReelLine.limit(spool, rim, Vec3.ZERO) == rim)
        check(ReelLine.limit(spool, rim, Vec3(.0, -1.0, .0)) == rim)
        check(ReelLine.limit(spool, rim, Vec3(.0, 1.0, .0)) == rim.add(.0, 1.0, .0))
    }
}
