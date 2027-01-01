package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import kotlin.math.abs
import kotlin.math.sqrt

/** Values shared between the server, the micro tracer and Ponder. A berth
 * faces across the river. Travel is parallel to the bank in either direction. */
internal object Mooring {
    const val RELEASE = 10
    const val MICRO_RATE = 2
    const val WATERLINE = -1.0/9
    const val MAX_APPROACH = 1.0
    const val SENSOR = 1.35

    /** Sample every two ticks. A boat or ball may already have crossed the
     * narrow part of the lane on the preceding tick. Count that contact too,
     * but never bridge a teleport or reach across to a neighbouring berth. */
    fun arrival(along: Double, across: Double, previousAlong: Double, previousAcross: Double): Boolean {
        if (abs(along) <= 1.30 && abs(across) <= .70) return true
        if (abs(along) > SENSOR || abs(across) > SENSOR ||
            abs(previousAlong) > 1.30 || abs(previousAcross) > .70) return false
        val a = along - previousAlong
        val b = across - previousAcross
        return a*a+b*b <= MAX_APPROACH*MAX_APPROACH
    }

    /** A craft at rest has no incoming stream. Use its heading, or the
     * side from which a ball has drifted, to pick a direction along the bank. */
    fun departure(velocity: Double, heading: Double, offset: Double) = when {
        abs(velocity) >= .001 -> if (velocity < 0) -1 else 1
        abs(heading) >= .01 -> if (heading < 0) -1 else 1
        offset > 0 -> -1
        else -> 1
    }

    fun dwell(span: Int) = when (span) { 0 -> 30; 1 -> 40; else -> 60 }
    fun target(error: Double, departing: Boolean, direction: Int) =
        if (departing) .26*direction else (.14*error).coerceIn(-.19,.19)
    fun rate(span: Int) = if (span == 0) 1 else 5*span
    fun charge(span: Int) = (dwell(span)+RELEASE)*rate(span)
    fun distance(span: Int, lane: Int) = if (lane == 1) 6 else minOf(3,1+span)
    fun ports(span: Int) = if (span == 3) 2 else 1

    fun jets(span: Int): List<Jet> = List(ports(span)) { lane ->
        val units = if (span == 0) 3.0 else 1.0
        val lip = (7.0*maxOf(1,span)-1)/units
        val x = if (span == 3) (2*lane-1)*6.0 else .0
        val y = (7.0+lane*4)/units
        val dy = when { span == 0 -> .0; lane == 1 -> 11.0; else -> 2.0 }
        val surface = 16*WATERLINE - if (span == 0) 32.0/3 else .0
        val t = dy*.5+sqrt(dy*dy*.25+y-surface)
        Jet(x,y,-lip,-x/t,dy,-(16*distance(span,lane)-lip)/t,
            if (span == 0) 1.0 else 2.0+span*.5,drop=1)
    }

    private val micro = jets(0).single()
    private val microEnd = micro.fallingTime(16*WATERLINE-32.0/3)
    fun path(point: MicroPoint, face: MicroFace): List<MicroPoint> = List(17) {
        val t = it*microEnd/16
        point.move(MicroFace.U,3*micro.height(t)/16-.5).move(face,-3*(micro.z+micro.dz*t)/16)
    }
}
