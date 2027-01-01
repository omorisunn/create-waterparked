package net.omori_sunny.create_waterparked.content.roller

import net.omori_sunny.create_waterparked.config.ModConfig

// Shared limits for travelling loads and their client-side corrections.
object RollerMomentum {

    // A downhill or thrown load can reach −1 block/tick. A missing tag
    // must remain distinguishable from every physical velocity, both ways.
    const val NO_LANDING: Float = Float.NEGATIVE_INFINITY

    // how fast a landing may hand a load over, in blocks per tick: the one ceiling a whole deck reads
    fun speedLimit(): Float = ModConfig.rollerDeckSpeedLimit()

    // how fast a client walks a load to the position a keyframe gave it: a correction is a slide, never a jump
    fun correctionSpeed(): Float = ModConfig.rollerDeckCorrectionSpeed()
}
