package net.omori_sunny.create_waterparked.client

object ActionPulseTest {
    @JvmStatic
    fun main(args: Array<String>) {
        val pulse = ActionPulse()
        check(pulse.alpha(0) == 0)
        check(pulse.trigger(0))
        for (t in 0L until 600L) {
            check(!pulse.trigger(t))
            val value = pulse.alpha(t)
            check(value in 0..255 && value >= pulse.alpha(t + 1))
            check((value > 0) == (t < 360L))
        }
        check(pulse.trigger(600) && pulse.alpha(720) == 255)
        check(pulse.alpha(840) in 126..128)
        pulse.clear()
        check(pulse.alpha(840) == 0 && pulse.trigger(841))
        check(pulse.alpha(99) == 0 && pulse.trigger(99))
        println("PASS error indicator fades and coalesces repeats and local/server echoes")
    }
}
