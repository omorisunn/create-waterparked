package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import java.util.UUID

/** The rendered first-person eye of a real rider, including mouse input.
 * Consumed only while spectating that player in a local replay. */
internal data class SlideReplayFrame(
    val rider: UUID, val ms: Int, val eye: Vec3, val yaw: Float, val pitch: Float, val roll: Float,
    val fov: Float = 0f, val active: Boolean = true, val carrier: ReplayCarrier? = null
) : CustomPacketPayload {
    override fun type() = TYPE

    fun valid() = ms >= 0 && carrier?.valid() != false && eye.lengthSqr() < 2.0e15 &&
        yaw.isFinite() && pitch in -90f..90f && roll in -180f..180f && (fov == 0f || fov in 1f..179f)

    companion object {
        val TYPE = CustomPacketPayload.Type<SlideReplayFrame>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "replay_eye"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideReplayFrame> = StreamCodec.of(
            { buf, p ->
                buf.writeUUID(p.rider)
                buf.writeVarInt(p.ms)
                buf.writeVec3(p.eye)
                buf.writeFloat(p.yaw)
                buf.writeFloat(p.pitch)
                buf.writeFloat(p.roll)
                buf.writeFloat(p.fov)
                buf.writeBoolean(p.active)
                p.carrier?.write(buf)
            },
            { b ->
                val frame = SlideReplayFrame(b.readUUID(), b.readVarInt(), b.readVec3(),
                    b.readFloat(), b.readFloat(), b.readFloat())
                // Early recordings ended after roll. Zero FOV leaves the viewer's setting intact.
                if (!b.isReadable) frame else frame.copy(fov = b.readFloat(), active = b.readBoolean(),
                    carrier = if (b.isReadable) ReplayCarrier.read(b) else null)
            }
        )
    }
}
