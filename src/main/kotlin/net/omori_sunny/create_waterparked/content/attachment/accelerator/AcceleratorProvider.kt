package net.omori_sunny.create_waterparked.content.attachment.accelerator

import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideBandProvider

class AcceleratorProvider : SlideBandProvider() {
    companion object {
        internal val RUNNING = ResourceLocation.fromNamespaceAndPath(
            CreateWaterparked.ID, "textures/block/accelerator_belt.png"
        )
        internal val BRAKING = ResourceLocation.fromNamespaceAndPath(
            CreateWaterparked.ID, "textures/block/accelerator_belt_brake.png"
        )
        internal val STOPPED = ResourceLocation.fromNamespaceAndPath(
            CreateWaterparked.ID, "textures/block/accelerator_belt_idle.png"
        )
    }

    override fun backDistance(data: CompoundTag): Double = AcceleratorAttachment.distL(data).toDouble()

    override fun frontDistance(data: CompoundTag): Double = AcceleratorAttachment.distR(data).toDouble()

    override fun signatureExtra(ctx: SlideAttachmentModelContext): String =
        AcceleratorAttachment.directionDegrees(ctx.data).toString() + ":" + rate(ctx.data) +
            ":" + ctx.data.getBoolean(AcceleratorAttachment.TAG_BRAKE)

    private fun rate(data: CompoundTag) =
        AcceleratorBelt.displayRate(data.getFloat(AcceleratorAttachment.TAG_RATE))

    override fun lining(data: CompoundTag, stations: List<Station>, sides: Int): Lining {
        val belt = AcceleratorBelt(AcceleratorAttachment.directionRadians(data), rate(data))
        val rows = stations.map { s ->
            AcceleratorBelt.Row(s.along, sides) { angle -> shapedR(s, angle, FRAME) }
        }
        val texture = when {
            !belt.running -> STOPPED
            belt.showBrakeStripes(data.getBoolean(AcceleratorAttachment.TAG_BRAKE)) -> BRAKING
            else -> RUNNING
        }
        return Lining(texture, belt.scroll) { i, span, face ->
            belt.map(face, rows[i], rows[i + 1], span.a0, span.a1)
        }
    }
}
