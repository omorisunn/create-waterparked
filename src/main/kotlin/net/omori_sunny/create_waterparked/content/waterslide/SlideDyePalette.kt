package net.omori_sunny.create_waterparked.content.waterslide

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.DyeColor
import net.omori_sunny.create_waterparked.CreateWaterparked

/** One set of targets for the client and the generated resource pack. */
internal object SlideDyeFamilies {
    class Family(namespace: String, suffix: String) {
        val pattern = "$namespace:%s_$suffix"
        val variants = DyeColor.entries.map { ResourceLocation.fromNamespaceAndPath(namespace, "${it.serializedName}_$suffix") }
    }

    val byBlock = buildMap<ResourceLocation, Family> {
        fun family(namespace: String, suffix: String, base: String? = null) {
            val family = Family(namespace, suffix)
            if (base != null) put(ResourceLocation.fromNamespaceAndPath(namespace, base), family)
            for (variant in family.variants) put(variant, family)
        }
        family("minecraft", "stained_glass", "glass")
        family("minecraft", "stained_glass_pane", "glass_pane")
        for (suffix in listOf("terracotta", "candle", "shulker_box")) family("minecraft", suffix, suffix)
        for (suffix in listOf("wool", "carpet", "concrete", "concrete_powder", "bed", "banner", "wall_banner", "candle_cake"))
            family("minecraft", suffix)
        for (suffix in listOf("pool_tiles", "pool_tile_slab", "pool_tile_stairs")) family(CreateWaterparked.ID, suffix)
    }
}

/** Resolve templates on reload, leaving the render path with two lookups and no string parsing. */
internal class SlideDyePalette {
    private val overrides = mutableMapOf<ResourceLocation, List<ResourceLocation?>>()

    fun target(block: ResourceLocation, dye: DyeColor): ResourceLocation? {
        val variants = overrides[block] ?: SlideDyeFamilies.byBlock[block]?.variants
        return variants?.getOrNull(dye.ordinal)
    }

    fun apply(block: ResourceLocation, rule: JsonObject) {
        if (rule.get("dyeable")?.asBoolean == false) {
            overrides[block] = emptyList()
            return
        }
        val mapping = rule.getAsJsonObject("mapping")?.entrySet()?.mapNotNull { (name, id) ->
            ResourceLocation.tryParse(id.asString)?.let { name to it }
        }?.toMap()
        val pattern = rule.get("target")?.asString
        when {
            !mapping.isNullOrEmpty() -> overrides[block] = DyeColor.entries.map { mapping[it.serializedName] }
            pattern != null -> overrides[block] = DyeColor.entries.map {
                ResourceLocation.tryParse(pattern.replace("%s", it.serializedName))
            }
            else -> overrides.remove(block)
        }
    }
}
