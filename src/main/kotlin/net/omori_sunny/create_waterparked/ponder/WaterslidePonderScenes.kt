package net.omori_sunny.create_waterparked.ponder

import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.client.ponder.catalog.*
import net.omori_sunny.create_waterparked.client.ponder.scenes.Story
import net.omori_sunny.create_waterparked.content.registry.WaterparkedCreativeTabLayout as Layout

object WaterslidePonderScenes {
    private val schematicPaths = Lesson.entries.associate { id(it.key) to id(it.set.path) }
    @JvmStatic fun schematicPathFor(sceneId: ResourceLocation) = schematicPaths[sceneId]

    @JvmStatic fun register(registry: PonderSceneRegistrationHelper<ResourceLocation>) {
        val visible = Layout.orderedItems.associateBy(BuiltInRegistries.ITEM::getKey)
        for ((name,route) in routes) {
            val item = visible[id(name)] ?: continue
            val section = if (item in Layout.buildingItems) Topic.BUILDING else Topic.ITEMS
            for ((index,lesson) in route.lessons.withIndex()) {
                val board = registry.addStoryBoard(id(name),lesson.set.path, { builder,util ->
                    Story(lesson,name,builder,util).play()
                },section.key,*route.topics.map { it.key }.toTypedArray())
                if (index > 0) board.orderAfter(route.lessons[index-1].key)
            }
        }
    }
}
