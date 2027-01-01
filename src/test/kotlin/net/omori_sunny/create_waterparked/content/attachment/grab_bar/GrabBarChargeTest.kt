package net.omori_sunny.create_waterparked.content.attachment.grab_bar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class GrabBarChargeTest {
    @Test fun normalChargeStillTakesTwentyTicks() {
        var charge = 0.0
        repeat(19) { charge = GrabBarCharge.step(charge, true, 0, 20) }
        assertEquals(.95, charge, 1e-12)
        assertEquals(1.0, GrabBarCharge.step(charge, true, 0, 20))
    }

    @Test fun sparsePacketsPauseThenResumeWithoutChargingTheGap() {
        var charge = 0.0
        for (i in 0..2) {
            for (age in 0L..19L) charge = GrabBarCharge.step(charge, true, age, 20)
            assertEquals((i + 1) * .3, charge, 1e-12)
        }
        assertFalse(GrabBarCharge.fresh(6))
        assertEquals(.95, GrabBarCharge.step(charge, true, 0, 20), 1e-12)
        assertEquals(1.0, GrabBarCharge.step(.95, true, 1, 20))
    }

    @Test fun releaseTimeoutAndRewindCancel() {
        for (age in listOf(0L, 2L, 8L, 48L)) assertEquals(.0, GrabBarCharge.step(.89, false, age, 20))
        assertEquals(.89, GrabBarCharge.step(.89, true, 40, 20))
        for (age in listOf(-1L, 41L)) assertEquals(.0, GrabBarCharge.step(.89, true, age, 20))
    }
}
