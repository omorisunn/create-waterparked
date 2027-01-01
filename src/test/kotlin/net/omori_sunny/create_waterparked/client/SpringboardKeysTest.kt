package net.omori_sunny.create_waterparked.client

object SpringboardKeysTest {
    @JvmStatic
    fun main(args: Array<String>) {
        // OS key repeat can retrigger the vanilla toggle even while the same
        // physical key is down. Neither a mapped change nor another press
        // callback before key-up is a new deck interaction.
        for (toggleCrouch in listOf(false, true)) {
            val keys = SpringboardKeys()
            repeat(8) { index ->
                keys.pressShift()
                check(keys.sample(shift = true, up = false))
                keys.capture(enter = index % 2 == 0, up = false)
                repeat(1200) { tick ->
                    if (tick % 3 == 0) keys.pressShift()
                    val mapped = !toggleCrouch || tick % 2 == 0
                    check(!keys.sample(mapped, false) && keys.ownsShift)
                }
                keys.releaseShift()
                check(!keys.sample(false, false) && !keys.ownsShift)
            }
        }

        val keys = SpringboardKeys()
        // Tap both edges between movement ticks. A subsequent press must
        // work immediately even without an intervening idle movement tick.
        repeat(2) {
            keys.pressShift()
            keys.releaseShift()
            check(keys.sample(false, false))
            keys.capture(it == 0, false)
        }
        check(!keys.sample(false, false))
        // A controller without raw events still supplies one mapped edge.
        check(keys.sample(true, false))
        keys.capture(true, false)
        repeat(80) { check(!keys.sample(true, false)) }
        check(!keys.sample(false, false))
        check(keys.sample(true, false))
        keys.capture(false, false)
        check(!keys.sample(false, false))

        // W before Shift belongs to walking. Its release must not launch.
        keys.pressForward()
        keys.pressShift()
        check(keys.sample(true, true) && !keys.forward)
        keys.capture(true, true)
        repeat(60) { check(!keys.sample(true, true) && keys.blockForward && !keys.forward) }
        keys.releaseShift()
        check(!keys.sample(false, true) && keys.blockForward)
        check(!keys.sample(false, false) && !keys.forward && !keys.blockForward)
        keys.pressForward()
        repeat(45) { check(!keys.sample(false, true) && keys.forward) }
        // Cancelling while charging does not move the rider off the lip.
        keys.pressShift()
        check(keys.sample(true, true))
        keys.capture(false, true)
        keys.end()
        repeat(60) { check(!keys.sample(true, true) && keys.ownsShift && !keys.forward && keys.blockForward) }
        keys.releaseShift()
        keys.pressForward()
        check(!keys.sample(false, true) && !keys.blockForward)
        check(!keys.sample(false, false))

        // A new W after Shift in the same tick and a quick W tap both work.
        keys.pressShift()
        keys.pressForward()
        check(keys.sample(true, true) && keys.forward)
        keys.capture(true, true)
        keys.releaseShift()
        check(!keys.sample(false, false) && !keys.forward)
        keys.pressForward()
        check(!keys.sample(false, false) && keys.forward)
        check(!keys.sample(false, false) && !keys.forward)
        keys.pressShift()
        keys.cancel()
        check(!keys.sample(true, true))
        keys.releaseShift()
        check(!keys.sample(false, false))
        println("PASS springboard input: physical key-up, held and toggled crouch, rapid taps, mapped controls, W ownership and cancel")
    }
}
