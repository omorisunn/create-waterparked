package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey

class SlideCargoPayloads(val space: FlowSpaceKey.Main, val tick: Long, val changes: List<Change>) : CustomPacketPayload {
    data class Change(val id: Long, val state: State?)
    data class State(val edge: SlideEdgeKey, val rev: Long, val s: Double, val v: Double,
                     val spin: Double, val fallback: Vec3, val stack: ItemStack)
    override fun type() = TYPE
    companion object {
        val TYPE = CustomPacketPayload.Type<SlideCargoPayloads>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_cargo"))
        val STREAM_CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SlideCargoPayloads> {
            override fun encode(buf: RegistryFriendlyByteBuf, packet: SlideCargoPayloads) {
                buf.writeLong(packet.space.epoch); buf.writeResourceLocation(packet.space.dimension); buf.writeVarLong(packet.tick)
                buf.writeVarInt(packet.changes.size)
                for ((id, state) in packet.changes) {
                    buf.writeVarLong(id); buf.writeBoolean(state != null)
                    if (state == null) continue
                    buf.writeLong(state.edge.primaryStart); buf.writeLong(state.edge.primaryEnd); buf.writeLong(state.rev)
                    buf.writeDouble(state.s); buf.writeFloat(state.v.toFloat()); buf.writeFloat(state.spin.toFloat())
                    buf.writeVec3(state.fallback); ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, state.stack)
                }
            }
            override fun decode(buf: RegistryFriendlyByteBuf): SlideCargoPayloads {
                val space = FlowSpaceKey.Main(buf.readLong(), buf.readResourceLocation())
                val tick = buf.readVarLong(); val size = buf.readVarInt()
                require(size in 0..64)
                return SlideCargoPayloads(space, tick, List(size) {
                    val id = buf.readVarLong()
                    Change(id, if (!buf.readBoolean()) null else State(SlideEdgeKey(space, buf.readLong(), buf.readLong()),
                        buf.readLong(), buf.readDouble(), buf.readFloat().toDouble(), buf.readFloat().toDouble(),
                        buf.readVec3(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)))
                })
            }
        }
        fun register(registrar: PayloadRegistrar) {
            registrar.playToClient(TYPE, STREAM_CODEC) { payload, ctx ->
                ctx.enqueueWork { net.omori_sunny.create_waterparked.client.cargo.SlideCargoClient.receive(payload) }
            }
        }
    }
}
