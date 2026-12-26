package net.omori_sunny.create_waterparked.client.compat.jei

import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter
import mezz.jei.api.ingredients.subtypes.UidContext
import mezz.jei.api.registration.ISubtypeRegistration
import mezz.jei.api.registration.IRecipeRegistration
import mezz.jei.api.registration.IExtraIngredientRegistration
import mezz.jei.api.constants.RecipeTypes
import net.minecraft.core.NonNullList
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.component.DataComponents
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.*
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.item.crafting.*
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.registry.ModItems

@JeiPlugin
class InflatableBoatJeiPlugin : IModPlugin {
    private val dyeable get() = listOf(ModItems.INFLATABLE_BOAT_1X2, ModItems.INFLATABLE_BOAT_2X2, ModItems.STRIPED_SWIM_RING, ModItems.BEACH_BALL)

    private fun dyed(item: Item, dye: DyeColor) = ItemStack(item).apply {
        set(DataComponents.DYED_COLOR, DyedItemColor(dye.textureDiffuseColor, true))
    }

    override fun registerExtraIngredients(registration: IExtraIngredientRegistration) {
        val variants = mutableListOf<ItemStack>()
        for (item in dyeable) {
            if (item is InflatableBoat1x2Item) variants.add(ItemStack(item))
            for (color in DyeColor.entries) {
                if (item is InflatableBoat1x2Item && color == DyeColor.RED) continue
                variants.add(dyed(item, color))
            }
        }
        registration.addExtraItemStacks(variants)
    }

    override fun registerRecipes(registration: IRecipeRegistration) {
        val recipes = mutableListOf<RecipeHolder<CraftingRecipe>>()
        for (item in dyeable) for (color in DyeColor.entries) {
            val key = "jei/dye/${BuiltInRegistries.ITEM.getKey(item).path}/${color.serializedName}"
            val input = NonNullList.create<Ingredient>()
            input.add(Ingredient.of(item))
            input.add(Ingredient.of(DyeItem.byColor(color)))
            val recipe = ShapelessRecipe("", CraftingBookCategory.MISC, dyed(item, color), input)
            recipes.add(RecipeHolder(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, key), recipe))
        }
        registration.addRecipes(RecipeTypes.CRAFTING, recipes)
    }

    override fun getPluginUid(): ResourceLocation =
        ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "jei_plugin")

    override fun registerItemSubtypes(registration: ISubtypeRegistration) {
        for (item in dyeable) {
            registration.registerSubtypeInterpreter(
                item,
                object : ISubtypeInterpreter<ItemStack> {
                    override fun getSubtypeData(stack: ItemStack, context: UidContext): String {
                        val color = stack.get(DataComponents.DYED_COLOR)
                        return color?.let { (it.rgb() and 0xFFFFFF).toString() } ?: "base"
                    }

                    override fun getLegacyStringSubtypeInfo(stack: ItemStack, context: UidContext): String =
                        getSubtypeData(stack, context)
                }
            )
        }
    }
}
