package net.omori_sunny.create_waterparked.content.pool

import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import org.junit.jupiter.api.Test

class RinseQuotaTest {
    @Test
    fun aDoseAllowsEightShotsEvenWhenReloadedAndTickedRepeatedly() {
        var meter = RinseMeter()
        check(meter.fill(RinseMeter.DOSE, true) == RinseMeter.DOSE)
        check(!meter.claimSpray(17L))
        check(meter.start(17L))
        var waterCaught = 0
        for (step in 0..RinseMeter.DURATION) {
            val now = 17L + step
            val sprayed = step < RinseMeter.DURATION && step % RinseMeter.INTERVAL == 0
            check(meter.claimSpray(now) == sprayed)
            if (sprayed) waterCaught += WaterBlasterItem.SHOT
            check(!meter.claimSpray(now))
            meter = RinseMeter().also { it.restore(meter.water, meter.stopTick, meter.caughtThrough) }
            check(!meter.claimSpray(now))
        }
        check(waterCaught == 200 && waterCaught <= RinseMeter.DOSE && meter.water == 0)
    }

    @Test
    fun noCatchUpNoRewindAndNoResidualWater() {
        val meter = RinseMeter()
        meter.fill(500, true)
        check(meter.start(0L))
        check(!meter.claimSpray(34L))
        check(meter.claimSpray(35L))
        check(!meter.claimSpray(30L))
        check(!meter.start(36L) && meter.water == 250)
        meter.stop()
        check(!meter.claimSpray(35L) && meter.caughtThrough == 0)
        check(meter.start(36L) && meter.water == 0 && meter.claimSpray(36L))
        meter.restore(0, Long.MAX_VALUE, Int.MAX_VALUE)
        check(!meter.claimSpray(Long.MAX_VALUE - 5) && meter.caughtThrough == 8)
        meter.restore(0, -1, 4)
        check(!meter.claimSpray(0L) && meter.caughtThrough == 0)
    }
}
