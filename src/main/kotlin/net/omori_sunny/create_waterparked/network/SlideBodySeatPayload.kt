package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.ParkRideHints
import java.util.UUID

/** A seat belongs to one ragdoll only. A UUID also survives the ordering
 * difference between a deferred mount and its passenger packet. */
internal class SlideBodySeatPayload(val seat: UUID, val parts: LongArray) : CustomPacketPayload {
    override fun type() = TYPE

    fun handle(ctx: IPayloadContext) {
        ctx.enqueueWork { ParkRideHints.mount(seat, parts) }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<SlideBodySeatPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_body_seat"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideBodySeatPayload> = StreamCodec.of(
            { buf, p -> buf.writeUUID(p.seat).writeLongArray(p.parts) },
            { buf ->
                val id = buf.readUUID()
                val count = buf.readVarInt()
                require(count in 0..6)
                SlideBodySeatPayload(id, LongArray(count) { buf.readLong() })
            })
    }
}
