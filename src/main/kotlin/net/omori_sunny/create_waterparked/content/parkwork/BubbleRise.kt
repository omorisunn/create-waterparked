package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.micro.MicroCoord
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPoint

/** The short jet ends where it meets the pool. The rising bubbles above
 * that point are a current in the existing pool, never another water source. */
internal object BubbleRise {
    const val MICRO_RATE = 2
    const val LIP = 15.5
    const val CONTACT = .5
    const val EXIT_SPEED = .17
    fun radius(span: Int) = if (span == 0) .42 else span*.5
    // Preserve a non-zero input even after a long reduction train. The full
    // machine's existing motion packet resolves one sixty-fourth of an RPM.
    fun drive(rpm: Float, mesh: Boolean): Float {
        if (rpm == 0f || !rpm.isFinite()) return 0f
        val amount = kotlin.math.abs(rpm).coerceIn(1f/64,256f)
        return if ((rpm < 0f) xor mesh) -amount else amount
    }

    // Micro drives share the host, not a fluid port. Store signed hundredths
    // of an RPM in the cell's transient drive field and publish the magnitude.
    fun microDrive(rpm: Float): Int {
        if (!rpm.isFinite() || rpm == 0f) return 0
        val amount = kotlin.math.ceil(kotlin.math.abs(rpm)*100f).toInt().coerceAtMost(25600)
        return if (rpm < 0f) -amount else amount
    }
    fun reverse(rpm: Float, power: Int) = (rpm < 0f) xor (power > 0)

    // All non-zero drives open the valve. Keep the swimmer's vertical speed
    // bounded even with a fast motor or a large train of speed multipliers.
    fun speed(span: Int, rpm: Float = 32f): Double {
        val speed = kotlin.math.abs(rpm)
        if (!speed.isFinite() || speed == 0f) return .0
        return (.16+.03*span)*(.75+minOf(64f,speed)/128.0)
    }

    // A ball already bobs toward its own waterline. Leave the last block to
    // its buoyancy and never turn a fast descent into another launch.
    fun liftBall(gap: Double, vy: Double) = gap >= 1.0 && vy >= -.04

    fun outlets(span: Int) = listOf(-1,1).map { side ->
        Jet(.0,LIP,side*maxOf(1,span)*.5,.0,1.5,.0,.875+.25*span)
    }

    fun plume(pos: MicroCoord, face: MicroFace, reverse: Boolean): List<MicroPoint> {
        val base = pos.center().move(if (reverse) face.back else face,.5/16)
        return listOf(base.move(MicroFace.U,(LIP-8)/16),base.move(MicroFace.U,.5))
    }
}

/** A column ends at the first interruption, or at build height. Nothing
 * above the waterline is part of the water column. Cache each sampled shaft
 * for the current pulse, including dry ones. */
internal class BubbleColumns {
    private val depths = IntArray(25)
    fun reset() = depths.fill(0)

    inline fun depth(x: Int, z: Int, available: Int, source: (Int) -> Boolean): Int {
        if (x !in -2..2 || z !in -2..2) return 0
        val index = 12+x+5*z
        val cached = depths[index]
        if (cached != 0) return cached-1
        var count = 0
        while (count < available && source(count+1)) count++
        depths[index] = count+1
        return count
    }
}
