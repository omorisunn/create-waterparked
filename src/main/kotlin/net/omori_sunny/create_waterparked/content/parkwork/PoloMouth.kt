package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import kotlin.math.abs

/** One deliberate touch buys at most one goal. Neither a served return nor
 * an old world save carries a fresh shot into the other end of the pool. */
internal class PoloShot(val strike: Vec3, val until: Long) {
    var from: Vec3? = null
    var rebound: Vec3? = null
    var passage: PoloPass? = null
}

/** Remember only the geometry and the last resolved position while the ball
 * straddles the line. Never keep a reference to a level, cell or block entity. */
internal class PoloPass(val goal: PoloMouth, val face: Direction, val x: Double, val y: Int, val z: Double, var last: Vec3)

/** The front edge of the white crossbar is the line. A micro whistle
 * spans one third of a block and hangs above a narrow practice lane. */
internal enum class PoloMouth(val width: Double, val line: Double, range: Double) {
    MICRO(.875,1.0/6,3.0), MEDIUM(1.0,.5,5.0), LARGE(1.75,.5,7.0), JUMBO(2.75,.5,9.0);

    private val radius = BeachBallMotion.RADIUS
    private val clearance = width*.5-radius
    // A wet ball advances by drag * velocity each tick. Sum that series
    // once to aim the outlet across the lane and back to its centre line.
    private val impulse = (1.0-BeachBallMotion.drag(true))/BeachBallMotion.drag(true)
    private val speed = range*impulse

    /** A single kick after the whistle. The ball stays at the point where
     * it crossed and can immediately drift or be struck off course again. */
    fun rebound(face: Direction, x: Double, z: Double, ball: Vec3) =
        if (face.axis == Direction.Axis.Z) Vec3((x-ball.x)*impulse,.075,face.stepZ*speed)
        else Vec3(face.stepX*speed,.075,(z-ball.z)*impulse)

    /** A legal entry starts outside the mouth. Check the entire ball on
     * every resolved movement segment. Only the trailing edge can score. */
    fun crossing(face: Direction, x: Double, y: Int, z: Double, shot: PoloShot, from: Vec3, to: Vec3): Vec3? {
        fun front(p: Vec3) = (p.x-x)*face.stepX+(p.z-z)*face.stepZ-line
        fun inside(p: Vec3): Boolean {
            val offset = face.stepX*(p.z-z)-face.stepZ*(p.x-x)
            return abs(offset) < clearance-1e-6 && p.y < y-1.0/9 && p.y+2*radius > y+.01
        }
        val previous = shot.passage
        val a = front(from)
        val b = front(to)
        if (previous?.last === from && previous.goal == this && previous.face == face &&
            previous.x == x && previous.y == y && previous.z == z && a-b < .01)
            shot.passage = null
        // The inside-block callback excludes exact face contact. Accept a
        // leading edge resting exactly there on the previous substep.
        if (!(a-b >= .01 && b < radius-1e-6 && a > -radius) || from.distanceToSqr(to) > .040001) return null
        if (a >= radius-1e-6) {
            if (previous?.last === from || previous?.last === to) return null
            if (front(shot.strike) > radius+1e-6 && inside(from.lerp(to,((a-radius)/(a-b)).coerceAtLeast(.0))) && inside(to))
                shot.passage = PoloPass(this,face,x,y,z,to)
            return null
        }

        val pass = shot.passage ?: return null
        // Repeated callbacks from adjacent proxies cannot advance the same
        // segment twice. A bounce, teleport or missed sample breaks the run.
        if (pass.goal != this || pass.face != face || pass.x != x || pass.y != y || pass.z != z || pass.last !== from)
            return null
        if (b <= -radius) {
            shot.passage = null
            return from.lerp(to,(a+radius)/(a-b)).takeIf(::inside)
        }
        if (inside(to)) pass.last = to else shot.passage = null
        return null
    }
}
