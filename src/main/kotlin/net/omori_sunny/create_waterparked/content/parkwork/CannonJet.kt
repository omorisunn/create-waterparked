package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import kotlin.math.ceil
import kotlin.math.sqrt

/** The low barrel skims the exposed water surface. The raised barrel
 * puts its stream through a target on the front face of a higher block.
 * Distances are measured from the nozzle block's centre along its facing. */
internal object CannonJet {
    const val PIVOT_Y = 6.0
    const val ELEVATION = 45.0
    fun pivotZ(span: Int) = 2.0-5*maxOf(0,span-1)
    fun length(span: Int) = when (span) { 2 -> 10.0; 3 -> 11.0; else -> 8.0 }
    fun low(span: Int) = 2+span
    fun high(span: Int) = 3+2*span
    fun rise(span: Int) = 1+span

    // Same geometry for gameplay, both solver sizes, and the rendered rim.
    // One micro block uses three cells. Aim the top row at the same water
    // surface and whole-block targets used by the full-size installations.
    private fun jet(span: Int, raised: Boolean): Jet {
        val units = if (span == 0) 3.0 else 1.0
        val datum = if (span == 0) 32.0/3 else .0
        val forward = length(span)/(if (raised) sqrt(2.0) else 1.0)
        val lip = (forward-pivotZ(span))/units
        val y = (PIVOT_Y+if (raised) forward else .0)/units
        val run = (if (raised) 16.0*high(span)-8 else 16.0*low(span))-lip
        val target = (if (raised) 16.0*rise(span)+8 else -16.0/9)-datum
        val speed = run/sqrt(y-target+if (raised) run else .0)
        return Jet(.0,y,-lip,.0,if (raised) speed else .0,-speed,
            if (span == 0) 1.0 else 2.0+span*.5,drop=1)
    }

    private val streams = Array(4) { listOf(jet(it,false),jet(it,true)) }
    fun jets(span: Int) = streams[span]
    fun samples(jet: Jet) = ceil(2*jet.end).toInt()
    fun micro(center: MicroPoint, face: MicroFace, jet: Jet, t: Double): MicroPoint =
        center.move(MicroFace.U,3*jet.height(t)/16-.5).move(face,-3*(jet.z+jet.dz*t)/16)
}
