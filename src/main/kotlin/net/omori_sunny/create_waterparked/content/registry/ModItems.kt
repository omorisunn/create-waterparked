package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.content.food.CokeTubeDrinkItem
import net.omori_sunny.create_waterparked.content.park.*
import net.minecraft.world.entity.EquipmentSlot
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Item
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackItem
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.minecraft.world.food.FoodProperties
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import java.util.function.Supplier
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister
import thedarkcolour.kotlinforforge.neoforge.forge.getValue

object ModItems {
    val REGISTRY: DeferredRegister.Items = DeferredRegister.createItems(CreateWaterparked.ID)

    val WATERSLIDE_TRACK: WaterslideTrackItem by REGISTRY.registerItem(
        "waterslide_track",
        ::WaterslideTrackItem,
        Item.Properties().stacksTo(64)
    )

    val INCOMPLETE_WATERSLIDE_TRACK: Item by REGISTRY.registerItem(
        "incomplete_waterslide_track",
        ::Item,
        Item.Properties()
    )

    val WATERSLIDE_ANCHOR: BlockItem by REGISTRY.registerSimpleBlockItem(
        "waterslide_anchor",
        Supplier { ModBlocks.WATERSLIDE_ANCHOR },
        Item.Properties().stacksTo(64)
    )

    val ROLLER_CONVEYOR: BlockItem by REGISTRY.registerSimpleBlockItem(
        "roller_conveyor",
        Supplier { ModBlocks.ROLLER_CONVEYOR },
        Item.Properties().stacksTo(64)
    )

    val INFLATABLE_BOAT_1X2: InflatableBoat1x2Item by REGISTRY.registerItem(
        "inflatable_boat_1x2",
        ::InflatableBoat1x2Item,
        Item.Properties().stacksTo(64)
    )

    val INFLATABLE_BOAT_2X2: InflatableBoat2x2Item by REGISTRY.registerItem(
        "inflatable_boat_2x2",
        ::InflatableBoat2x2Item,
        Item.Properties().stacksTo(64)
    )

    val BRASS_WATER_BLASTER by REGISTRY.registerItem("brass_water_blaster", ::WaterBlasterItem, Item.Properties().stacksTo(1))
    val STRIPED_SWIM_RING by REGISTRY.registerItem("striped_swim_ring", { ParkWearable(it, EquipmentSlot.CHEST) }, Item.Properties().stacksTo(1))
    val FOAM_NOODLE by REGISTRY.registerItem("foam_noodle", ::FoamNoodleItem, Item.Properties().stacksTo(1))
    val BEACH_BALL by REGISTRY.registerItem("beach_ball", ::BeachBallItem, Item.Properties().stacksTo(16))
    val LIFEGUARD_WHISTLE by REGISTRY.registerItem("lifeguard_whistle", ::WhistleItem, Item.Properties().stacksTo(1))
    val SNORKEL_GOGGLES by REGISTRY.registerItem("snorkel_goggles", { ParkWearable(it, EquipmentSlot.HEAD) }, Item.Properties().stacksTo(1))
    val SUN_PARASOL by REGISTRY.registerItem("sun_parasol", ::ParasolItem, Item.Properties().stacksTo(1))
    val WATER_BALLOON by REGISTRY.registerItem("water_balloon", ::WaterBalloonItem, Item.Properties().stacksTo(16))
    val MELON_ICE_POP by REGISTRY.registerItem("melon_ice_pop", ::MelonIcePopItem, Item.Properties().stacksTo(16).food(
        FoodProperties.Builder().nutrition(3).saturationModifier(.3f).alwaysEdible().build()
    ))

    val parkGear: List<Item> by lazy { listOf(BRASS_WATER_BLASTER, STRIPED_SWIM_RING, FOAM_NOODLE, BEACH_BALL,
        LIFEGUARD_WHISTLE, SNORKEL_GOGGLES, SUN_PARASOL, WATER_BALLOON, MELON_ICE_POP) }

    val COKE_TUBE_DRINK: CokeTubeDrinkItem by REGISTRY.registerItem(
        "coke_tube_drink",
        ::CokeTubeDrinkItem,
        Item.Properties().stacksTo(16).food(
            FoodProperties.Builder().nutrition(6).saturationModifier(0.2f).build()
        )
    )

    val SLIDE_SKETCH by REGISTRY.registerItem(
        "slide_sketch",
        { props -> net.omori_sunny.create_waterparked.content.sketch.SlideSketchItem(props) },
        Item.Properties().stacksTo(1)
    )

    val SLIDE_DRAFTING_TABLE: BlockItem by REGISTRY.registerSimpleBlockItem(
        "slide_drafting_table",
        Supplier { ModBlocks.SLIDE_DRAFTING_TABLE },
        Item.Properties().stacksTo(64)
    )

    val BRASS_PLIER: Item by REGISTRY.registerItem(
        "brass_plier",
        ::Item,
        Item.Properties().stacksTo(1)
    )
}
