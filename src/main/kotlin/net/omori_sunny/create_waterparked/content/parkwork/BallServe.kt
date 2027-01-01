package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.MicroCoord
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion

/** Range is measured at first splash, before the floating ball coasts.
 * The first few ticks can be wet. Count their drag from the current bob
 * height, so a pass to another player is repeatable without snapping the ball. */
internal class BallServe private constructor(val blocks: Int, val lift: Double, val high: Boolean = false) {
    fun impulse(mark: Vec3, face: Direction, start: Vec3): Vec3? {
        val surface = mark.y
        val top = kotlin.math.floor(surface) + 1.0
        var y = start.y
        var up = lift
        var speed = 1.0
        var distance = 0.0
        var airborne = false
        repeat(40) {
            val wet = y+BeachBallMotion.SAMPLE < top
            up = BeachBallMotion.vertical(up,wet,surface-y)
            y += up
            speed *= BeachBallMotion.drag(wet)
            distance += speed
            if (y > surface) airborne = true
            else if (airborne) {
                val x = (mark.x-start.x+face.stepX*blocks)/distance
                val z = (mark.z-start.z+face.stepZ*blocks)/distance
                return Vec3(x,lift,z)
            }
        }
        return null
    }

    companion object {
        private val pass = arrayOf(BallServe(3,.31),BallServe(4,.34),BallServe(5,.37),BallServe(6,.40))
        private val lob = arrayOf(BallServe(5,.49,true),BallServe(7,.53,true),BallServe(9,.58,true),BallServe(11,.61,true))
        fun panelWidth(span: Int) = when (span) { 0 -> 6.75; 1 -> 7.0; 2 -> 11.0; else -> 13.0 }
        fun of(span: Int, high: Boolean) = if (high) lob[span] else pass[span]
    }
}

/** All 27 micro sockets aim at the first full block of water outside the host.
 * Keep a constant tangent at the copper mouth, varying pressure with the
 * distance to the edge and the vertical drop. Units here are micro cells. */
internal class BallStream(val origin: MicroCoord, val face: MicroFace) {
    val start = origin.center().move(MicroFace.U,.25).move(face,.3125)
    private val distance = 3.0-.3125 - face.dx*(origin.index%3-1) - face.dz*(origin.index/3%3-1)
    private val drop = origin.index/9+.75+1.0/3

    fun point(step: Int): MicroPoint {
        val t = step.toDouble()/STEPS
        val run = distance*t
        return MicroPoint(start.x+face.dx*run, start.y+run*SLOPE*(1-t)-drop*t*t, start.z+face.dz*run)
    }

    companion object {
        const val STEPS = 32
        private const val SLOPE = .75
        val nozzle = Jet(.0,12.0,-5.0,.0,SLOPE,-1.0,4.0)
    }
}
