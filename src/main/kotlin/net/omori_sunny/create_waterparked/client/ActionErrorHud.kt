package net.omori_sunny.create_waterparked.client

import net.minecraft.Util
import net.minecraft.client.gui.GuiGraphics
import net.neoforged.neoforge.client.event.ScreenEvent
import net.omori_sunny.create_waterparked.client.gui.SlideDraftingTableScreen
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvents
import net.neoforged.neoforge.client.event.RenderGuiEvent

internal object ActionErrorHud {
    private val pulse = ActionPulse()

    fun reject() {
        val mc = Minecraft.getInstance()
        if (mc.player?.isAlive != true || !pulse.trigger(Util.getMillis())) return
        mc.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.COPPER_BULB_TURN_OFF, .82f, .48f))
    }

    fun clear() = pulse.clear()

    fun render(event: RenderGuiEvent.Post) {
        val alpha = pulse.alpha(Util.getMillis())
        if (alpha == 0) return
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui || mc.screen != null || mc.player?.isAlive != true) return
        val gui = event.guiGraphics
        draw(gui, gui.guiWidth() / 2, gui.guiHeight() / 2, alpha)
    }

    fun renderScreen(event: ScreenEvent.Render.Post) {
        if (event.screen !is SlideDraftingTableScreen) return
        val alpha = pulse.alpha(Util.getMillis())
        if (alpha > 0) draw(event.guiGraphics, event.mouseX, event.mouseY, alpha)
    }

    private fun draw(gui: GuiGraphics, x: Int, y: Int, alpha: Int) {
        val shadow = (alpha shl 24) or 0x471B13
        val red = (alpha shl 24) or 0xFF5945
        val light = (alpha shl 24) or 0xFFB69C
        // Leave the reticle and vanilla attack indicator unobstructed.
        for (side in -1..1 step 2) {
            val edge = x + side * 12
            val tip = edge - side * 3
            gui.fill(edge - 2, y - 5, edge + 2, y + 5, shadow)
            gui.fill(edge - 1, y - 4, edge + 1, y + 4, red)
            gui.fill(tip, y - 4, edge, y - 2, red)
            gui.fill(tip, y + 2, edge, y + 4, red)
            gui.fill(edge - 1, y - 4, edge + 1, y - 3, light)
        }
    }
}
