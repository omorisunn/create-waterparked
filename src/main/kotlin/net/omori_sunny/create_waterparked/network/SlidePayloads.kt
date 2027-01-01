package net.omori_sunny.create_waterparked.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.physics.SlidePassage
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import java.util.UUID

data class SlideSampleWire(
    val time: Float,
    val cx: Double,
    val cy: Double,
    val cz: Double,
    val tcx: Double,
    val tcy: Double,
    val tcz: Double,
    val tx: Float,
    val ty: Float,
    val tz: Float,
    val ux: Float,
    val uy: Float,
    val uz: Float,
    val radius: Float,
    val speed: Float,
    val inTube: Boolean,
    val watered: Boolean,
    val passage: SlidePassage? = null
) {
    fun toSample(offset: Vec3? = null): SlideSample =
        SlideSample(
            time.toDouble(),
            offsetOrZero(cx, cy, cz, offset),
            offsetOrZero(tcx, tcy, tcz, offset),
            Vec3(tx.toDouble(), ty.toDouble(), tz.toDouble()),
            Vec3(ux.toDouble(), uy.toDouble(), uz.toDouble()),
            radius,
            speed.toDouble(),
            inTube,
            watered,
            passage = passage
        )

    private fun offsetOrZero(x: Double, y: Double, z: Double, offset: Vec3?): Vec3 =
        if (offset == null) Vec3(x,y,z)
        else Vec3(x + offset.x, y + offset.y, z + offset.z)

    companion object {
        // Keep plot offsets in doubles until the packet origin has been selected.
        fun from(s: SlideSample, offset: Vec3? = null): SlideSampleWire =
            SlideSampleWire(
                s.time.toFloat(),
                relCoord(s.center.x, offset?.x),
                relCoord(s.center.y, offset?.y),
                relCoord(s.center.z, offset?.z),
                relCoord(s.tubeCenter.x, offset?.x),
                relCoord(s.tubeCenter.y, offset?.y),
                relCoord(s.tubeCenter.z, offset?.z),
                s.tangent.x.toFloat(), s.tangent.y.toFloat(), s.tangent.z.toFloat(),
                s.up.x.toFloat(), s.up.y.toFloat(), s.up.z.toFloat(),
                s.radius,
                s.speed.toFloat(),
                s.inTube,
                s.watered,
                s.passage
            )

        private fun relCoord(value: Double, offset: Double?) = value - (offset ?: 0.0)
    }
}

// Full trajectory, sent once when a ride starts.
class SlideTrajectoryPayload(
    val sessionId: Long,
    val startTick: Long,
    val swimmingPose: Boolean,
    val subLevelId: UUID?,
    val contraptionEntityId: Int?,
    val samples: List<SlideSampleWire>
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnClient(ctx: IPayloadContext) {
        ctx.enqueueWork {
            SlideClientSession.start(this)
        }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideTrajectoryPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_trajectory")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideTrajectoryPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeLong(p.sessionId)
                    buf.writeLong(p.startTick)
                    buf.writeBoolean(p.swimmingPose)
                    buf.writeNullableUuid(p.subLevelId)
                    buf.writeNullableInt(p.contraptionEntityId)
                    buf.writeSamples(p.samples)
                },
                { buf ->
                    val sessionId = buf.readLong()
                    val startTick = buf.readLong()
                    val swimming = buf.readBoolean()
                    val subLevelId = buf.readNullableUuid()
                    val contraptionEntityId = buf.readNullableInt()
                    SlideTrajectoryPayload(
                        sessionId, startTick, swimming, subLevelId, contraptionEntityId, buf.readSamples()
                    )
                }
            )
    }
}

// Trajectory segment appended when the slide switches into another space.
class SlideSegmentPayload(
    val sessionId: Long,
    val startTick: Long,
    val subLevelId: UUID?,
    val contraptionEntityId: Int?,
    val samples: List<SlideSampleWire>
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnClient(ctx: IPayloadContext) {
        ctx.enqueueWork { SlideClientSession.appendSegment(this) }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideSegmentPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_segment")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideSegmentPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeLong(p.sessionId)
                    buf.writeLong(p.startTick)
                    buf.writeNullableUuid(p.subLevelId)
                    buf.writeNullableInt(p.contraptionEntityId)
                    buf.writeSamples(p.samples)
                },
                { buf ->
                    val sessionId = buf.readLong()
                    val startTick = buf.readLong()
                    val subLevelId = buf.readNullableUuid()
                    val contraptionEntityId = buf.readNullableInt()
                    SlideSegmentPayload(
                        sessionId, startTick, subLevelId, contraptionEntityId, buf.readSamples()
                    )
                }
            )
    }
}

// Client requests an early exit.
class SlideCancelPayload(val sessionId: Long) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            PlayerSlideController.onCancel(player, sessionId)
        }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideCancelPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_cancel")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideCancelPayload> =
            StreamCodec.of(
                { buf, p -> buf.writeLong(p.sessionId) },
                { buf -> SlideCancelPayload(buf.readLong()) }
            )
    }
}

