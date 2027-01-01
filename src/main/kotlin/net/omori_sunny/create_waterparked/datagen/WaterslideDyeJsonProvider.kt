package net.omori_sunny.create_waterparked.datagen

import com.google.gson.JsonObject
import net.minecraft.data.PackOutput
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.content.waterslide.SlideDyeFamilies

class WaterslideDyeJsonProvider(output: PackOutput, modId: String) :
    AssetJsonProvider(output, modId, "Waterparked assets: waterslide dye rules") {

    override fun gather(): Map<ResourceLocation, JsonObject> {
        val blocks = JsonObject()
        for ((id, family) in SlideDyeFamilies.byBlock) {
            blocks.add(id.toString(), JsonObject().apply { addProperty("target", family.pattern) })
        }
        blocks.add("create:framed_glass", JsonObject().apply { addProperty("dyeable", false) })
        val root = JsonObject().apply { add("blocks", blocks) }
        return mapOf(ResourceLocation.fromNamespaceAndPath(modId, "waterslide_dye") to root)
    }
}
