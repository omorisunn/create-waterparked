package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.content.current.BrassCurrentJetBlock
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlock
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlock
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackBlock
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerWorldShaftBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor
import net.omori_sunny.create_waterparked.content.pool.PoolArchitecture
import net.neoforged.neoforge.registries.DeferredRegister
import thedarkcolour.kotlinforforge.neoforge.forge.getValue

object ModBlocks {
    val REGISTRY: DeferredRegister.Blocks = DeferredRegister.createBlocks(CreateWaterparked.ID)

    val WATERSLIDE_TRACK: WaterslideTrackBlock by REGISTRY.register("waterslide_track_block") { ->
        WaterslideTrackBlock(
            BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(0.8f)
                .sound(SoundType.METAL)
                .noOcclusion()
                .forceSolidOn(),
            WaterslideTrackMaterials.WATERSLIDE
        )
    }

    val WATERSLIDE_ANCHOR: WaterslideAnchorBlock by REGISTRY.register("waterslide_anchor") { ->
        WaterslideAnchorBlock(WaterslideAnchorBlock.defaultProperties())
    }

    val SLIDE_DRAFTING_TABLE: net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlock by
        REGISTRY.register("slide_drafting_table") { ->
            net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlock(
                net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlock.defaultProperties()
            )
        }

    val WATERSLIDE_RIVET: net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlock by
    REGISTRY.register("waterslide_rivet") { ->
        net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlock(
            dev.silvergold.simulatedcoasters.rivet.RivetBlock.defaultProperties()
        )
    }

    val ROLLER_CONVEYOR: RollerConveyorBlock by REGISTRY.register("roller_conveyor") { ->
        RollerConveyorBlock(RollerConveyorBlock.defaultProperties())
    }

    val ROLLER_HINGE_SHAFT: RollerWorldShaftBlock by REGISTRY.register("roller_hinge_shaft") { ->
        RollerWorldShaftBlock(RollerWorldShaftBlock.defaultProperties())
    }

    internal val PARASOL_PART = PoolArchitecture.registerParasolPart(REGISTRY)
    internal val BRASS_PARASOL_STAND = PoolArchitecture.registerParasolStand(REGISTRY)
    internal val BRASS_DIRECTORY_BOARD = PoolArchitecture.registerDirectory(REGISTRY)
    internal val BRASS_SCOREBOARD = PoolArchitecture.registerScoreboard(REGISTRY)
    internal val BRASS_RINSE_SHOWER = PoolArchitecture.registerRinseShower(REGISTRY)
    internal val BRASS_ICE_SHAVER = REGISTRY.registerBlock("brass_ice_shaver", ::BrassIceShaverBlock,
        BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2f, 6f).sound(SoundType.COPPER)
            .requiresCorrectToolForDrops().noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK))
    internal val BRASS_CURRENT_JET = REGISTRY.registerBlock("brass_current_jet", ::BrassCurrentJetBlock,
        BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2f, 6f).sound(SoundType.COPPER)
            .requiresCorrectToolForDrops().noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK))
    internal val BRASS_RIVER_SPRINT_TARGET = REGISTRY.registerBlock("brass_river_sprint_target", ::BrassRiverSprintTargetBlock,
        BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2f, 6f).sound(SoundType.COPPER)
            .requiresCorrectToolForDrops().noOcclusion().lightLevel(BrassRiverSprintTargetBlock::light)
            .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK))
    internal val BRASS_RAFT_DOCK = REGISTRY.registerBlock("brass_raft_dock", ::BrassRaftDockBlock,
        BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(2f, 6f).sound(SoundType.COPPER)
            .requiresCorrectToolForDrops().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK))
    internal val QUEUE_POSTS = PoolArchitecture.registerQueuePosts(REGISTRY)
    internal val poolArchitecture = PoolArchitecture.register(REGISTRY, QUEUE_POSTS.values) +
        listOf(BRASS_PARASOL_STAND, BRASS_DIRECTORY_BOARD, BRASS_SCOREBOARD, BRASS_RINSE_SHOWER, BRASS_ICE_SHAVER, BRASS_CURRENT_JET, BRASS_RAFT_DOCK,
            BRASS_RIVER_SPRINT_TARGET)
}
