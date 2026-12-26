package net.omori_sunny.create_waterparked.ponder

import com.simibubi.create.foundation.ponder.CreatePonderPlugin
import com.simibubi.create.infrastructure.ponder.AllCreatePonderTags
import net.createmod.ponder.api.level.PonderLevel
import net.createmod.ponder.api.registration.*
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.client.ponder.catalog.*
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout as Layout

class WaterslidePonderPlugin : CreatePonderPlugin() {
    override fun getModId() = "create_waterparked"
    override fun registerScenes(helper: PonderSceneRegistrationHelper<ResourceLocation>) = WaterslidePonderScenes.register(helper)

    override fun registerTags(helper: PonderTagRegistrationHelper<ResourceLocation>) {
        val visible = Layout.orderedItems.associateBy(BuiltInRegistries.ITEM::getKey)
        for (topic in Topic.entries) {
            val icon = visible[id(topic.icon)] ?: continue
            val tag = helper.registerTag(topic.key).item(icon,true,false).title(topic.title).description(topic.description)
            if (topic.indexed) tag.addToIndex()
            tag.register()
            val members = helper.addToTag(topic.key)
            for ((key,item) in visible) {
                if (key.namespace != modId) continue
                val route = routes[key.path] ?: continue
                val include = when (topic) {
                    Topic.BUILDING -> item in Layout.buildingItems
                    Topic.ITEMS -> item in Layout.gearAndToolItems
                    else -> topic in route.topics
                }
                if (include) members.add(key)
            }
        }
        val displays = helper.addToTag(AllCreatePonderTags.DISPLAY_SOURCES)
        for (name in listOf("mechanical_door", "detector", "grab_bar")) displays.add(id("${name}_attachment"))
        val kinetics = helper.addToTag(AllCreatePonderTags.KINETIC_APPLIANCES)
        for (name in listOf("roller_conveyor", "mechanical_door_attachment", "accelerator_attachment")) kinetics.add(id(name))
    }

    override fun registerSharedText(helper: SharedTextRegistrationHelper) = Unit
    override fun indexExclusions(helper: IndexExclusionHelper) = Unit
    override fun onPonderLevelRestore(ponderLevel: PonderLevel) = WaterslidePonderRestore.onLevelRestore(ponderLevel)
}
