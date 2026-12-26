package net.omori_sunny.create_waterparked.network

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.SpillwayLayout
import net.omori_sunny.create_waterparked.content.parkwork.spillAt
import java.util.UUID

/** The same bounded frame is used for initial tracking and subsequent deltas. No root chunk dependency. */
data class SpillwaySlicePayload(val pos: BlockPos,val owner: UUID,val rev: Long,val time: Long,
                               val edges: Int,val start: Int,val end: Int,val fill: Int,val strength: Int,
                               val stops: List<Int>) : CustomPacketPayload {
    init {
        require(pos.x in -30000000..30000000 && pos.z in -30000000..30000000 && pos.y in -2048..2047)
        require(rev>=0 && time>=0 && edges in 0..15 && start in 0..15 && end in start+1..16)
        require(fill in 0..255 && strength in 0..255 && stops.size<=4 && stops.all { it in -SpillwayLayout.maxStop..SpillwayLayout.maxStop })
        require(stops.size==if (edges and 4 != 0 && strength>0) (end-start+7)/8 else 0)
    }
    override fun type() = TYPE
    private fun values() = intArrayOf(edges,start,end,fill,strength)+stops.toIntArray()
    internal fun writeTag(tag: CompoundTag) { tag.putLong("SliceTime",time); tag.putIntArray("Slice",values()) }
    companion object {
        private val TYPE=CustomPacketPayload.Type<SpillwaySlicePayload>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"spillway_slice"))
        private fun read(pos: BlockPos,id: UUID,rev: Long,time: Long,data: IntArray): SpillwaySlicePayload {
            require(data.size in 5..9)
            return SpillwaySlicePayload(pos,id,rev,time,data[0],data[1],data[2],data[3],data[4],data.drop(5))
        }
        internal fun fromTag(tag: CompoundTag,pos: BlockPos,id: UUID,rev: Long) = if (!tag.contains("Slice")) null else
            runCatching { read(pos,id,rev,tag.getLong("SliceTime"),tag.getIntArray("Slice")) }.getOrNull()
        private val CODEC=object : StreamCodec<RegistryFriendlyByteBuf,SpillwaySlicePayload> {
            override fun encode(buf: RegistryFriendlyByteBuf,value: SpillwaySlicePayload) {
                buf.writeBlockPos(value.pos); buf.writeUUID(value.owner); buf.writeVarLong(value.rev)
                buf.writeVarLong(value.time); buf.writeVarIntArray(value.values())
            }
            override fun decode(buf: RegistryFriendlyByteBuf) = read(buf.readBlockPos(),buf.readUUID(),buf.readVarLong(),buf.readVarLong(),buf.readVarIntArray(9))
        }
        fun register(registrar: PayloadRegistrar) {
            registrar.playToClient(TYPE,CODEC) { packet,context -> context.enqueueWork {
                val level=context.player().level()
                if (level.isClientSide) level.spillAt(packet.pos)?.accept(packet)
            } }
        }
    }
}
