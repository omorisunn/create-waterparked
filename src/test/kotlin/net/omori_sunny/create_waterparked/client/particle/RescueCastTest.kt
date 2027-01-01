package net.omori_sunny.create_waterparked.client.particle

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import org.junit.jupiter.api.Test
import kotlin.math.abs

class RescueCastTest {
    @Test
    fun signedDisplacementsSurviveVanillaFloatEncoding() {
        val start = Vec3(29_999_891.95, -58.42, -29_999_891.05)
        for (delta in listOf(Vec3(.0, -10.0, .0), Vec3(6.0, .0, -8.0), Vec3(-9.24, -3.4, -1.123),
                Vec3(-.00001, -.1, .00001))) {
            val dx = delta.x.toFloat().toDouble()
            val dy = delta.y.toFloat().toDouble()
            val dz = delta.z.toFloat().toDouble()
            check(RescueCast.valid(dx, dy, dz))
            check(start.add(dx, dy, dz).distanceTo(start.add(delta)) < .000001)
        }
        for (bad in listOf(.0, .00001, 10.1, -11.0, Double.NaN, Double.NEGATIVE_INFINITY))
            check(!RescueCast.valid(.0, bad, .0))
    }

    @Test
    fun closedRingStaysOnTheLineAtEveryAngleAndBudget() {
        val shots = listOf(Vec3(.0, -10.0, .0), Vec3(.01, .2, .0), Vec3(-2.1, -5.1, 1.1),
            Vec3(6.0, .0, 8.0), Vec3(.1, -.4, -.3))
        for (d in shots) for (budget in listOf(0, 1, 4, 7, 8, 9, 11, 17, 18, 8192)) {
            val cast = RescueCast(d.x, d.y, d.z)
            val sides = if (budget >= 11) 8 else if (budget >= 7) 6 else 0
            val knots = minOf(6, budget - sides)
            var peak = 0
            for (n in 0..RescueCast.DURATION * 20) {
                val time = n / 20.0
                var count = 0
                var last = Vec3.ZERO
                var centre = Vec3.ZERO
                var tether = Vec3.ZERO
                fun fits(v: Double, end: Double) = v in minOf(end, .0) - .9..maxOf(end, .0) + .9
                fun inside(x: Double, y: Double, z: Double) =
                    check(fits(x, d.x) && fits(y, d.y) && fits(z, d.z))
                cast.sample(time, budget, { ax, ay, az, bx, by, bz, width, tint, alpha ->
                    check(last.distanceToSqr(Vec3(ax, ay, az)) < 1e-12)
                    inside(bx, by, bz)
                    check(width in .02.. .08 && alpha in 0..255 && tint in 1..0xffffff)
                    last = Vec3(bx, by, bz)
                    if (++count == knots) tether = last
                    if (count > knots) centre = centre.add(last)
                    if (count == knots + sides) check(last.distanceToSqr(tether) < 1e-12)
                }, { x, y, z, radius, alpha ->
                    inside(x, y, z)
                    check(radius in .02.. .06 && alpha in 0..255)
                    count++
                })
                if (sides > 0 && time in RescueCast.IMPACT..RescueCast.DURATION - RescueCast.RETRACT) {
                    check(centre.scale(1.0 / sides).distanceToSqr(d) < 1e-10)
                    check(abs(tether.distanceTo(d) - .49) < 1e-6)
                }
                check(count in 0..minOf(RescueCast.MAX_QUADS, budget))
                if (n == 0 || n == RescueCast.DURATION * 20) check(count == 0)
                peak = maxOf(peak, count)
            }
            check((peak == 0) == (budget == 0))
            if (budget >= RescueCast.MAX_QUADS) check(peak == RescueCast.MAX_QUADS)
        }
    }

    @Test
    fun rescueSpritesUseTheParticleAtlas() = with(MachineResourceChecks) {
        image("particle/rescue_twine")
        image("particle/blaster_bead")
        val textures = json("$ASSET/particles/rescue_line.json").getAsJsonArray("textures")
        check(textures.map { it.asString } == listOf("$MOD:rescue_twine", "$MOD:blaster_bead"))
    }
}
