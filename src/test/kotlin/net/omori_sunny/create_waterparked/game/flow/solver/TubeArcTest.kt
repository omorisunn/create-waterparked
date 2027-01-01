package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeArc
import java.util.Random

/** Reference the former vector implementation, including float rounding of
 * partial intervals at each of the glass border cuts. */
internal object TubeArcTest {
    fun reference(start: Vec3, end: Vec3, t0: Vec3, t1: Vec3, v: Float): Float {
        val handle = end.subtract(start).length() / 3.0
        val b = start.add(t0.scale(handle))
        val c = end.subtract(t1.scale(handle))
        fun speed(t: Float): Double {
            val r = 1f - t
            return b.subtract(start).scale(3.0*r*r)
                .add(c.subtract(b).scale(6.0*r*t))
                .add(end.subtract(c).scale(3.0*t*t)).length()
        }
        var sum = 0.0
        for (i in 0 until 8) {
            val lo = v * i / 8f
            val hi = v * (i+1) / 8f
            sum += (speed(lo)+speed(hi)) * .5 * (hi-lo)
        }
        return sum.toFloat()
    }

    fun run() {
        val random = Random(809357)
        fun point() = Vec3(random.nextDouble()-.5,random.nextDouble()-.5,random.nextDouble()-.5)
        val far = Vec3(28_000_000.75,64.0,-16_500_000.5)
        var checks = 0
        repeat(2048) { k ->
            val a = if (k%4 == 0) point().add(far) else point()
            val b = a.add(point().scale(k%13*.25))
            val t0 = point().normalize()
            val t1 = if (k%5 == 0) t0 else point().normalize()
            for (stop in floatArrayOf(0f,.25f,.5f,.75f,1f,random.nextFloat())) {
                val expect = reference(a,b,t0,t1,stop)
                val got = TubeArc.length(a,b,t0,t1,stop)
                check(expect.toBits() == got.toBits()) { "arc $k to $stop changed from $expect to $got" }
                checks++
            }
        }
        println("PASS: $checks exact tube arc lengths at full spans and partial glass UV cuts")
    }
}
