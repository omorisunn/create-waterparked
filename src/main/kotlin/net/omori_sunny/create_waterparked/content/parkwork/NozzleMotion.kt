package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.abs
import kotlin.math.floor

/** Client-side valve history. New packets can change individual cutoffs without
 * restarting a jet, e.g. when a low reservoir can only feed the centre port.
 * Never write the draining tail back to the paid paths or the chunk tag. */
internal class NozzleMotion(size: Int, initial: IntArray) {
    private val retained = initial.copyOf(size)
    private val ports = Array(size) { Port(retained[it] != 0) }
    private var drainingUntil = Double.NEGATIVE_INFINITY

    operator fun get(i: Int) = ports[i]

    fun receive(jets: List<Jet>, ends: IntArray) = update(clientTick, jets, ends)

    fun update(time: Long, jets: List<Jet>, ends: IntArray) {
        for (i in ports.indices) {
            val stop = ends.getOrElse(i) { 0 }
            val port = ports[i]
            if (stop == 0 && port.open) {
                val jet = jets[i]
                val end = minOf(jet.end,abs(retained[i])/ParkworkFlow.STEPS)
                drainingUntil = maxOf(drainingUntil,time+RAMP+delay(jet,end))
            }
            if (stop != 0) retained[i] = stop
            port.update(time,stop != 0)
        }
    }

    fun displayEnds(time: Double, paid: IntArray) = if (time < drainingUntil) retained else paid

    class Port(initial: Boolean) {
        private var changed = Long.MIN_VALUE
        var open = initial
            private set

        // Fixed nozzles have at most ~10 ticks of flight plus a four-tick
        // valve stroke. Only shift the history on edges, never per frame.
        private val past = BooleanArray(16) { initial }

        fun update(time: Long, running: Boolean) {
            if (open == running || time < changed) return
            val n = if (changed == Long.MIN_VALUE) past.size else minOf(time-changed,past.size.toLong()).toInt()
            past.copyInto(past,n,0,past.size-n)
            past.fill(open,0,n)
            open = running
            changed = time
        }

        /** Integrate a smooth valve stroke over paid ticks. A one-tick
         * interruption therefore leaves a travelling dip, not a dark frame.
         * Sampling one client clock keeps portal and shader passes in sync. */
        fun pressure(time: Double): Double {
            val age = time-changed
            if (age >= RAMP) return if (open) 1.0 else .0
            if (age <= -past.size) return if (past.last()) 1.0 else .0
            val tick = floor(age).toInt()
            var sum = .0
            var last = .0
            for (i in 0..RAMP) {
                val t = ((age-tick+i)/RAMP).coerceAtMost(1.0)
                val w = t*t*(3-2*t)
                val wet = if (tick >= i) open else past[minOf(i-tick-1,past.lastIndex)]
                if (wet) sum += w-last
                last = w
            }
            return sum
        }

        // An arc goes dry at the lip first. A vertical plume instead
        // loses height and folds back into its own rising column.
        fun at(time: Double, jet: Jet, t: Double) = pressure(time-delay(jet,t))
    }

    companion object {
        // A time-sync packet can rewind level.gameTime, or put it several
        // ticks ahead of a delayed valve packet. Timestamp the visible edge
        // at receipt and sample it on the same client clock for every pass.
        private var clientTick = 0L
        fun stepClock() { ++clientTick }
        fun renderTime(partial: Float = 0f) = clientTick + partial.toDouble()

        // These nozzles have fixed trajectories throughout a pulse. A
        // sweeping arm must keep its own independently interpolated angle.
        fun supports(kind: WorkKind) = when (kind) {
            FOUNTAIN_NOZZLE, PULSE_GEYSER, BRIDGE_SPOUT, RAFT_ARCH, BALL_SPOUT -> true
            else -> false
        }
        private const val RAMP = 4
        private fun delay(jet: Jet, t: Double) = if (jet.straightUp) .0 else .375*t
    }
}
