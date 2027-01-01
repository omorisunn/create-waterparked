package net.omori_sunny.create_waterparked.network

import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideHandleDistance
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.logistics.*

// client to server: a wrench handle drag was committed
class SlideAttachmentEditPayload(
    val bePos: BlockPos,
    val kind: String,
    val value: Float,
    val rev: Long
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        val player = ctx.player() as? ServerPlayer ?: return
        ctx.enqueueWork { apply(player) }
    }

    private fun apply(player: ServerPlayer) {
        val level = player.level() as? ServerLevel ?: return
        if (!value.isFinite() || !com.simibubi.create.AllItems.WRENCH.isIn(player.mainHandItem) || !level.isLoaded(bePos)) return
        val be = level.getBlockEntity(bePos) as? SlideAttachmentBlockEntity ?: return
        val entry = be.entry ?: return
        if (be.bindingRev != rev) return
        val type = be.type() ?: return
        val valid = when (kind) {
            "stopL","stopR" -> type === ModSlideAttachments.MECHANICAL_DOOR
            "distL","distR" -> type === ModSlideAttachments.SLIDE_DETECTOR
            "accelL","accelR","accelDir" -> type === ModSlideAttachments.SLIDE_ACCELERATOR
            "grabHeight" -> type === ModSlideAttachments.GRAB_BAR
            "portAngle" -> SlideLogistics.isPort(type)
            "t" -> entry.site == SlideAttachmentSite.INTERIOR
            else -> false
        }
        if (!valid) return
        // Ignore obsolete tools and bindings above. A current commit can still fail permission,
        // reach or clearance checks after the player saw the local preview.
        if (!AttachmentAccess.canEdit(player,level,bePos) || !AttachmentAccess.canEdit(player,level,entry.curveA) ||
            !AttachmentAccess.canEdit(player,level,entry.curveB)) return ParkFeedback.error(player)
        val point = SlideAttachmentPos(entry.curveA,entry.curveB,entry.site,entry.t,entry.angle)
        val ctx = AttachmentAccess.resolve(level,type,point,bePos,be)?.context ?: return ParkFeedback.error(player)
        val center = ctx.position.subtract(ctx.radialOut.scale(ctx.radius + ctx.wallThickness - .1))
        if (!AttachmentAccess.visible(player,level,entry.curveA,ctx.position,false) &&
            !AttachmentAccess.visible(player,level,entry.curveA,center,false)) return ParkFeedback.error(player)
        when (kind) {
            "stopL", "stopR" -> entry.data.putFloat(
                if (kind == "stopL") MechanicalDoorAttachment.TAG_STOP_L
                else MechanicalDoorAttachment.TAG_STOP_R,
                value.coerceIn(SlideHandleDistance.MIN_DIST, SlideHandleDistance.MAX_DIST)
            )
            "distL", "distR" -> entry.data.putFloat(
                if (kind == "distL") DetectorAttachment.TAG_DIST_L else DetectorAttachment.TAG_DIST_R,
                value.coerceIn(SlideHandleDistance.MIN_DIST, SlideHandleDistance.MAX_DIST)
            )
            "accelL", "accelR" -> entry.data.putFloat(
                if (kind == "accelL") AcceleratorAttachment.TAG_DIST_L
                else AcceleratorAttachment.TAG_DIST_R,
                value.coerceIn(SlideHandleDistance.MIN_DIST, SlideHandleDistance.MAX_DIST)
            )
            "accelDir" -> entry.data.putFloat(
                AcceleratorAttachment.TAG_DIR,
                ((value % 360f) + 360f) % 360f
            )
            "grabHeight" -> {
                if (value !in GrabBarAttachment.MIN_HEIGHT..GrabBarAttachment.MAX_HEIGHT ||
                    GrabBarAttachment.chord(ctx, value.toDouble()) == null) return ParkFeedback.error(player)
                entry.data.putFloat(GrabBarAttachment.TAG_HEIGHT, value)
            }
            "t", "portAngle" -> {
                val next = if (kind == "t") point.copy(t=value) else point.copy(angle=((value%360)+360)%360)
                if (AttachmentAccess.resolve(level,type,next,bePos,be) == null) return ParkFeedback.error(player)
                be.bind(SlideAttachmentEntry(entry.typeId,entry.curveA,entry.curveB,entry.site,next.t,next.angle,entry.data))
                return
            }
        }
        be.notifyBlockUpdated()
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideAttachmentEditPayload> =
            CustomPacketPayload.Type(
                ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_attachment_edit")
            )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideAttachmentEditPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeBlockPos(p.bePos)
                    buf.writeUtf(p.kind, 16)
                    buf.writeFloat(p.value)
                    buf.writeLong(p.rev)
                },
                { buf -> SlideAttachmentEditPayload(buf.readBlockPos(), buf.readUtf(16), buf.readFloat(), buf.readLong()) }
            )
    }
}
