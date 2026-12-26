package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.foundation.item.TooltipHelper
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.omori_sunny.create_waterparked.CreateWaterparked

internal fun bucketGoggles(water: Int, capacity: Int, phase: Phase): LangBuilder {
    val line = LangBuilder(CreateWaterparked.ID)
    val progress = BucketMotion.percent(water, capacity, phase)
        ?: return line.translate("gui.goggles.bucket_reset").style(ChatFormatting.GRAY)
    val color = if (progress == 100) ChatFormatting.GREEN else ChatFormatting.AQUA
    return line.translate("gui.goggles.bucket_progress").style(ChatFormatting.GRAY).space()
        .text(color, TooltipHelper.makeProgressBar(10, progress / 10)).text(color, "$progress%")
}
