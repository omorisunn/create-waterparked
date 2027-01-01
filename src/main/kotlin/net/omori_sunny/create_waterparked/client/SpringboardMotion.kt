package net.omori_sunny.create_waterparked.client

import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import kotlin.math.cos
import kotlin.math.sin

/** The vanilla model has rigid legs. Rotate about planted feet, solve
 * the hips from the legs and the shoulders from the hips. Units are
 * pixels in model space, +y down and +z towards the rider's back. */
internal class SpringboardMotion(val id: Int, val entered: Int) {
    var tip: net.minecraft.core.BlockPos? = null
    var charge: Int? = null
    var waiting: Int? = null
    private var end: Int? = null
    private var jumped = false
    private var flip = false

    fun finish(tick: Int, fired: Boolean, held: Int = (waiting ?: tick) - (charge ?: tick)) {
        if (end != null) return
        end = tick
        jumped = fired
        // A tap still gets a spring and a reach. Only a committed jump has
        // enough airtime to open out before reaching the water.
        flip = fired && held >= FLIP_AT
    }

    fun load(tick: Int, partial: Float): Float {
        val started = charge ?: return 0f
        val stop = end
        if (jumped) return 0f
        val held = (waiting ?: stop ?: tick) - started
        val amount = ease((held + if (waiting == null && stop == null) partial else 0f) / DiveAim.FULL)
        return if (stop == null) amount else amount * (1f-ease((tick-stop+partial)/RESET))
    }

    fun forwardTurn(tick: Int, partial: Float): Float {
        val stop = end ?: return 0f
        return if (flip) 360f * ease((tick-stop+partial-2f)/11f) else 0f
    }

    fun expired(tick: Int): Boolean {
        if (waiting != null && end == null && tick - waiting!! > 20) finish(tick, false)
        return tick - (end ?: return false) >= if (jumped) FLIGHT else RESET
    }

    data class Pose(val weight: Float, val lean: Float, val leg: Float, val arm: Float, val spread: Float, val tuck: Float, val compression: Float) {
        // Once airborne, bring the feet under the torso instead of
        // preserving the planted ankle as the pivot of the folded legs.
        val hipY = (24f - 12f * cos(leg)) * (1f-tuck) + 13.5f*tuck
        val hipZ = -12f * sin(leg) * (1f-tuck) + 3.5f*tuck
        val shoulderY = hipY - 12f * cos(lean)
        val shoulderZ = hipZ - 12f * sin(lean)
        // Follow only the compression and takeoff. Folding or opening the
        // legs in the air must never pull the first-person eye back down.
        val eyeDrop = compression * (shoulderY * weight * .9375f / 16f).coerceIn(0f, .22f)
    }

    fun sample(tick: Int, partial: Float): Pose {
        val stop = end
        val clock = waiting ?: stop ?: tick
        val fraction = if (stop != null || waiting != null) 0f else partial
        val ready = ease((clock - entered + fraction) / 5f)
        val loaded = charge?.let { ease((clock - it + fraction) / DiveAim.FULL) } ?: 0f
        val age = if (stop == null) 0f else tick - stop + partial
        val push = if (jumped) ease(age / 3.5f) else 0f
        val flight = if (jumped) ease((age - 3f) / 6f) else 0f
        val settle = if (jumped) ease((age - 10f) / (FLIGHT - 10)) else ease(age / RESET)
        val bend = 1f - push
        val tuck = if (!flip) 0f else ease((age-4f)/3f) * (1f-ease((age-8f)/3.5f))
        return Pose(
            (ready + (1f - ready) * push) * (1f - settle),
            (.14f + .58f * loaded) * bend + .12f * push + .29f * flight + .52f*tuck,
            (-.11f - .42f * loaded) * bend + .19f * flight - 1.43f*tuck,
            (.23f + .96f * loaded) * bend - 2.91f * push + .92f * flight + 1.47f*tuck,
            (.22f + .09f * loaded + .19f * push + .66f * flight)*(1f-.84f*tuck),
            tuck, bend
        )
    }

    companion object {
        const val FLIP_AT = DiveAim.FULL * 3 / 4
        private const val RESET = 5
        private const val FLIGHT = 16
        private fun ease(age: Float): Float {
            val t = age.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
