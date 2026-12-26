package net.omori_sunny.create_waterparked.content.park

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component

internal object WaterGauges {
    private const val LENGTH = 22

    fun bar(value: Int, maximum: Int, color: ChatFormatting): Component {
        val lit = when {
            value <= 0 -> 0
            value >= maximum -> LENGTH
            else -> (value * LENGTH / maximum).coerceIn(1, LENGTH - 1)
        }
        return Component.literal("|".repeat(lit)).withStyle(color)
            .append(Component.literal("|".repeat(LENGTH - lit)).withStyle(ChatFormatting.DARK_GRAY))
    }

    fun blaster(amount: Int, held: Int) = Component.empty()
        .append(bar(amount, WaterBlasterItem.CAPACITY, ChatFormatting.AQUA)).append("  ")
        .append(bar(held, WaterBlasterItem.FULL_PRESSURE, ChatFormatting.GOLD))
}
