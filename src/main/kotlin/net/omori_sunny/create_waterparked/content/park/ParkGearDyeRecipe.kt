package net.omori_sunny.create_waterparked.content.park

import net.minecraft.world.item.Item
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.RecipeSerializer
import net.omori_sunny.create_waterparked.content.raft.ModRecipeSerializers
import net.omori_sunny.create_waterparked.content.raft.SingleDyeRecipe
import net.omori_sunny.create_waterparked.content.registry.ModItems

class ParkGearDyeRecipe(category: CraftingBookCategory) : SingleDyeRecipe(category) {
    override fun accepts(item: Item) = item === ModItems.STRIPED_SWIM_RING || item === ModItems.BEACH_BALL
    override fun getSerializer(): RecipeSerializer<*> = ModRecipeSerializers.DYE_PARK_GEAR.get()
}
