package net.omori_sunny.create_waterparked.network

import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import io.netty.buffer.Unpooled
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.micro.*
import net.neoforged.neoforge.fluids.FluidStack
import net.omori_sunny.create_waterparked.game.water.micro.StackKey
import net.omori_sunny.create_waterparked.game.water.micro.stack
import kotlin.math.roundToInt

/** Host-relative stream points keep subpixel precision even near the world border. */
data class MicroStatePayload(val pos: BlockPos, val revision: Int, val time: Long, val mask: Int,
                             val states: List<Visual>) : CustomPacketPayload {
    data class Visual(val water: Int, val flowMask: Int, val speed: Int, val phase: BucketPhase,
                      val since: Long, val active: Boolean, val open: Boolean, val path: List<MicroPoint>,
                      val selected: FluidKey? = null, val content: FluidKey? = if (water > 0) PlainWater else null,
                      val pathFluid: FluidKey? = if (path.isNotEmpty()) PlainWater else null, val paid: Boolean = true) {
        // Block tags store an int array. The network sends that array's length
        // and VarInts in the same order without an intermediate path buffer.
        private val packedSize get() = 5+3*path.size
        private inline fun forEachPacked(put: (Int) -> Unit) {
            put(water or (flowMask shl 10) or (phase.ordinal shl 16) or
                (if (active) 1 shl 18 else 0) or (if (open) 1 shl 19 else 0) or (if (!paid) 1 shl 20 else 0))
            put(speed)
            put(since.toInt())
            put((since ushr 32).toInt())
            put(path.size)
            for (point in path) {
                put((point.x*256).roundToInt())
                put((point.y*256).roundToInt())
                put((point.z*256).roundToInt())
            }
        }

        fun packed(): IntArray {
            val data = IntArray(packedSize)
            var i = 0
            forEachPacked { data[i++] = it }
            return data
        }

        internal fun writePacked(buf: RegistryFriendlyByteBuf) {
            buf.writeVarInt(packedSize)
            forEachPacked { buf.writeVarInt(it) }
        }
        companion object {
            fun unpack(data: IntArray): Visual {
                require(data.size in 5..245 && data[4] in 0..80 && data.size == 5+3*data[4])
                val bits = data[0]
                val since = (data[3].toLong() shl 32) or (data[2].toLong() and 0xffffffffL)
                require(bits ushr 21 == 0 && (bits and 1023) <= 1000 && data[1] in -36000..0)
                fun coord(i: Int) = data[i].also { require(it in -4096..4096) }/256.0
                return Visual(bits and 1023,(bits ushr 10) and 63,data[1],
                    BucketPhase.entries[(bits ushr 16) and 3],since,bits and (1 shl 18) != 0,
                    bits and (1 shl 19) != 0,List(data[4]) { i ->
                        MicroPoint(coord(5+i*3),coord(6+i*3),coord(7+i*3))
                    },paid = bits and (1 shl 20) == 0)
            }
        }
    }
    override fun type() = TYPE
    companion object {
        private const val SAMPLE_LIMIT = 8192
        /** Reject a non-serializable or oversized sample at the inlet, never in the tracking player's packet. */
        fun acceptsSample(registries: RegistryAccess, sample: FluidStack): Boolean {
            if (sample.isEmpty) return false
            if (sample.isComponentsPatchEmpty) return true
            val data = RegistryFriendlyByteBuf(Unpooled.buffer(256,SAMPLE_LIMIT),registries)
            return try {
                val normalized = sample.copyWithAmount(1)
                FluidStack.STREAM_CODEC.encode(data,normalized)
                val saved = normalized.saveOptional(registries) as? net.minecraft.nbt.CompoundTag ?: return false
                FluidStack.isSameFluidSameComponents(normalized,FluidStack.parseOptional(registries,saved))
            } catch (_: RuntimeException) { false } finally { data.release() }
        }
        val TYPE = CustomPacketPayload.Type<MicroStatePayload>(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"micro_state"))
        val STREAM_CODEC = object : StreamCodec<RegistryFriendlyByteBuf,MicroStatePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): MicroStatePayload {
                val pos = buf.readBlockPos(); val revision = buf.readVarInt(); val time = buf.readVarLong()
                val mask = buf.readVarInt()
                require(mask ushr 27 == 0)
                val count = buf.readVarInt()
                require(count in 0..mask.countOneBits()*3)
                val samples = List(count) {
                    val bytes = buf.readInt()
                    require(bytes in 1..SAMPLE_LIMIT && bytes <= buf.readableBytes())
                    val bounded = RegistryFriendlyByteBuf(buf.readSlice(bytes),buf.registryAccess(),buf.connectionType)
                    val sample = FluidStack.STREAM_CODEC.decode(bounded)
                    require(!bounded.isReadable && sample.amount == 1)
                    requireNotNull(StackKey.of(sample))
                }
                fun key(): FluidKey? {
                    val index = buf.readVarInt()
                    require(index in 0..count)
                    return samples.getOrNull(index-1)
                }
                return MicroStatePayload(pos,revision,time,mask,List(mask.countOneBits()) {
                    Visual.unpack(buf.readVarIntArray(245)).copy(selected=key(),content=key(),pathFluid=key()).also {
                        require((it.water > 0) == (it.content != null) && it.path.isNotEmpty() == (it.pathFluid != null))
                    }
                })
            }
            override fun encode(buf: RegistryFriendlyByteBuf, value: MicroStatePayload) {
                buf.writeBlockPos(value.pos); buf.writeVarInt(value.revision); buf.writeVarLong(value.time)
                buf.writeVarInt(value.mask)
                // Preserve first-use order and reserve index zero for absent samples.
                // Most hosts carry only water. Build an index only when many distinct
                // components would turn repeated comparisons into a quadratic scan.
                val table = ArrayList<FluidKey>(4)
                var lookup: HashMap<FluidKey,Int>? = null
                fun index(key: FluidKey?): Int {
                    if (key == null) return 0
                    val map = lookup
                    if (map != null) return map.getOrPut(key) { table.add(key); table.size }
                    val existing = table.indexOf(key)
                    if (existing >= 0) return existing+1
                    table.add(key)
                    if (table.size == 8) lookup = HashMap<FluidKey,Int>().also { ids ->
                        table.forEachIndexed { i,k -> ids[k] = i+1 }
                    }
                    return table.size
                }
                val indices = IntArray(3*value.states.size)
                var next = 0
                for (state in value.states) {
                    indices[next++] = index(state.selected)
                    indices[next++] = index(state.content)
                    indices[next++] = index(state.pathFluid)
                }
                buf.writeVarInt(table.size)
                for (key in table) {
                    val start = buf.writerIndex()
                    buf.writeInt(0)
                    FluidStack.STREAM_CODEC.encode(buf,key.stack(1))
                    val size = buf.writerIndex()-start-4
                    require(size in 1..SAMPLE_LIMIT)
                    buf.setInt(start,size)
                }
                next = 0
                for (state in value.states) {
                    state.writePacked(buf)
                    buf.writeVarInt(indices[next++])
                    buf.writeVarInt(indices[next++])
                    buf.writeVarInt(indices[next++])
                }
            }
        }
        fun register(registrar: PayloadRegistrar) { registrar.playToClient(TYPE,STREAM_CODEC,::handleOnClient) }
        fun handleOnClient(packet: MicroStatePayload, context: IPayloadContext) {
            context.enqueueWork {
                val level = context.player().level()
                if (level.isClientSide && level.isLoaded(packet.pos))
                    (level.getBlockEntity(packet.pos) as? MicroWaterparkBlockEntity)?.receive(packet)
            }
        }
    }
}
