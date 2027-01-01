package net.omori_sunny.create_waterparked.client.particle

import kotlin.math.abs

/** The particle's velocity fields contain a signed strip width and one
 * pressure band. A strip stays within its own row, even at a glass wall. */
internal class WaveCrest(vx: Double, private val band: Double, vz: Double) {
    val width = (abs(vx)+abs(vz)).toInt()
    val dx = vx/width
    val dz = vz/width

    /** A leading lip of white water climbs the sheet. The broken edge
     * settles into a stationary patch of foam as the next row takes over.
     * Local forward, across, elevation, half width, run, rise, sprite, alpha. */
    inline fun sample(t: Double, budget: Int,
                      emit: (Double,Double,Double,Double,Double,Double,Int,Int) -> Unit) {
        if (budget < 1 || t !in 0.0..4.0) return
        val travel = (.5*t).coerceAtMost(1.0)
        val fade = (2.0-.5*t).coerceIn(.0,1.0)
        val edge = travel*.72-.36
        val segments = minOf(width,maxOf(1,budget/2))
        val half = .5*width/segments
        for (i in 0 until segments) {
            val across = (2*i+1-segments)*half
            val lift = (.078+.041*band)*(if (i%2 == 0) 1.0 else .84)*fade
            val y = .015+lift
            if (budget >= 2) {
                val run = minOf(.44,edge+.46)
                emit(edge-run*.5,across,.015+lift*.5,half,run,lift,0,(172*fade).toInt())
            }
            emit(edge,across,y-.18*lift,half,.24,-.42*lift,1,(227*fade*fade*fade).toInt())
        }
        val drops = minOf(width,budget-segments*2)
        if (t < 2.0) for (i in 0 until drops) {
            val across = ((i+.5)/drops-.5)*width*.94
            val hop = (if (i%2 == 0) .44 else .28)*travel*(1-travel)
            emit(edge+.06,across,.06+.04*band+hop,.09,.06,.13,2,((1.0-travel)*224).toInt())
        }
    }

    companion object {
        const val MAX_QUADS = 21
        fun valid(x: Double, y: Double, z: Double): Boolean {
            val width = abs(x)+abs(z)
            return (x == .0 || z == .0) && width in 1.0..7.0 && width%1 == .0 &&
                y in 1.0..4.0 && y%1 == .0
        }
    }
}
