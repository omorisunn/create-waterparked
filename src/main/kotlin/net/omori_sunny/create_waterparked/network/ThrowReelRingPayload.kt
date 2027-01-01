package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.pool.ReelLine
import java.util.UUID

/** Release an existing hand-held ring. Old requests cannot fire a newly grabbed ring. */
internal class ThrowReelRingPayload(private val id: Int, private val token: UUID) : CustomPacketPayload {
    override fun type() = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        val player = ctx.player() as? ServerPlayer ?: return
        ctx.enqueueWork { ReelLine.throwHeld(player, id, token) }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<ThrowReelRingPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "throw_reel_ring"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, ThrowReelRingPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.id).writeUUID(p.token) },
            { buf -> ThrowReelRingPayload(buf.readVarInt(), buf.readUUID()) })
    }
}
