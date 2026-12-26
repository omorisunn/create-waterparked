package net.omori_sunny.create_waterparked.network

import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockItem
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentSite
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.attachment.SlideHandleDistance
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity

// C2S: the player confirmed a slide position for a held SAB item (phase 1).
// The server validates the position against the live curve and stores the
// component on the held stack; the component push carries the glint back.
class SlideAttachmentSelectPayload(
    val typeId: String,
    val curveA: BlockPos,
    val curveB: BlockPos,
    val site: SlideAttachmentSite,
    val t: Float,
    val angle: Float,
    val hand: InteractionHand, val dimension: ResourceLocation, val seq: Long, val stamp: Long, val cancel: Boolean
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        val player = ctx.player() as? ServerPlayer ?: return
        ctx.enqueueWork { apply(player) }
    }

    private fun apply(player: ServerPlayer) {
        val level = player.level() as? ServerLevel ?: return
        val type = SlideAttachmentTypes.byTypeIdString(typeId) ?: return
        if (level.dimension().location() != dimension || type.site != site || t !in 0f..1f || !angle.isFinite()) return
        if (!cancel && site == SlideAttachmentSite.ENDPOINT && t in .2f.. .8f) return
        if (!cancel && site == SlideAttachmentSite.INTERIOR && t !in SlideHandleDistance.MIN_T..SlideHandleDistance.MAX_T) return

        val tFinal = when (type.site) {
            SlideAttachmentSite.ENDPOINT -> if (t < 0.5f) 0f else 1f
            SlideAttachmentSite.INTERIOR ->
                t.coerceIn(SlideHandleDistance.MIN_T, SlideHandleDistance.MAX_T)
        }
        AttachmentAccess.select(player,hand,type,SlideAttachmentPos(curveA,curveB,site,tFinal,((angle%360f)+360f)%360f),seq,t,stamp,cancel)
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideAttachmentSelectPayload> =
            CustomPacketPayload.Type(
                ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_attachment_select")
            )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideAttachmentSelectPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeUtf(p.typeId, 128)
                    buf.writeLong(p.curveA.asLong())
                    buf.writeLong(p.curveB.asLong())
                    buf.writeBoolean(p.site == SlideAttachmentSite.ENDPOINT)
                    buf.writeFloat(p.t)
                    buf.writeFloat(p.angle)
                    buf.writeBoolean(p.hand == InteractionHand.MAIN_HAND); buf.writeResourceLocation(p.dimension)
                    buf.writeLong(p.seq); buf.writeLong(p.stamp); buf.writeBoolean(p.cancel)
                },
                { buf ->
                    SlideAttachmentSelectPayload(
                        buf.readUtf(128),
                        BlockPos.of(buf.readLong()),
                        BlockPos.of(buf.readLong()),
                        if (buf.readBoolean()) SlideAttachmentSite.ENDPOINT else SlideAttachmentSite.INTERIOR,
                        buf.readFloat(),
                        buf.readFloat(), if (buf.readBoolean()) InteractionHand.MAIN_HAND else InteractionHand.OFF_HAND,
                        buf.readResourceLocation(), buf.readLong(), buf.readLong(), buf.readBoolean()
                    )
                }
            )
    }
}
