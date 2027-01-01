package net.omori_sunny.create_waterparked.client

import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem

/** Keep charges in the vanilla XP slot and release it immediately on key-up.
 * The level number is a separate GUI layer. */
internal object LaunchChargeHud {
    private const val WIDTH = 182
    private const val HEIGHT = 7
    private const val CAP = 11
    private const val CELL = 16
    private const val FILL = WIDTH - 2 * CAP
    private val frame = sprite("frame")
    private val water = sprite("water")
    private val ready = sprite("ready")

    private fun sprite(name: String) = ResourceLocation.fromNamespaceAndPath(
        CreateWaterparked.ID, "hud/launch_$name"
    )

    fun onRenderLayer(event: RenderGuiLayerEvent.Pre) {
        if (event.name != VanillaGuiLayers.EXPERIENCE_BAR || event.isCanceled) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        // NeoForge fires Pre even in creative and with F1. Leave the mount's jump meter alone.
        if (mc.options.hideGui || mc.screen != null || !player.isAlive ||
            player.isSpectator || player.jumpableVehicle() != null) return
        val partial = event.partialTick.getGameTimeDeltaPartialTick(false)
        val grip = GrabBarHoldClient.hudProgress(player, partial)
        val launch = grip ?: if (!player.isPassenger) ClientSpringboardCharge.progress(player, partial) else null
        val progress = launch ?: if (player.isUsingItem && player.useItem.item is WaterBlasterItem &&
            player.ticksUsingItem >= WaterBlasterItem.MIN_CHARGE_TICKS) {
            (player.ticksUsingItem + partial) / WaterBlasterItem.FULL_PRESSURE
        } else return

        event.isCanceled = true
        val gui = event.guiGraphics
        val x = gui.guiWidth() / 2 - WIDTH / 2
        // The two metal rails sit one pixel above and below the vanilla 5px XP slot.
        val y = gui.guiHeight() - 30
        val filled = (progress.coerceIn(0f, 1f) * FILL).toInt()
        gui.blitSprite(if (filled == FILL) ready else frame, x, y, WIDTH, HEIGHT)
        if (filled in 1 until FILL) {
            gui.blitSprite(water, WIDTH, HEIGHT, 0, 0, x, y, CAP + filled, HEIGHT)
            // Only highlight glass. Each cell starts and ends with one pixel of brass.
            val tip = (filled % CELL - 1).coerceIn(0, 2)
            if (tip > 0) {
                gui.blitSprite(water, WIDTH, HEIGHT, WIDTH - CAP - tip, 2, x + CAP + filled - tip, y + 2, tip, 3)
            }
        }
    }
}
