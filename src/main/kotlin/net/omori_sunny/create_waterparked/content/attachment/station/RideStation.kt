package net.omori_sunny.create_waterparked.content.attachment.station

import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity

/** A measured passage is distinct from the speculative movement used for braking. */
internal interface RideStation {
    val comparator: Int
    fun adjust(level: ServerLevel, host: SlideAttachmentBlockEntity, player: Player)
    fun pass(level: ServerLevel, host: SlideAttachmentBlockEntity, rider: Entity, speed: Double)
    fun scale(level: ServerLevel, host: SlideAttachmentBlockEntity, from: Double, to: Double): Double = 1.0
}
