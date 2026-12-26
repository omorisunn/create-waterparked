package net.omori_sunny.create_waterparked.network

import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit as Edit
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement

/** Slide-only envelope. The four CCS commit entry points still own preflight and publication. */
internal class WaterslideHandleEditPayload(
    val kind: Kind, val host: BlockPos, vector: Vec3, private val expected: SlideEditStamp?,
    val remote: BlockPos? = null, val index: Int = 0
) : CustomPacketPayload {
    enum class Kind { LIFT, TILT, OPEN_END, TANGENT }

    // All four CCS methods receive the original Vec3 at HEAD. Carry the stamp on that argument,
    // never in shared state that could authorize an unrelated, nested or later vanilla commit.
    private class StampedTarget(v: Vec3, val stamp: SlideEditStamp?) : Vec3(v.x, v.y, v.z)
    val target: Vec3 = StampedTarget(vector, expected)

    override fun type() = TYPE

    fun validTarget(): Boolean {
        val lengthSquared = target.lengthSqr()
        // Only the tangent is an offset. The other handles can target the world origin.
        return lengthSquared.isFinite() && (kind != Kind.TANGENT || lengthSquared >= 1e-12)
    }

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            val level = player.serverLevel()
            if (!level.hasChunkAt(host) || level.getBlockEntity(host) !is WaterslideAnchorBlockEntity) {
                MISSING.reject(player)
            } else if (!validTarget()) {
                INVALID.reject(player)
            } else when (kind) {
                Kind.LIFT -> Edit.commitLift(player, host, target)
                Kind.TILT -> Edit.commitTilt(player, host, target)
                Kind.OPEN_END -> Edit.commitOpenEndExtension(player, host, target)
                Kind.TANGENT -> Edit.commit(player, host, checkNotNull(remote), index, target)
            }
        }
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<WaterslideHandleEditPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_handle_edit"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideHandleEditPayload> = StreamCodec.of(
            { buf, edit ->
                buf.writeEnum(edit.kind)
                buf.writeBlockPos(edit.host)
                buf.writeVec3(edit.target)
                SlideEditStamp.write(buf, edit.expected)
                if (edit.kind == Kind.TANGENT) {
                    buf.writeBlockPos(checkNotNull(edit.remote))
                    buf.writeVarInt(edit.index)
                }
            },
            { buf ->
                val kind = buf.readEnum(Kind::class.java)
                val host = buf.readBlockPos()
                val target = buf.readVec3()
                val stamp = SlideEditStamp.read(buf)
                if (kind == Kind.TANGENT) WaterslideHandleEditPayload(kind, host, target, stamp, buf.readBlockPos(), buf.readVarInt())
                else WaterslideHandleEditPayload(kind, host, target, stamp)
            }
        )

        fun stampRoots(endpoint: BlockPos, neighbors: Collection<BlockPos>) =
            listOf(endpoint) + neighbors.sortedBy { it.asLong() }

        /** capture already walks each root's incident edges. CCS tangents can also repin
         * the other leg at each lifted neighbor, even when the user picked the far end. */
        fun capture(level: Level, endpoint: BlockPos, tangent: Boolean): SlideEditStamp? {
            if (!tangent) return SlideEditStamp.capture(level, endpoint)
            if (!level.hasChunkAt(endpoint)) return null
            val be = level.getBlockEntity(endpoint) as? WaterslideAnchorBlockEntity ?: return null
            val lifted = be.anchorPeerCurvesView.keys.filter { peer ->
                if (!level.hasChunkAt(peer)) return null
                val neighbor = level.getBlockEntity(peer) as? WaterslideAnchorBlockEntity ?: return null
                kotlin.math.abs(neighbor.liftBlocks) >= 1e-9f
            }
            return SlideEditStamp.capture(level, *stampRoots(endpoint, lifted).toTypedArray())
        }

        fun problem(target: Vec3, current: SlideEditStamp?): SlideEditFailure? {
            val expected = (target as? StampedTarget)?.stamp ?: return STALE
            if (current == null) return MISSING
            if (expected.space != current.space) return SPACE
            return if (SlideEditStamp.matches(expected, current)) null else STALE
        }

        @JvmStatic fun canEdit(player: ServerPlayer, be: WaterslideAnchorBlockEntity, target: Vec3, tangent: Boolean): Boolean {
            if (target !is StampedTarget || target.stamp == null) return STALE.reject(player)
            if (!WaterslideTrackPlacement.canEditHandle(player, be, target)) return false
            val current = capture(player.serverLevel(), be.blockPos, tangent)
            return problem(target, current)?.reject(player) ?: true
        }
    }
}
