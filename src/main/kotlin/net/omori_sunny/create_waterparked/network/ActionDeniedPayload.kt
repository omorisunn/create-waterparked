package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

internal object ActionDeniedPayload : CustomPacketPayload {
    val TYPE = CustomPacketPayload.Type<ActionDeniedPayload>(
        ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "action_denied"))
    val CODEC: StreamCodec<RegistryFriendlyByteBuf, ActionDeniedPayload> = StreamCodec.unit(this)

    override fun type() = TYPE
    fun handle(ctx: IPayloadContext) {
        ctx.enqueueWork { ParkFeedback.localError() }
    }
}
