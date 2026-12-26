package net.omori_sunny.create_waterparked.network

import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.SlideEditFailure.*
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.SlideSketchData
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement as Placement

class SlideSketchApplyPayload private constructor(
    val first: BlockPos,
    val second: BlockPos,
    val clear: Boolean,
    private val expected: SlideEditStamp?
) : CustomPacketPayload {
    constructor(first: BlockPos, second: BlockPos, clear: Boolean) : this(first, second, clear, null)

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        fun forEdit(level: Level, first: BlockPos, second: BlockPos, clear: Boolean) =
            SlideSketchApplyPayload(first.immutable(), second.immutable(), clear, SlideEditStamp.capture(level, first, second))

        val TYPE = CustomPacketPayload.Type<SlideSketchApplyPayload>(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "slide_sketch_apply")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SlideSketchApplyPayload> =
            object : StreamCodec<RegistryFriendlyByteBuf, SlideSketchApplyPayload> {
                override fun decode(buf: RegistryFriendlyByteBuf): SlideSketchApplyPayload =
                    SlideSketchApplyPayload(
                        BlockPos.STREAM_CODEC.decode(buf),
                        BlockPos.STREAM_CODEC.decode(buf),
                        buf.readBoolean(), SlideEditStamp.read(buf)
                    )

                override fun encode(buf: RegistryFriendlyByteBuf, value: SlideSketchApplyPayload) {
                    BlockPos.STREAM_CODEC.encode(buf, value.first)
                    BlockPos.STREAM_CODEC.encode(buf, value.second)
                    buf.writeBoolean(value.clear)
                    SlideEditStamp.write(buf, value.expected)
                }
            }

        fun register(registrar: PayloadRegistrar) {
            registrar.playToServer(TYPE, STREAM_CODEC) { buf, ctx ->
                ctx.enqueueWork {
                    val player = ctx.player() as? ServerPlayer ?: return@enqueueWork
                    handle(buf, player)
                }
            }
        }

        private fun handle(payload: SlideSketchApplyPayload, player: ServerPlayer) {
            val stack = player.mainHandItem
            if (stack.item !== ModItems.SLIDE_SKETCH) {
                DENIED.reject(player)
                return
            }
            val level = player.serverLevel()
            val a = payload.first
            val b = payload.second
            val beA = Placement.editableNeighborhood(player, a) ?: return
            val beB = Placement.editableNeighborhood(player, b) ?: return
            if (a == b || b !in beA.anchorPeerCurvesView) {
                MISSING.reject(player)
                return
            }
            if (!SlideEditStamp.matches(payload.expected, SlideEditStamp.capture(level, a, b))) {
                STALE.reject(player)
                return
            }
            val profile = if (payload.clear) null else {
                SlideSketchData.of(stack)?.profile?.let { data ->
                    SlideProfile.of(data.anchors, data.handles, data.inHandles, data.modes, data.transition)
                        ?.takeIf { it.radii.all { r -> r.isFinite() && r > 0f } && it.bottomY.isFinite() }
                } ?: run {
                    INVALID.reject(player)
                    return
                }
            }
            if (beA.curveProfileFor(b) != profile || beB.curveProfileFor(a) != profile) {
                beA.editSharedProfile(beB, profile)?.reject(player)
            }
        }
    }
}
