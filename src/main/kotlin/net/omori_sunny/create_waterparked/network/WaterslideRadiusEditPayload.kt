package net.omori_sunny.create_waterparked.network

import com.simibubi.create.AllItems
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement as Placement
import net.omori_sunny.create_waterparked.game.physics.SlideSpace

class WaterslideRadiusEditPayload private constructor(
    val anchorPos: BlockPos, val radius: Float, private val expected: SlideEditStamp?
) : CustomPacketPayload {
    constructor(anchorPos: BlockPos, radius: Float) : this(anchorPos, radius, null)

    /** Retain the state seen at mouse-down, not the potentially newer one seen on release. */
    fun withRadius(radius: Float) = WaterslideRadiusEditPayload(anchorPos, radius, expected)

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
            apply(player)
        }
    }

    private fun apply(player: ServerPlayer) {
        val stack = player.mainHandItem
        if (!AllItems.WRENCH.isIn(stack) && stack.item !== ModItems.BRASS_PLIER) return
        val be = Placement.editableNeighborhood(player, anchorPos) ?: return
        if (!SlideEditStamp.matches(expected, SlideEditStamp.capture(player.serverLevel(), anchorPos))) return
        if (be.anchorPeerCurvesView.isEmpty()) MISSING.reject(player)
        else be.editRadius(radius)?.reject(player)
    }

    companion object {
        fun forEdit(level: Level, anchorPos: BlockPos, radius: Float) =
            WaterslideRadiusEditPayload(anchorPos.immutable(), radius, SlideEditStamp.capture(level, anchorPos))

        val TYPE: CustomPacketPayload.Type<WaterslideRadiusEditPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_radius_edit")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideRadiusEditPayload> = StreamCodec.of(
            { buf, value ->
                buf.writeBlockPos(value.anchorPos)
                buf.writeFloat(value.radius)
                SlideEditStamp.write(buf, value.expected)
            },
            { buf -> WaterslideRadiusEditPayload(buf.readBlockPos(), buf.readFloat(), SlideEditStamp.read(buf)) }
        )
    }
}

/** The BE has no synchronized geometry counter. Compare a stable version of its editable state instead. */
internal data class SlideEditStamp(val space: String, val revision: Long) {
    companion object {
        // Reversing an axis on the server produces -0.0. NBT's zero
        // singleton can read it back as +0.0 on the other side. Preserve
        // every nonzero bit, including the smallest real handle change.
        internal fun geometryBits(value: Float) = if (value == 0f) 0 else value.toBits()

        fun matches(expected: SlideEditStamp?, current: SlideEditStamp?): Boolean = expected != null && expected == current

        fun capture(level: Level, vararg positions: BlockPos) = capture(level, positions, null)

        fun captureEdge(level: Level, a: BlockPos, b: BlockPos) = capture(level, arrayOf(a), b)

        private fun capture(level: Level, positions: Array<out BlockPos>, onlyPeer: BlockPos?): SlideEditStamp? {
            if (positions.isEmpty() || !level.hasChunkAt(positions.first())) return null
            var revision = 1L
            fun mix(value: Long) { revision = 1000003L * revision + value }
            val space = SlideSpace.ofLevelAndSub(level, positions.first())
            fun anchor(pos: BlockPos): WaterslideAnchorBlockEntity? {
                if (!level.hasChunkAt(pos) || SlideSpace.ofLevelAndSub(level, pos) != space) return null
                return level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity
            }
            fun mixAnchor(be: WaterslideAnchorBlockEntity) {
                mix(be.blockPos.asLong())
                mix(if (be.legacySlideGeometry) 0L else 1L)
                mix(be.mountingFace.ordinal.toLong())
                mix(geometryBits(be.radius).toLong())
                mix(geometryBits(be.rawSlideLift()).toLong())
                mix(geometryBits(be.openEndExtensionBlocks).toLong())
                mix(geometryBits(be.jointBankRadians).toLong())
            }
            for (pos in positions) {
                val be = anchor(pos) ?: return null
                mixAnchor(be)
                if (onlyPeer != null && onlyPeer !in be.anchorPeerCurvesView) return null
                for ((peer, curve) in be.anchorPeerCurvesView.entries.sortedBy { it.key.asLong() }) {
                    if (onlyPeer != null && onlyPeer != peer) continue
                    val other = anchor(peer) ?: return null
                    mixAnchor(other)
                    mix(if (curve.isPrimary) 1L else 0L)
                    mix((be.curveProfileFor(peer)?.hashCode() ?: 0).toLong())
                    mix((other.curveProfileFor(pos)?.hashCode() ?: 0).toLong())
                    mix(curve.smoothing?.first?.toLong() ?: -1L)
                    mix(curve.smoothing?.second?.toLong() ?: -1L)
                    CoasterPeerCurveHandleLengths.getCanonicalLengths(curve)?.let { lengths ->
                        mix(geometryBits(lengths.first.toFloat()).toLong())
                        mix(geometryBits(lengths.second.toFloat()).toLong())
                    }
                    val origin = net.minecraft.world.phys.Vec3.atLowerCornerOf(pos)
                    for (v in listOf(curve.starts.first.subtract(origin), curve.starts.second.subtract(origin),
                            curve.axes.first, curve.axes.second, curve.normals.first, curve.normals.second)) {
                        // Create synchronizes relative starts. Keep precision at distant plot coordinates.
                        mix(geometryBits(v.x.toFloat()).toLong())
                        mix(geometryBits(v.y.toFloat()).toLong())
                        mix(geometryBits(v.z.toFloat()).toLong())
                    }
                }
            }
            return SlideEditStamp(space.cacheKey(level), revision)
        }

        fun write(buf: RegistryFriendlyByteBuf, stamp: SlideEditStamp?) {
            buf.writeBoolean(stamp != null)
            if (stamp != null) {
                buf.writeUtf(stamp.space, 512)
                buf.writeLong(stamp.revision)
            }
        }

        fun read(buf: RegistryFriendlyByteBuf): SlideEditStamp? =
            if (buf.readBoolean()) SlideEditStamp(buf.readUtf(512), buf.readLong()) else null
    }
}