// Server ends the ride; client clears its playback state.
class SlideEndPayload(
    val sessionId: Long,
    val reason: Byte,
    val x: Double,
    val y: Double,
    val z: Double,
    val vx: Float,
    val vy: Float,
    val vz: Float
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnClient(ctx: IPayloadContext) {
        ctx.enqueueWork {
            SlideClientSession.end(this)
        }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideEndPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_end")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideEndPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeLong(p.sessionId)
                    buf.writeByte(p.reason.toInt())
                    buf.writeDouble(p.x)
                    buf.writeDouble(p.y)
                    buf.writeDouble(p.z)
                    buf.writeFloat(p.vx)
                    buf.writeFloat(p.vy)
                    buf.writeFloat(p.vz)
                },
                { buf ->
                    SlideEndPayload(
                        buf.readLong(), buf.readByte(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat()
                    )
                }
            )
    }
}

// Periodic server time correction; timeScale carries attachment speed
// effects (e.g. a closing door braking the rider). With timeScale zero,
// a negative stop means wait for a replacement path, not a physical gate.
class SlideSyncPayload(val sessionId: Long, val elapsedTicks: Int, val timeScale: Float = 1f,
                       val stopTicks: Float = -1f) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnClient(ctx: IPayloadContext) {
        ctx.enqueueWork {
            SlideClientSession.sync(sessionId, elapsedTicks, timeScale, stopTicks)
        }
    }

    companion object {
        val TYPE: CustomPacketPayload.Type<SlideSyncPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_sync")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideSyncPayload> =
            StreamCodec.of(
                { buf, p ->
                    buf.writeLong(p.sessionId)
                    buf.writeInt(p.elapsedTicks)
                    buf.writeFloat(p.timeScale)
                    buf.writeFloat(p.stopTicks)
                },
                { buf -> SlideSyncPayload(buf.readLong(), buf.readInt(), buf.readFloat(), buf.readFloat()) }
            )
    }
}

// Server-side helper for sending slide packets.
object SlidePackets {
    @JvmStatic
    fun sendTo(player: ServerPlayer, payload: CustomPacketPayload) {
        PacketDistributor.sendToPlayer(player, payload)
    }
}

private fun RegistryFriendlyByteBuf.writeNullableUuid(uuid: UUID?) {
    writeBoolean(uuid != null)
    if (uuid != null) writeUUID(uuid)
}

private fun RegistryFriendlyByteBuf.readNullableUuid(): UUID? = if (readBoolean()) readUUID() else null

private fun RegistryFriendlyByteBuf.writeNullableInt(value: Int?) {
    writeBoolean(value != null)
    if (value != null) writeInt(value)
}

private fun RegistryFriendlyByteBuf.readNullableInt(): Int? = if (readBoolean()) readInt() else null

// One double precision origin per path keeps adjacent samples continuous
// even at the world border. Only a portal arrival adds two unit vectors.
internal fun RegistryFriendlyByteBuf.writeSamples(samples: List<SlideSampleWire>) {
    val first = samples.firstOrNull()
    val origin = if (first == null) Vec3.ZERO else Vec3(first.cx,first.cy,first.cz)
    writeVec3(origin)
    writeCollection(samples) { b, s ->
        b.writeFloat(s.time)
        b.writeFloat((s.cx-origin.x).toFloat())
        b.writeFloat((s.cy-origin.y).toFloat())
        b.writeFloat((s.cz-origin.z).toFloat())
        b.writeFloat((s.tcx-origin.x).toFloat())
        b.writeFloat((s.tcy-origin.y).toFloat())
        b.writeFloat((s.tcz-origin.z).toFloat())
        b.writeFloat(s.tx)
        b.writeFloat(s.ty)
        b.writeFloat(s.tz)
        b.writeFloat(s.ux)
        b.writeFloat(s.uy)
        b.writeFloat(s.uz)
        b.writeFloat(s.radius)
        b.writeFloat(s.speed)
        b.writeBoolean(s.inTube)
        b.writeByte((if (s.watered) 1 else 0) or (if (s.passage != null) 2 else 0))
        s.passage?.let {
            b.writeVector3f(it.departure.toVector3f())
            b.writeVector3f(it.arrival.toVector3f())
        }
    }

}

internal fun RegistryFriendlyByteBuf.readSamples(): List<SlideSampleWire> {
    val origin = readVec3()
    return readCollection({ ArrayList() }) { b ->
        val time = b.readFloat()
        val x = origin.x + b.readFloat()
        val y = origin.y + b.readFloat()
        val z = origin.z + b.readFloat()
        val tx = origin.x + b.readFloat()
        val ty = origin.y + b.readFloat()
        val tz = origin.z + b.readFloat()
        val vx = b.readFloat()
        val vy = b.readFloat()
        val vz = b.readFloat()
        val ux = b.readFloat()
        val uy = b.readFloat()
        val uz = b.readFloat()
        val radius = b.readFloat()
        val speed = b.readFloat()
        val inTube = b.readBoolean()
        val flags = b.readUnsignedByte().toInt()
        val portal = if (flags and 2 != 0) SlidePassage(
            Vec3(b.readVector3f()).normalize(),Vec3(b.readVector3f()).normalize()) else null
        SlideSampleWire(time,x,y,z,tx,ty,tz,vx,vy,vz,ux,uy,uz,radius,speed,inTube,flags and 1 != 0,portal)
    }
}
