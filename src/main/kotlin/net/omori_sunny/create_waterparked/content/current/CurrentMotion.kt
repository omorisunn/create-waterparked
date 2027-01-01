package net.omori_sunny.create_waterparked.content.current

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A jet pulses once per two game ticks. A nearer nozzle takes over at a corner.
 * Intersections select one target velocity, regardless of block entity tick order.
 * Distances are measured from the centre of the first water block.
 */
internal object CurrentMotion {
    const val PERIOD = 2
    const val MAX_RANGE = 16
    const val MIN_RPM = 8f
    const val MAX_RPM = 32f
    const val MAX_SPEED = .28

    fun range(speed: Float): Int {
        val rpm = abs(speed)
        if (!rpm.isFinite() || rpm < MIN_RPM) return 0
        return (rpm.coerceAtMost(MAX_RPM) * .5f).toInt()
    }

    fun target(speed: Float): Double {
        val rpm = abs(speed)
        if (!rpm.isFinite() || rpm < MIN_RPM) return .0
        return minOf(MAX_SPEED, .08 + .00625 * rpm.coerceAtMost(MAX_RPM))
    }

    /**
     * The first source is already verified. Inspect the rest only as far as the furthest
     * eligible rider encountered in this pulse. A blocked lane still carries nearer riders.
     */
    class Reach {
        private var through = 1
        private var blocked = false

        fun reset() {
            through = 1
            blocked = false
        }

        fun verified(distance: Int) = distance in 1..through

        inline fun allows(along: Double, limit: Int, source: (Int) -> Boolean): Boolean {
            if (!along.isFinite() || along < -.5 || along >= limit - .5) return false
            while (along >= through - .5) {
                if (blocked) return false
                if (!source(through + 1)) {
                    blocked = true
                    return false
                }
                through++
            }
            return true
        }
    }

    /** Keep the inlet clear. Each size carries its riders around an annulus.
     * The slight inward angle pays for inertia over the next two ticks.
     * Without it, a ball slides outward even on the marked radius. */
    enum class Orbit(val radius: Double, width: Double, val speed: Double) {
        MICRO(1.25,.62,.10), MEDIUM(2.25,.85,.145), LARGE(3.4,1.05,.19), JUMBO(4.5,1.15,.22);

        val edge = radius+width
        private val outer = edge*edge
        private val inner = (radius-width)*(radius-width)
        private val bias = 2.12*speed*speed/radius
        fun contains(squared: Double) = squared >= inner && squared <= outer
        fun radial(distance: Double) = ((radius-distance)*.19-bias).coerceIn(-.6*speed,.6*speed)
    }

    /** Cross-stream offset is positive to the right as seen from the nozzle. */
    class Pulse {
        private var best = Double.POSITIVE_INFINITY
        private var source = 0L
        var moored = false
            private set
        var x = .0
            private set
        var z = .0
            private set

        fun offer(key: Long, dx: Int, dz: Int, along: Double, across: Double, target: Double) {
            val distance = along * along + across * across
            if (moored || !distance.isFinite() || !(target > .0 && target <= MAX_SPEED) || !wins(key,distance)) return
            // Leave part of the velocity for gentle centring. The budget for both axes
            // stays bounded, including diagonal turns at full drive.
            val turn = (-across * .42).coerceIn(-.5, .5)
            val side = turn * target
            val forward = (1 - abs(turn)) * target
            x = dx * forward - dz * side
            z = dz * forward + dx * side
        }

        fun orbit(key: Long, lane: Orbit, dx: Double, dz: Double, reverse: Boolean) {
            val squared = dx*dx+dz*dz
            if (moored || !lane.contains(squared) || !wins(key,squared)) return
            val radius = sqrt(squared)
            val radial = lane.radial(radius)
            val spin = sqrt(lane.speed*lane.speed-radial*radial) * (if (reverse) -1 else 1)
            x = (radial*dx-spin*dz)/radius
            z = (radial*dz+spin*dx)/radius
        }

        /** A paid berth must also work on a moving river. Competing
         * stations choose the nearest contact, never add their forces. */
        fun berth(key: Long, distance: Double, vx: Double, vz: Double) {
            if (!distance.isFinite() || distance < 0 || !(vx*vx+vz*vz <= MAX_SPEED*MAX_SPEED)) return
            if (!moored) {
                best = Double.POSITIVE_INFINITY
                moored = true
            }
            if (!wins(key,distance)) return
            x = vx
            z = vz
        }

        private fun wins(key: Long, distance: Double): Boolean {
            if (distance > best || (distance == best && key >= source)) return false
            best = distance
            source = key
            return true
        }

        /** Brake a fast arrival on its first paid impulse. Ordinary river
         * motion and the final approach keep the same drag as before. */
        fun approach(velocity: Double, desired: Double): Double =
            CurrentMotion.approach(if (moored) velocity.coerceIn(-MAX_SPEED,MAX_SPEED) else velocity, desired)

        fun clear() {
            moored = false
            best = Double.POSITIVE_INFINITY
            x = .0
            z = .0
        }
    }

    /** Component of a convex blend. Drag and collisions remain the entity's job. */
    fun approach(velocity: Double, desired: Double): Double = velocity * .53 + desired * .47
}
