package net.omori_sunny.create_waterparked.content.park

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents

internal class RaceCardItem(properties: Properties) : Item(properties) {
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, lines, flag)
        val card = stack.get(ModDataComponents.RACE_CARD)
        if (card == null) lines.add(Component.translatable("$descriptionId.blank").withStyle(ChatFormatting.GRAY))
        else lines.addAll(card.describe())
    }
}

internal fun RaceCard.describe() = buildList {
    add(Component.translatable("item.create_waterparked.race_card.length", length).withStyle(ChatFormatting.AQUA))
    rows.forEachIndexed { i, row ->
        add(Component.literal(row.text(i + 1, 64)).withStyle(when (i) {
            0 -> ChatFormatting.GOLD
            1 -> ChatFormatting.WHITE
            else -> ChatFormatting.YELLOW
        }))
    }
}
