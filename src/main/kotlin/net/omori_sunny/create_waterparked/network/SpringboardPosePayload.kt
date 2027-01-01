package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.SpringboardPoses
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform.Action

/** Only transitions and newly tracking spectators, never a per-tick pose stream. */
internal class SpringboardPosePayload(
    val rider: Int, val session: Int, val action: Action, val held: Int
) : CustomPacketPayload {
    override fun type() = TYPE

    fun handle(ctx: IPayloadContext) {
        ctx.enqueueWork { SpringboardPoses.receive(this) }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<SpringboardPosePayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "springboard_pose"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SpringboardPosePayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.rider).writeVarInt(p.session).writeEnum(p.action).writeByte(p.held) },
            { buf -> SpringboardPosePayload(buf.readVarInt(), buf.readVarInt(), buf.readEnum(Action::class.java),
                buf.readUnsignedByte().toInt()) })
    }
}
