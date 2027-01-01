package net.omori_sunny.create_waterparked.client.editor

import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackItem
import net.omori_sunny.create_waterparked.game.WaterslideTrackPlacement
import net.omori_sunny.create_waterparked.network.WaterslideAnchorClearPayload
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.network.PacketDistributor

// Clear selection on hotbar switch.
@OnlyIn(Dist.CLIENT)
object WaterslideHotbarSync {

    private var lastSlot = -1
    internal fun reset() { lastSlot = -1 }

    @JvmStatic
    fun onClientTick(event: ClientTickEvent.Post) {
        val player = Minecraft.getInstance().player ?: return reset()
        if (SlideClientSession.isReplayView()) return reset()
        val selected = player.inventory.selected
        if (lastSlot >= 0 && selected != lastSlot) {
            val prev = player.inventory.getItem(lastSlot)
            if (prev.item is WaterslideTrackItem && WaterslideTrackPlacement.hasAnchorFirstSelection(prev)) {
                val clear = WaterslideAnchorClearPayload.forSlot(lastSlot,prev)
                WaterslideTrackPlacement.clearPendingConnection(prev)
                PacketDistributor.sendToServer(clear)
            }
        }
        lastSlot = selected
    }
}
