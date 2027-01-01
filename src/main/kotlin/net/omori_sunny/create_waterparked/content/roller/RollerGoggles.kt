package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.kinetics.base.IRotate
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModBlocks

/** Deck speed includes idle travel and hinge motion; the speedometer must report only shaft RPM. */
internal fun rollerGoggles(tooltip: MutableList<Component>, rpm: Float, overstressed: Boolean,
                          length: Int?, locked: Boolean?, fallback: Boolean) {
    val header = LangBuilder(CreateWaterparked.ID)
    if (length == null) header.add(ModBlocks.ROLLER_HINGE_SHAFT.name).forGoggles(tooltip)
    else header.translate("roller.hinge_header").forGoggles(tooltip)
    IRotate.SpeedLevel.getFormattedSpeedText(rpm, overstressed).forGoggles(tooltip, 1)
    if (length != null && length > 0) LangBuilder(CreateWaterparked.ID)
        .translate("roller.length", Component.literal(length.toString()).withStyle(ChatFormatting.GOLD))
        .style(ChatFormatting.GRAY).forGoggles(tooltip, 1)
    if (locked == null) return
    val (key, color) = when {
        locked -> "roller.hinge_locked" to ChatFormatting.GOLD
        fallback -> "roller.hinge_fallback" to ChatFormatting.GRAY
        else -> "roller.hinge_unlocked" to ChatFormatting.AQUA
    }
    LangBuilder(CreateWaterparked.ID).translate(key).style(color).forGoggles(tooltip, 1)
}

internal fun rollerRemovalWarning(tooltip: MutableList<Component>) {
    LangBuilder(CreateWaterparked.ID).translate("roller.controller_removal")
        .style(ChatFormatting.GOLD).forGoggles(tooltip, 1)
}
