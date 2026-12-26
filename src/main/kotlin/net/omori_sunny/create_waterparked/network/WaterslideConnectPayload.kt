package net.omori_sunny.create_waterparked.network

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext

class WaterslideConnectPayload(val first: BlockPos, val second: BlockPos) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            WaterslideTrackPlacement.commitSecondAnchorOnServer(player, InteractionHand.MAIN_HAND, first, second)
        }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<WaterslideConnectPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_connect")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideConnectPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, WaterslideConnectPayload::first,
            BlockPos.STREAM_CODEC, WaterslideConnectPayload::second,
            ::WaterslideConnectPayload
        )
    }
}
