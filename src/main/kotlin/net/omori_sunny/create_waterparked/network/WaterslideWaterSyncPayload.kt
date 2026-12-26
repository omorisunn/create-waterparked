package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.water.sync.FlowReceiver
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.network.flow.FlowPages
import net.omori_sunny.create_waterparked.network.flow.FlowWire

/** One fragment of an atomic FULL for exactly one world space. Ponder has no wire representation. */
class WaterslideWaterSyncPayload(
    val space: FlowSpaceKey.World, val revision: Long, val index: Int, val count: Int, val bytes: ByteArray
) : CustomPacketPayload {
    init {
        require(revision > 0 && count in 1..FlowPages.MAX_PAGES && index in 0 until count)
        require(bytes.size in 1..FlowPages.MAX_BYTES)
    }
    override fun type() = TYPE
    fun handleOnClient(ctx: IPayloadContext) { ctx.enqueueWork { FlowReceiver.receive(this, ctx.connection()) } }
    companion object {
        val TYPE = CustomPacketPayload.Type<WaterslideWaterSyncPayload>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "flow_full_v11"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideWaterSyncPayload> = StreamCodec.of({ b, p ->
            FlowWire.space(b, p.space)
            b.writeLong(p.revision); b.writeVarInt(p.index); b.writeVarInt(p.count); b.writeByteArray(p.bytes)
        }, { b -> WaterslideWaterSyncPayload(FlowWire.space(b), b.readLong(), b.readVarInt(), b.readVarInt(), b.readByteArray(FlowPages.MAX_BYTES)) })
    }
}
