package net.omori_sunny.create_waterparked.gametest

import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.content.micro.BucketPhase
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.micro.PlainWater
import net.omori_sunny.create_waterparked.game.water.micro.StackKey
import net.omori_sunny.create_waterparked.network.MicroStatePayload
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MicroPayloadTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun microSampleOrder(test: GameTestHelper) {
        val registries = test.level.registryAccess()
        val named = FluidStack(Fluids.WATER,1).apply { set(DataComponents.CUSTOM_NAME,Component.literal("Lagoon")) }
        val selected = checkNotNull(StackKey.of(named))
        val lava = checkNotNull(StackKey.of(FluidStack(Fluids.LAVA,1)))
        val clock = (1L shl 40)+17
        val source = Visual(0,0,0,BucketPhase.FILL,0,true,false,emptyList(),selected=selected)
        val path = listOf(MicroPoint(.25,-.25,.125),MicroPoint(1.0,.5,-1.0))
        val spray = Visual(20,2,-55,BucketPhase.TIP,clock,false,true,path,pathFluid=StackKey.of(named.copyWithAmount(50)))
        val mixed = spray.copy(content=lava,pathFluid=PlainWater,paid=false)
        val packet = MicroStatePayload(BlockPos(-21,3,8),5,clock,1 or (1 shl 12) or (1 shl 26),listOf(source,spray,mixed))
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(),registries,ConnectionType.NEOFORGE)
        try {
            MicroStatePayload.STREAM_CODEC.encode(buf,packet)
            buf.markReaderIndex()
            check(MicroStatePayload.STREAM_CODEC.decode(buf) == packet && !buf.isReadable)
            buf.resetReaderIndex()

            // Verify the layout independently. Equal named samples share the first
            // index, null is zero, and each visual still uses the block tag data.
            check(buf.readBlockPos()==packet.pos && buf.readVarInt()==5 && buf.readVarLong()==clock)
            check(buf.readVarInt()==packet.mask && buf.readVarInt()==3)
            for (key in listOf(selected,PlainWater,lava)) {
                val sample = RegistryFriendlyByteBuf(buf.readSlice(buf.readInt()),registries,buf.connectionType)
                check(StackKey.of(FluidStack.STREAM_CODEC.decode(sample))==key && !sample.isReadable)
            }
            val indices = listOf(intArrayOf(1,0,0),intArrayOf(0,2,1),intArrayOf(0,3,2))
            packet.states.forEachIndexed { i,state ->
                check(buf.readVarIntArray(245).contentEquals(state.packed()))
                for (index in indices[i]) check(buf.readVarInt()==index)
            }
            check(!buf.isReadable)

            // Cross the short-table threshold and reuse an earlier component key.
            val unique = List(10) { i ->
                val stack = named.copy().apply { set(DataComponents.CUSTOM_NAME,Component.literal("Lagoon $i")) }
                source.copy(selected=checkNotNull(StackKey.of(stack)))
            }
            val many = packet.copy(mask=(1 shl 11)-1,states=unique+unique.first())
            buf.clear()
            MicroStatePayload.STREAM_CODEC.encode(buf,many)
            check(MicroStatePayload.STREAM_CODEC.decode(buf) == many && !buf.isReadable)
        } finally { buf.release() }
        test.succeed()
    }
}
