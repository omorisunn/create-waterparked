package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.IHaveSlideAttachmentEditor
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachment
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType
import net.omori_sunny.create_waterparked.content.attachment.SlideHandleDistance
import kotlin.math.abs
import kotlin.math.roundToLong

// adds a one shot velocity pulse along its own 2D direction when a rider crosses the band
class AcceleratorAttachment(
    type: SlideAttachmentType,
    entry: SlideAttachmentEntry
) : SlideAttachment(type, entry), IHaveSlideAttachmentEditor {

    override fun slideEditorKey(): String? = AcceleratorDistanceEditor.EDITOR_KEY

    companion object {
        const val TAG_DIST_L = "AccelDistL"

        const val TAG_DIST_R = "AccelDistR"

        const val TAG_DIR = "AccelDir"

        const val TAG_RATE = "AccelRate"

        // Optional paint for a designated braking zone. Does not affect the impulse.
        const val TAG_BRAKE = "AccelBrake"

        private const val RATE_EPSILON = 0.05f

        fun distL(data: CompoundTag): Float = SlideHandleDistance.read(data, TAG_DIST_L)

        fun distR(data: CompoundTag): Float = SlideHandleDistance.read(data, TAG_DIST_R)

        // degrees from the slide tangent toward the tube lateral axis
        fun directionDegrees(data: CompoundTag): Float = data.getFloat(TAG_DIR)

        fun directionRadians(data: CompoundTag): Double =
            Math.toRadians(directionDegrees(data).toDouble())

        // blocks per second added at the given rpm, signed by the rotation direction
        fun pulseSpeed(rpm: Float): Double =
            ModConfig.acceleratorReferenceRpm().toDouble().takeIf { it.isFinite() && it > 0.0 }
                ?.let { ModConfig.acceleratorBaseSpeed() * rpm / it }?.takeIf(Double::isFinite) ?: 0.0

        internal fun updateRate(data: CompoundTag, rate: Float): Boolean {
            val previous = data.getFloat(TAG_RATE)
            if (rate == previous) return false
            // Keep the arrow animation responsive, but never suppress a change visible in goggles.
            if (rate * previous > 0 && abs(rate - previous) < RATE_EPSILON &&
                (abs(rate.toDouble()) * 10).roundToLong() == (abs(previous.toDouble()) * 10).roundToLong()) return false
            data.putFloat(TAG_RATE, rate)
            return true
        }
    }

    // the client cannot read the server config, so the rate travels in the synced data
    override fun serverTick(level: net.minecraft.server.level.ServerLevel, sab: SlideAttachmentBlockEntity) {
        val rpm = SlideAttachmentKinetics.drivenSpeed(level, sab)
        if (updateRate(data, pulseSpeed(rpm).toFloat())) sync(sab)
    }

    override fun disconnected(sab: SlideAttachmentBlockEntity) {
        if (updateRate(data, 0f)) sync(sab)
    }

    override fun addToGoggleTooltip(
        sab: SlideAttachmentBlockEntity,
        tooltip: MutableList<Component>,
        isPlayerSneaking: Boolean
    ) {
        speedGoggles(sab, tooltip)
        val rate = data.getFloat(TAG_RATE).takeIf(Float::isFinite) ?: 0f
        val key = when {
            rate > 0f -> "gui.goggles.accelerator_forward"
            rate < 0f -> "gui.goggles.accelerator_reverse"
            else -> "gui.goggles.accelerator_idle"
        }
        LangBuilder(CreateWaterparked.ID).translate(key).style(ChatFormatting.GRAY).space()
            .text(ChatFormatting.AQUA, "%.1f m/s".format(java.util.Locale.ROOT, abs(rate))).forGoggles(tooltip, 1)
    }
}
