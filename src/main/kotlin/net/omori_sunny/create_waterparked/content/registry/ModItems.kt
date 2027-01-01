package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.content.dock.BoatHookItem
import net.omori_sunny.create_waterparked.content.food.SnowConeItem
import net.omori_sunny.create_waterparked.content.food.Flavour
import net.omori_sunny.create_waterparked.content.court.BeachPaddleItem
import net.omori_sunny.create_waterparked.content.food.CokeTubeDrinkItem
import net.omori_sunny.create_waterparked.content.park.*
import net.omori_sunny.create_waterparked.content.pool.FloatingLaneRopeBlock
import net.omori_sunny.create_waterparked.content.pool.FloatingLotusLanternBlock
import net.omori_sunny.create_waterparked.content.pool.WaterSurfaceItem
import net.omori_sunny.create_waterparked.content.pool.SkylightItem
import net.omori_sunny.create_waterparked.content.pool.SpringboardItem
import net.omori_sunny.create_waterparked.content.pool.SwimHoopItem
import net.minecraft.world.entity.EquipmentSlot
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Item
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackItem
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.minecraft.world.food.FoodProperties
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.DoubleHighBlockItem
import net.minecraft.world.item.Item
import java.util.function.Supplier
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
    val BEACH_PADDLE by REGISTRY.registerItem("beach_paddle", ::BeachPaddleItem, Item.Properties().stacksTo(1))
    val BEACH_BALL by REGISTRY.registerItem("beach_ball", ::BeachBallItem, Item.Properties().stacksTo(16))
    val LIFEGUARD_WHISTLE by REGISTRY.registerItem("lifeguard_whistle", ::WhistleItem, Item.Properties().stacksTo(1))
    val SNORKEL_GOGGLES by REGISTRY.registerItem("snorkel_goggles", { ParkWearable(it, EquipmentSlot.HEAD) }, Item.Properties().stacksTo(1))
    val SUN_PARASOL by REGISTRY.registerItem("sun_parasol", ::ParasolItem, Item.Properties().stacksTo(1))
    val WATER_BALLOON by REGISTRY.registerItem("water_balloon", ::WaterBalloonItem, Item.Properties().stacksTo(16))
    val MELON_ICE_POP by REGISTRY.registerItem("melon_ice_pop", ::MelonIcePopItem, Item.Properties().stacksTo(16).food(
        FoodProperties.Builder().nutrition(3).saturationModifier(.3f).alwaysEdible().build()
    ))

    val RESCUE_RING by REGISTRY.registerItem("rescue_ring", ::RescueRingItem, Item.Properties().stacksTo(1))
    private fun cone(kind: Flavour) = REGISTRY.registerItem("${kind.key}_snow_cone", { SnowConeItem(it, kind) },
        Item.Properties().stacksTo(16).food(
            FoodProperties.Builder().nutrition(4).saturationModifier(.3f).alwaysEdible().build()
        ))
    internal val BERRY_SNOW_CONE by cone(Flavour.BERRY)
    internal val GLOW_SNOW_CONE by cone(Flavour.GLOW)
    internal val MELON_SNOW_CONE by cone(Flavour.MELON)

    internal val BRASS_BOAT_HOOK by REGISTRY.registerItem("brass_boat_hook", ::BoatHookItem, Item.Properties().stacksTo(1))
    val BRASS_DEPTH_GAUGE by REGISTRY.registerItem("brass_depth_gauge", ::BrassDepthGaugeItem, Item.Properties().stacksTo(1))
    val BRASS_STOPWATCH by REGISTRY.registerItem("brass_stopwatch", ::BrassStopwatchItem, Item.Properties().stacksTo(1))

    val WATERPARK_PASS by REGISTRY.registerItem("waterpark_pass", ::Item, Item.Properties().stacksTo(1))
    internal val RACE_CARD by REGISTRY.registerItem("race_card", ::RaceCardItem, Item.Properties().stacksTo(1))

    val parkGear: List<Item> by lazy { listOf(BRASS_WATER_BLASTER, STRIPED_SWIM_RING, FOAM_NOODLE, BEACH_BALL, BEACH_PADDLE,
        LIFEGUARD_WHISTLE, SNORKEL_GOGGLES, SUN_PARASOL, WATER_BALLOON, MELON_ICE_POP, BERRY_SNOW_CONE, GLOW_SNOW_CONE,
        MELON_SNOW_CONE, RESCUE_RING, BRASS_BOAT_HOOK, BRASS_DEPTH_GAUGE, BRASS_STOPWATCH, WATERPARK_PASS, RACE_CARD) }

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

    internal val poolArchitecture = ModBlocks.poolArchitecture.map { block ->
        if (block.id.path == FloatingLaneRopeBlock.ID || block.id.path == FloatingLotusLanternBlock.ID)
            REGISTRY.register(block.id.path) { -> WaterSurfaceItem(block.get()) }
        else if (block.id.path == "brass_skylight" || block.id.path == "smoked_brass_skylight")
            REGISTRY.register(block.id.path) { -> SkylightItem(block.get()) }
        else if (block.id.path == "brass_swim_hoop")
            REGISTRY.register(block.id.path) { -> SwimHoopItem(block.get()) }
        else if (block.id.path == "brass_springboard")
            REGISTRY.register(block.id.path) { -> SpringboardItem(block.get()) }
        else if (block.id.path.endsWith("_changing_curtain"))
            REGISTRY.register(block.id.path) { -> DoubleHighBlockItem(block.get(), Item.Properties()) }
        else REGISTRY.registerSimpleBlockItem(block)
    }
}
