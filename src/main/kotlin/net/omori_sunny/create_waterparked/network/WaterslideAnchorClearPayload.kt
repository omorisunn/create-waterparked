package net.omori_sunny.create_waterparked.network

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackItem
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.network.handling.IPayloadContext

// Clear selection.
class WaterslideAnchorClearPayload private constructor(val slot: Int, val expected: BlockPos?) : CustomPacketPayload {
    constructor() : this(-1, null)

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    fun handleOnServer(ctx: IPayloadContext) {
        ctx.enqueueWork {
            val player = ctx.player() ?: return@enqueueWork
            if (player !is ServerPlayer) return@enqueueWork
            val index = if (slot == -1) player.inventory.selected else slot
            if (index !in 0..8) return@enqueueWork
            val stack = player.inventory.getItem(index)
            if (stack.item !is WaterslideTrackItem) return@enqueueWork
            if (slot == -1 || WaterslideTrackPlacement.readAnchorFirstSelection(stack) == expected) {
                WaterslideTrackPlacement.clearPendingConnection(stack)
                player.inventory.setChanged()
            }
            WaterslideTrackPlacement.syncSlot(player, index)
        }
    }

    companion object {
        fun forSlot(slot: Int, stack: ItemStack) =
            WaterslideAnchorClearPayload(slot, WaterslideTrackPlacement.readAnchorFirstSelection(stack))

        val TYPE: CustomPacketPayload.Type<WaterslideAnchorClearPayload> = CustomPacketPayload.Type(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_anchor_clear")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WaterslideAnchorClearPayload> =
            StreamCodec.of(
                { buf, value ->
                    buf.writeVarInt(value.slot)
                    buf.writeBoolean(value.expected != null)
                    value.expected?.let { buf.writeBlockPos(it) }
                },
                { buf -> WaterslideAnchorClearPayload(buf.readVarInt(), if (buf.readBoolean()) buf.readBlockPos() else null) }
            )
    }
}
