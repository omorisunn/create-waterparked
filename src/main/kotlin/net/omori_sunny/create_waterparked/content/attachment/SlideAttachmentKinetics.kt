package net.omori_sunny.create_waterparked.content.attachment

import net.minecraft.world.level.Level
import kotlin.math.abs

// Proximity does not imply a shaft connection.
object SlideAttachmentKinetics {

    private const val MIN_SPEED = 1.0E-3f

    fun drivenSpeed(level: Level, sab: SlideAttachmentBlockEntity): Float {
        if (sab.level !== level || sab.isRemoved || !sab.hasNetwork() || sab.isOverStressed) return 0f
        return sab.speed.takeIf { it.isFinite() && abs(it) > MIN_SPEED } ?: 0f
    }
}
