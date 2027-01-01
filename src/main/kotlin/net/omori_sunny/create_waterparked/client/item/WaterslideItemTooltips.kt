package net.omori_sunny.create_waterparked.client.item

import com.simibubi.create.foundation.item.ItemDescription
import com.simibubi.create.foundation.item.TooltipModifier
import net.createmod.catnip.lang.FontHelper
import net.minecraft.client.resources.language.I18n
import net.minecraft.core.registries.BuiltInRegistries
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent
import net.omori_sunny.create_waterparked.content.pool.PoolArchitecture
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
            listOf(SLIDE_INJECTOR, SLIDE_EXTRACTOR, CROSS_BLADE, MECHANICAL_DOOR, SLIDE_DETECTOR, SLIDE_ACCELERATOR, GRAB_BAR) + instruments.values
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
            parkGear + listOf(COKE_TUBE_DRINK, INFLATABLE_BOAT_1X2, INFLATABLE_BOAT_2X2, ROLLER_CONVEYOR,
                INCOMPLETE_WATERSLIDE_TRACK, WATERSLIDE_ANCHOR, WATERSLIDE_TRACK, SLIDE_SKETCH,
                SLIDE_DRAFTING_TABLE, BRASS_PLIER, CreativePumpRegistry.item.get(), ModSlideAttachments.PORTAL.item.get())
        }
        for (item in items + MicroRegistry.orderedCreativeItems()) {
            val name = BuiltInRegistries.ITEM.getKey(item).path
            val extra = extraSection(name)
            TooltipModifier.REGISTRY.register(item) { event -> tooltip(event, name, extra) }
        }
        for (entry in ModItems.poolArchitecture) {
            val id = entry.id.path
            val name = when {
                id in PoolArchitecture.markings -> "lane_tiles"
                id.endsWith("_pool_tiles") -> "pool_tiles"
                id == "brass_ice_shaver" || id == "brass_current_jet" || id == "brass_raft_dock" -> id
                id.endsWith("_beach_target") -> "beach_target"
                id == "beach_net" || id == "brass_rally_counter" -> id
                id == "brass_river_sprint_target" -> id
                id == "brass_splash_target" || id == "brass_duck_race" || id == "brass_tide_lamp" -> id
                id.endsWith("_changing_curtain") -> "changing_curtain"
                id == "brass_lifeguard_chair" || id == "brass_rescue_reel" -> id
                id == "brass_changing_partition" || id == "brass_towel_rail" -> id
                id == "brass_rinse_shower" -> id
                id == "brass_springboard" || id == "brass_deck_handrail" -> id
                id == "brass_parasol_stand" -> id
                id == "brass_swim_hoop" -> id
                id == "brass_skylight" || id == "smoked_brass_skylight" || id == "brass_ridge_light" -> id
                id == "glazed_pool_planter" || id == "brass_vine_trellis" || id == "floating_lotus_lantern" -> id
                id == "brass_directory_board" || id == "brass_directory_post" -> id
                id.endsWith("_queue_post") -> "queue_post"
                id == "brass_swing_gate" -> id
                id.endsWith("_sun_lounger") -> "sun_lounger"
                id == "slatted_pool_bench" || id == "brass_cafe_table" -> id
                id.endsWith("_pool_awning") -> "pool_awning"
                id == "brass_signal_lamp" || id == "brass_pool_sign" || id == "floating_lane_rope" ||
                    id == "brass_turnstile" || id == "pool_pennants" ||
                    id == "brass_scoreboard" ||
                    id == "brass_pool_window" || id == "brass_walkway_grate" || id == "brass_awning_post" -> id
                else -> continue
            }
            TooltipModifier.REGISTRY.register(entry.get()) { event -> tooltip(event, name) }
        }
    }

    internal fun extraSection(name: String): String? = when (name) {
        "brass_plier" -> "dial"
        "roller_conveyor" -> "shore"
        "portal_attachment" -> "access"
        else -> null
    }

    private fun tooltip(event: ItemTooltipEvent, name: String, extra: String? = null) {
        val builder = ItemDescription.Builder(FontHelper.Palette.STANDARD_CREATE)
        builder.addSummary(I18n.get("$KEY_PREFIX$name.tooltip.summary"))
        builder.addBehaviour(
            I18n.get("$KEY_PREFIX$name.tooltip.condition"),
            I18n.get("$KEY_PREFIX$name.tooltip.behaviour")
        )
        if (extra != null) {
            builder.addBehaviour(
                I18n.get("$KEY_PREFIX$name.tooltip.$extra.condition"),
                I18n.get("$KEY_PREFIX$name.tooltip.$extra.behaviour")
            )
        }
        event.toolTip.addAll(1, builder.build().currentLines)
    }
}
