package net.omori_sunny.create_waterparked.content.food

import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.registry.ModItems

internal class SnowConeItem(properties: Properties, val flavour: Flavour) : Item(properties) {
    override fun finishUsingItem(stack: ItemStack, level: Level, entity: LivingEntity): ItemStack {
        val result = super.finishUsingItem(stack, level, entity)
        if (!level.isClientSide) entity.addEffect(when (flavour) {
            Flavour.BERRY -> MobEffectInstance(MobEffects.MOVEMENT_SPEED, 300)
            Flavour.GLOW -> MobEffectInstance(MobEffects.NIGHT_VISION, 600)
            Flavour.MELON -> MobEffectInstance(MobEffects.WATER_BREATHING, 300)
        })
        return result
    }
}

internal fun fruitOf(item: Item) = when (item) {
    Items.SWEET_BERRIES -> Flavour.BERRY
    Items.GLOW_BERRIES -> Flavour.GLOW
    Items.MELON_SLICE -> Flavour.MELON
    else -> null
}

internal fun Flavour.fruitItem(): Item = when (this) {
    Flavour.BERRY -> Items.SWEET_BERRIES
    Flavour.GLOW -> Items.GLOW_BERRIES
    Flavour.MELON -> Items.MELON_SLICE
}

internal fun Flavour.coneItem(): Item = when (this) {
    Flavour.BERRY -> ModItems.BERRY_SNOW_CONE
    Flavour.GLOW -> ModItems.GLOW_SNOW_CONE
    Flavour.MELON -> ModItems.MELON_SNOW_CONE
}

internal fun ingredient(stack: ItemStack): ShaverSlot? {
    if (stack.isEmpty || !stack.componentsPatch.isEmpty) return null
    return when (stack.item) {
        Items.SNOWBALL -> ShaverSlot.SNOW
        Items.PAPER -> ShaverSlot.PAPER
        else -> if (fruitOf(stack.item) != null) ShaverSlot.FRUIT else null
    }
}
