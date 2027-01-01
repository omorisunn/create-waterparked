package net.omori_sunny.create_waterparked.client.editor

import com.google.gson.JsonParser
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.world.item.DyeColor
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.waterslide.SlideDyePalette

@OnlyIn(Dist.CLIENT)
object WaterslideDyeRules {
    private val location = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "waterslide_dye.json")
    @Volatile private var palette = SlideDyePalette()

    @JvmStatic
    fun dyedBlockFor(blockId: ResourceLocation?, dye: DyeColor): ResourceLocation? {
        if (blockId == null) return null
        val target = palette.target(blockId, dye) ?: return null
        return target.takeIf { BuiltInRegistries.BLOCK.containsKey(it) }
    }

    fun reload(manager: ResourceManager) {
        val next = SlideDyePalette()
        // Minecraft returns the stack from lowest to highest priority.
        for (resource in manager.getResourceStack(location)) {
            try {
                resource.openAsReader().use { reader ->
                    val blocks = JsonParser.parseReader(reader).asJsonObject.getAsJsonObject("blocks") ?: return@use
                    for ((name, element) in blocks.entrySet()) {
                        val id = ResourceLocation.tryParse(name) ?: continue
                        try {
                            next.apply(id, element.asJsonObject)
                        } catch (e: RuntimeException) {
                            CreateWaterparked.LOGGER.warn("Invalid slide dye rule for {} in {}", id, resource.sourcePackId(), e)
                        }
                    }
                }
            } catch (e: Exception) {
                CreateWaterparked.LOGGER.error("Failed to load waterslide dye rules from {}", resource.sourcePackId(), e)
            }
        }
        palette = next
    }
}
