package net.omori_sunny.create_waterparked.client.item

import com.simibubi.create.foundation.item.ItemDescription
import com.simibubi.create.foundation.item.TooltipModifier
import net.createmod.catnip.lang.FontHelper
import net.minecraft.client.resources.language.I18n
import net.minecraft.core.registries.BuiltInRegistries
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkRegistry
import net.omori_sunny.create_waterparked.content.pump.CreativePumpRegistry
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments

object WaterslideItemTooltips {

    private const val KEY_PREFIX = "item.create_waterparked."

    @JvmStatic
    fun register() {
        val attachments = with(ModSlideAttachments) {
            listOf(SLIDE_INJECTOR, SLIDE_EXTRACTOR, CROSS_BLADE, MECHANICAL_DOOR, SLIDE_DETECTOR, SLIDE_ACCELERATOR, GRAB_BAR)
        }
        for (item in ParkworkRegistry.orderedCreativeItems() + attachments.map { it.item.get() }) {
            val name = BuiltInRegistries.ITEM.getKey(item).path
                .removeSuffix("_medium").removeSuffix("_large").removeSuffix("_jumbo")
            TooltipModifier.REGISTRY.register(item) { event ->
                if (I18n.exists("$KEY_PREFIX$name.tooltip.summary") && I18n.exists("$KEY_PREFIX$name.tooltip.condition") &&
                    I18n.exists("$KEY_PREFIX$name.tooltip.behaviour")) tooltip(event, name)
            }
        }
        val items = with(ModItems) {
            parkGear + listOf(COKE_TUBE_DRINK, INFLATABLE_BOAT_1X2, INFLATABLE_BOAT_2X2, ROLLER_CONVEYOR, INCOMPLETE_WATERSLIDE_TRACK)
        }
        for (item in items + MicroRegistry.orderedCreativeItems()) {
            val name = BuiltInRegistries.ITEM.getKey(item).path
            TooltipModifier.REGISTRY.register(item) { event -> tooltip(event, name) }
        }
        TooltipModifier.REGISTRY.register(ModItems.WATERSLIDE_ANCHOR) { event ->
            tooltip(event, "waterslide_anchor")
        }
        TooltipModifier.REGISTRY.register(ModItems.WATERSLIDE_TRACK) { event ->
            tooltip(event, "waterslide_track")
        }
        TooltipModifier.REGISTRY.register(ModItems.SLIDE_SKETCH) { event ->
            tooltip(event, "slide_sketch")
        }
        TooltipModifier.REGISTRY.register(ModItems.SLIDE_DRAFTING_TABLE) { event ->
            tooltip(event, "slide_drafting_table")
        }
        TooltipModifier.REGISTRY.register(ModItems.BRASS_PLIER) { event ->
            tooltip(event, "brass_plier", dialHint = true)
        }
        TooltipModifier.REGISTRY.register(CreativePumpRegistry.item.get()) { event ->
            tooltip(event, "creative_pump")
        }
    }

    private fun tooltip(event: ItemTooltipEvent, name: String, dialHint: Boolean = false) {
        val builder = ItemDescription.Builder(FontHelper.Palette.STANDARD_CREATE)
        builder.addSummary(I18n.get("$KEY_PREFIX$name.tooltip.summary"))
        builder.addBehaviour(
            I18n.get("$KEY_PREFIX$name.tooltip.condition"),
            I18n.get("$KEY_PREFIX$name.tooltip.behaviour")
        )
        if (dialHint) {
            builder.addBehaviour(
                I18n.get("$KEY_PREFIX$name.tooltip.dial.condition"),
                I18n.get("$KEY_PREFIX$name.tooltip.dial.behaviour")
            )
        }
        event.toolTip.addAll(1, builder.build().currentLines)
    }
}
