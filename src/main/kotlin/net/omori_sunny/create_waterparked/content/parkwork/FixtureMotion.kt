package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.pool.BoardHinge
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture.*
import kotlin.math.abs

/** Interpolates successive paid discharges on the client. No additional fields
 * travel over the wire. The server never needs to advance this animation. */
internal class FixtureMotion(val fixture: WaterFixture) {
    private var at = Long.MIN_VALUE
    private var from = 0.0
    private var target = 0.0
    private var running = false
    private var freeRunning = false
    private var whirlTicks = 0.0
    private var pulse = Long.MIN_VALUE
    private var releaseAt = Long.MIN_VALUE

    private val hinge = if (fixture == DIVING_PLATFORM) BoardHinge() else null

    // The gauge can press the plate down, but only a paid discharge fires it.
    fun boardAngle(time: Double, span: Int): Double =
        (hinge?.angle(time,marker(time),running,8.0,24.0) ?: .0) / maxOf(1,span)


    fun aim(time: Long, remaining: Int) {
        releaseAt = if (remaining in 1..DiveAim.LIMIT) time+remaining else Long.MIN_VALUE
    }

    fun marker(time: Double): Double? {
        if (releaseAt == Long.MIN_VALUE) return null
        return DiveAim.marker(time-releaseAt+DiveAim.LIMIT)
    }

    fun position(time: Double): Double {
        val age = (time-at).coerceAtLeast(0.0)
        if (fixture == WAVE_MAKER) {
            if (releaseAt == Long.MIN_VALUE) return 0.0
            val t = (time-releaseAt).coerceIn(0.0,10.0)
            val stroke = if (t <= 2) t/2 else (10-t)/8
            return stroke*stroke*(3-2*stroke)
        }
        if (fixture == WHIRLPOOL_JET || fixture == BUBBLE_LIFT) return (from+age*target)%360
        if (fixture == BRIDGE_SPOUT && running) return (from-age*16) % 360
        // A full ring needs no motion packets while all eight paths stay lit.
        if (freeRunning) return (from-age*45/SprayRing.TICKS) % 360
        if (fixture == LIFT_PLATFORM) {
            // The two-tick micro solver advances two pixels at a time.
            val ticks = abs(target-from).coerceIn(1.0,2.0)
            return from+(target-from)*(age/ticks).coerceAtMost(1.0)
        }
        if (fixture == WATER_CANNON && running) return target
        if (fixture == SWEEPER_JET) return from+(target-from)*(age*.5).coerceAtMost(1.0)
        val t = (age / if (fixture == PULSE_GEYSER) 2.0 else 3.0).coerceAtMost(1.0)
        // The clock hand follows the captured deadline between sparse packets.
        val to = if (fixture != TIMED_CURTAIN || releaseAt == Long.MIN_VALUE) target else
            62.0-124.0*((releaseAt-time)/CurtainControl.LIMIT).coerceIn(0.0,1.0)
        return from+(to-from)*t*t*(3-2*t)
    }

    /** Signed flow time. Unlike the shaft angle, this cannot jump as it
     * crosses north or when a redstone edge reverses the active outlet. */
    fun whirlTime(time: Double): Double {
        if (fixture != WHIRLPOOL_JET || !running) return whirlTicks
        return whirlTicks + (time-at).coerceAtLeast(.0) * if (target > 0) -1 else 1
    }

