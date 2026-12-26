package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CustomRecipe
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.level.Level

abstract class SingleDyeRecipe(category: CraftingBookCategory) : CustomRecipe(category) {
    protected abstract fun accepts(item: Item): Boolean

    private fun ingredients(input: CraftingInput): Pair<ItemStack, DyeItem>? {
        var base: ItemStack? = null
        var dye: DyeItem? = null
        for (i in 0 until input.size()) {
            val stack = input.getItem(i)
            if (stack.isEmpty) continue
            val item = stack.item
            when {
                dye == null && item is DyeItem -> dye = item
                base == null && accepts(item) -> base = stack
                else -> return null
            }
        }
        return (base ?: return null) to (dye ?: return null)
    }

    override fun matches(input: CraftingInput, level: Level) = ingredients(input) != null
    override fun canCraftInDimensions(width: Int, height: Int) = width * height >= 2
    override fun assemble(input: CraftingInput, registries: HolderLookup.Provider): ItemStack {
        val (base, dye) = ingredients(input) ?: return ItemStack.EMPTY
        return base.copyWithCount(1).apply {
            set(DataComponents.DYED_COLOR, DyedItemColor(dye.dyeColor.textureDiffuseColor, true))
        }
    }
}

class InflatableBoat1x2DyeRecipe(category: CraftingBookCategory) : SingleDyeRecipe(category) {
    override fun accepts(item: Item) = item is InflatableBoat1x2Item
    override fun getSerializer(): RecipeSerializer<*> = ModRecipeSerializers.DYE_BOAT.get()
}
