package net.omori_sunny.create_waterparked.network

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.portal.BodyPortalClient
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import org.joml.Quaterniond
import java.util.UUID

/** Mark the change of frame in Sable's pose stream. Only the server can send
 * this, and it carries no request to create, move or load a sub-level. */
internal class SlideBodyPortalPayload(
    val tick: Int, val source: Vec3, val exit: Vec3, val rotation: Quaterniond, val bodies: List<UUID>
) : CustomPacketPayload {
    override fun type() = TYPE

    fun handleOnClient(ctx: IPayloadContext) {
        ctx.enqueueWork { BodyPortalClient.receive(this) }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<SlideBodyPortalPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"slide_body_portal"))

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideBodyPortalPayload> = StreamCodec.of(
            { buf, p ->
                buf.writeVarInt(p.tick)
                buf.writeVec3(p.source)
                buf.writeVec3(p.exit)
                val q = p.rotation
                buf.writeDouble(q.x).writeDouble(q.y).writeDouble(q.z).writeDouble(q.w)
                buf.writeByte(p.bodies.size)
                p.bodies.forEach(buf::writeUUID)
            },
            { buf ->
                val tick = buf.readVarInt()
                val source = buf.readVec3()
                val exit = buf.readVec3()
                val q = Quaterniond(buf.readDouble(),buf.readDouble(),buf.readDouble(),buf.readDouble())
                val count = buf.readUnsignedByte().toInt()
                require(count in 1..6 && q.lengthSquared() in .99..1.01 &&
                    source.lengthSqr().isFinite() && exit.lengthSqr().isFinite())
                SlideBodyPortalPayload(tick,source,exit,q.normalize(),List(count) { buf.readUUID() })
            }
        )

        fun send(level: ServerLevel, tx: PortalTransform, bodies: List<UUID>) {
            val tracking = SubLevelContainer.getContainer(level)?.trackingSystem() ?: return
            val payload = SlideBodyPortalPayload(tracking.interpolationTick,tx.from.center,tx.to.center,tx.rotation(),bodies)
            for (player in level.players()) {
                if (player.distanceToSqr(payload.source) <= 128.0*128.0 || player.distanceToSqr(payload.exit) <= 128.0*128.0)
                    PacketDistributor.sendToPlayer(player,payload)
            }
        }
    }
}