    fun update(time: Long, outlet: Int, fill: Double, countdown: Int = 0, lift: Int = 0, rpm: Float = 0f) {
        val active = outlet >= 0
        val sweep = fixture == SPRAY_RING && outlet == SprayRing.PORTS
        val deadline = if (fixture == TIMED_CURTAIN && countdown > 0) time+countdown else Long.MIN_VALUE
        val next = when (fixture) {
            WAVE_MAKER -> {
                if (active && !running) releaseAt = time
                running = active
                return
            }
            LIFT_PLATFORM -> lift.coerceIn(0,LiftPlatform.TRAVEL).toDouble()
            WHIRLPOOL_JET -> if (!active) .0 else if (outlet == 0) -8.0 else 8.0
            BUBBLE_LIFT -> if (!active) .0 else abs(rpm)*if (outlet == 0) -.3 else .3
            TIMED_CURTAIN -> if (active) 62.0 else -62.0
            ROCKING_TROUGH -> if (!active) 0.0 else if (outlet == 1) -1.0 else 1.0
            RAFT_ARCH, DRENCH_TANK, SURF_PAD, DIVING_PLATFORM, BALL_SPOUT, POLO_GOAL, MOORING_JET -> if (active) 1.0 else 0.0
            BRIDGE_SPOUT -> target
            SPRAY_RING -> if (!active || sweep) target else -45.0*outlet
            SWITCH_SPOUT -> if (!active) target else if (outlet == 1) -132.0 else 0.0
            WATER_CANNON -> if (outlet == 1) CannonJet.ELEVATION else .0
            SWEEPER_JET -> if (!active) target else -SweeperJet.DEGREES*outlet
            INDEX_SPRINKLER -> if (!active) target else -90.0*outlet
            PULSE_GEYSER -> if (active) (fill+.2).coerceAtMost(1.0) else fill*.72
        }
        if (active == running && freeRunning == sweep && next == target && releaseAt == deadline && at != Long.MIN_VALUE) return
        if (fixture == WHIRLPOOL_JET) whirlTicks = whirlTime(time.toDouble())
        from = if (at == Long.MIN_VALUE && fixture != WHIRLPOOL_JET && fixture != BUBBLE_LIFT) next else position(time.toDouble())
        target = next
        releaseAt = deadline
        if (fixture == BRIDGE_SPOUT && !active && running) target = from-24 // coast to rest
        if (fixture == SPRAY_RING && !active && running) target = from-5.0
        if (fixture == INDEX_SPRINKLER || fixture == SPRAY_RING || fixture == SWEEPER_JET) {
            // Advance west to north by one tooth, including after a dropped frame.
            if (from-target < -180) from += 360 else if (from-target > 180) from -= 360
        }
        if (fixture == PULSE_GEYSER && active && !running && fill >= .75) pulse = time
        at = time
        running = active
        freeRunning = sweep
    }

    /** The wire path is already at the newest paid bearing. Apply only
     * the lag between it and the visible nozzle, including across north. */
    fun sweepCorrection(time: Double) = if (fixture == SWEEPER_JET) position(time) - target else .0

    fun takePulse(now: Long): Boolean {
        if (!running || pulse == Long.MIN_VALUE || now-pulse !in 0L..2L) return false
        pulse = Long.MIN_VALUE
        return true
    }
}

/** The first sample lies on the nozzle rim even when the next sample is
 * already clipped by a wall. Coordinates are relative to the 3³ host. */
internal fun WaterFixture.microOutlet(index: Int, face: MicroFace, start: MicroPoint?): Int {
    if (start == null) return -1
    if (this == BUBBLE_LIFT) {
        val forward = (start.x-index%3-.5)*face.dx+(start.z-index/3%3-.5)*face.dz
        return if (forward < .0) 1 else 0
    }
    if (this == WATER_CANNON) return if (start.y-index/9 > .5) 1 else 0
    if (this != INDEX_SPRINKLER && this != SWITCH_SPOUT && this != ROCKING_TROUGH && this != SPRAY_RING && this != WHIRLPOOL_JET) return 0
    val x = start.x-index%3-.5
    val z = start.z-index/3%3-.5
    if (this == SPRAY_RING) {
        val column = x.compareTo(0.0)
        val world = when {
            z < 0 -> column
            z > 0 -> 4-column
            else -> if (column > 0) 2 else 6
        }
        return SprayRing.port(world,-2*face.ordinal)
    }
    val side = if (abs(x)>abs(z)) (if (x>0) 1 else 3) else (if (z>0) 2 else 0)
    val port = (side-face.ordinal) and 3
    if (this == WHIRLPOOL_JET) return if (port == 1) 0 else 1
    return if (this != INDEX_SPRINKLER && port == 3) 0 else port
}
