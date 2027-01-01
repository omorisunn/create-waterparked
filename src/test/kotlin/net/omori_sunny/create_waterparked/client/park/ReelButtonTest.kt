package net.omori_sunny.create_waterparked.client.park

import net.omori_sunny.create_waterparked.client.park.ReelButton.Action
import org.junit.jupiter.api.Test

class ReelButtonTest {
    @Test
    fun aSinglePressCanNeverThrowOrRetakeTheRing() {
        val button = ReelButton()
        check(button.use(holding = false, onReel = true) == Action.PASS)
        repeat(4) { check(button.use(false, true) == Action.BLOCK) } // Waiting for the entity.
        repeat(50) { check(button.use(true, false) == Action.BLOCK) }
        button.release()
        check(button.use(true, false) == Action.THROW)
        repeat(5) { check(button.use(true, false) == Action.BLOCK) }
        repeat(500) { check(button.use(false, true) == Action.BLOCK) } // Even past the full rewind.
        button.release()
        check(button.use(false, true) == Action.PASS)
    }

    @Test
    fun cancelledOrBusyReelsNeedAFreshClickWithoutCapturingOtherBlocks() {
        val button = ReelButton()
        check(button.use(false, true) == Action.PASS)
        check(button.use(false, false) == Action.PASS)
        check(button.use(false, true) == Action.BLOCK)
        button.release()
        check(button.use(false, true) == Action.PASS)
        button.release()
        check(button.use(true, true) == Action.THROW)
    }
}
