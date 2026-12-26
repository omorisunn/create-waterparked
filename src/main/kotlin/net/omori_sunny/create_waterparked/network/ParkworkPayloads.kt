package net.omori_sunny.create_waterparked.network

import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.WorkHost

/** The client reconstructs the same parabola. Only the cutoff time of each jet crosses the wire. */
class ParkworkPayloads(val pos: BlockPos, val clock: Long, val values: IntArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        private val TYPE = CustomPacketPayload.Type<ParkworkPayloads>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"parkwork_flow"))
        private val CODEC = object : StreamCodec<RegistryFriendlyByteBuf,ParkworkPayloads> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: ParkworkPayloads) {
                buf.writeBlockPos(value.pos); buf.writeVarLong(value.clock); buf.writeVarIntArray(value.values)
            }
            override fun decode(buf: RegistryFriendlyByteBuf) = ParkworkPayloads(
                buf.readBlockPos(),buf.readVarLong(),buf.readVarIntArray(30))
        }
        fun register(registrar: PayloadRegistrar) {
            registrar.playToClient(TYPE,CODEC) { packet,ctx ->
                ctx.enqueueWork {
                    val world = ctx.player().level()
                    if (world.isClientSide && world.isLoaded(packet.pos))
                        (world.getBlockEntity(packet.pos) as? WorkHost)?.work?.receive(packet.clock,packet.values)
                }
            }
        }
    }
}
