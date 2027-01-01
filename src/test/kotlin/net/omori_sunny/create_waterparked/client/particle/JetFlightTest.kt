package net.omori_sunny.create_waterparked.client.particle

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.MachineResourceChecks
import net.omori_sunny.create_waterparked.content.park.BlasterJet
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class JetFlightTest {
    @Test
    fun muzzleAtBothPolesAndWorldBorder() {
        val eye = Vec3(29_999_910.33, -10.4, -29_999_988.32)
        for (pitch in -90..90 step 15) for (yaw in -180..180 step 15) {
            val p = Math.toRadians(pitch.toDouble())
            val a = Math.toRadians(yaw.toDouble())
            val aim = Vec3(-sin(a) * cos(p), -sin(p), cos(a) * cos(p))
            for (length in listOf(.05, .2, 1.0, 4.0, 8.5, 10.0)) {
                val left = BlasterJet.muzzle(eye, aim, yaw.toFloat(), false, length)
                val right = BlasterJet.muzzle(eye, aim, yaw.toFloat(), true, length)
                val contact = eye.add(aim.scale(length))
                check(left.distanceTo(right) in 0.01..0.421)
                check(abs(left.distanceTo(contact) - right.distanceTo(contact)) < .0000001)
                for (start in listOf(left, right)) {
                    check(start.subtract(eye).dot(aim) in .0..length)
                    val d = contact.subtract(start)
                    val x = d.x.toFloat().toDouble()
                    val y = d.y.toFloat().toDouble()
                    val z = d.z.toFloat().toDouble()
                    check(JetFlight.valid(x, y, z))
                    check(start.add(x, y, z).distanceTo(contact) < .000001)
                }
            }
        }
        for (bad in listOf(.0, .00001, Double.POSITIVE_INFINITY, Double.NaN, -11.0))
            check(!JetFlight.valid(.0, .0, bad))
    }

    @Test
    fun staysInsideCullBoundsAndBudget() {
        for (delta in listOf(Vec3(0.0, 10.0, .0), Vec3(.0, -.1, .0), Vec3(-4.0, -5.0, 7.0), Vec3(10.0, .0, .0)))
            for (wet in listOf(false, true)) for (contact in listOf(false, true)) {
                val jet = JetFlight(delta.x, delta.y, delta.z, contact, wet, .876)
                for (budget in listOf(0, 1, 3, 7, 8, 14, 17, 18, 4096)) {
                    var peak = 0
                    var last = -1.0
                    for (tick in 0..jet.duration*40) {
                        val t = tick / 40.0
                        var count = 0
                        jet.sample(t, budget, { from, to, width, alpha ->
                            check(from >= .0 && to <= 1.000001 && to > from)
                            check(width > 0 && alpha in 0..255)
                            check(jet.arc(from).isFinite() && jet.arc(to).isFinite())
                            count++
                        }, { x, y, z, radius, alpha ->
                            fun fits(v: Double, max: Double) = v in minOf(max, .0)-.9..maxOf(max, .0)+.9
                            check(fits(x, delta.x) && fits(y, delta.y) && fits(z, delta.z))
                            check(radius in 0.0..0.075 && alpha in 0..255)
                            count++
                        })
                        check(count in 0..minOf(budget, JetFlight.MAX_QUADS))
                        if (count > 0) last = t
                        peak = maxOf(peak, count)
                    }
                    check((peak == 0) == (budget == 0))
                    check(last < jet.duration)
                    if (contact && budget > 0) check(last > jet.travel + 3)
                }
            }
    }

    @Test
    fun bothParticlesUseTheSameAtlasSlots() = with(MachineResourceChecks) {
        val textures = listOf("blaster_jet", "blaster_bead", "blaster_bubble")
        for (sprite in textures) image("particle/$sprite")
        for (id in listOf("blaster_jet", "blaster_hit"))
            check(json("$ASSET/particles/$id.json").getAsJsonArray("textures").map { it.asString } ==
                textures.map { "$MOD:$it" })
    }
}
