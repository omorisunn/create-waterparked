package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.content.current.BrassCurrentJetBlockEntity
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.river.RiverSprintBlockEntity
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardEntity
import net.omori_sunny.create_waterparked.content.pool.BrassParasolStandBlockEntity
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlockEntity
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlockEntity
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity
import net.omori_sunny.create_waterparked.content.pool.SpringboardTip
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerWorldShaftBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.minecraft.core.registries.Registries
import net.minecraft.world.level.block.entity.BlockEntityType
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import thedarkcolour.kotlinforforge.neoforge.forge.getValue

object ModBlockEntities {
    val REGISTRY: DeferredRegister<BlockEntityType<*>> =
        DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateWaterparked.ID)

    val WATERSLIDE_ANCHOR_BE: BlockEntityType<WaterslideAnchorBlockEntity> by
    REGISTRY.register("waterslide_anchor") { ->
        var resolvedType: BlockEntityType<WaterslideAnchorBlockEntity>? = null
        val type = BlockEntityType.Builder.of(
            { pos, state ->
                val pending = resolvedType
                if (pending != null) {
                    var be: WaterslideAnchorBlockEntity? = null
                    WaterslideAnchorBlockEntity.withPendingType(pending) {
                        be = WaterslideAnchorBlockEntity(pos, state)
                    }
                    be!!
                } else {
                    WaterslideAnchorBlockEntity(pos, state)
                }
            },
            ModBlocks.WATERSLIDE_ANCHOR
        ).build(null)
        resolvedType = type
        type
    }

    val WATERSLIDE_RIVET_BE: BlockEntityType<net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlockEntity> by
        REGISTRY.register("waterslide_rivet") { ->
            BlockEntityType.Builder.of(
                { pos, state ->
                    net.omori_sunny.create_waterparked.content.waterslide.WaterslideRivetBlockEntity(pos, state)
                },
                ModBlocks.WATERSLIDE_RIVET
            ).build(null)
        }

    val SLIDE_DRAFTING_TABLE_BE: BlockEntityType<net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlockEntity> by
        REGISTRY.register("slide_drafting_table") { ->
            var resolvedType: BlockEntityType<net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlockEntity>? = null
            val type = BlockEntityType.Builder.of(
                { pos, state ->
                    net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlockEntity(
                        resolvedType!!, pos, state
                    )
                },
                ModBlocks.SLIDE_DRAFTING_TABLE
            ).build(null)
            resolvedType = type
            type
        }

    val SLIDE_DRAFTING_TABLE_BE_TYPE: BlockEntityType<net.omori_sunny.create_waterparked.content.sketch.SlideDraftingTableBlockEntity> by
        lazy { SLIDE_DRAFTING_TABLE_BE }

    val ROLLER_CONVEYOR_BE: BlockEntityType<RollerConveyorBlockEntity> by
    REGISTRY.register("roller_conveyor") { ->
        var resolvedType: BlockEntityType<RollerConveyorBlockEntity>? = null
        val type = BlockEntityType.Builder.of(
            { pos, state -> RollerConveyorBlockEntity(resolvedType!!, pos, state) },
            ModBlocks.ROLLER_CONVEYOR
        ).build(null)
        resolvedType = type
        type
    }

    internal val BRASS_PARASOL_STAND_BE: BlockEntityType<BrassParasolStandBlockEntity> by
    REGISTRY.register("brass_parasol_stand") { ->
        BlockEntityType.Builder.of(::BrassParasolStandBlockEntity, ModBlocks.BRASS_PARASOL_STAND.get()).build(null)
    }

    internal val BRASS_DIRECTORY_BOARD_BE: BlockEntityType<BrassDirectoryBoardEntity> by
    REGISTRY.register("brass_directory_board") { ->
        BlockEntityType.Builder.of(::BrassDirectoryBoardEntity, ModBlocks.BRASS_DIRECTORY_BOARD.get()).build(null)
    }

    internal val SPRINGBOARD_TIP: BlockEntityType<SpringboardTip> by
    REGISTRY.register("springboard_tip") { ->
        val board = ModBlocks.poolArchitecture.single { it.id.path == "brass_springboard" }.get()
        BlockEntityType.Builder.of(::SpringboardTip, board).build(null)
    }

    internal val BRASS_SCOREBOARD_BE: BlockEntityType<BrassScoreboardBlockEntity> by
    REGISTRY.register("brass_scoreboard") { ->
        BlockEntityType.Builder.of(::BrassScoreboardBlockEntity, ModBlocks.BRASS_SCOREBOARD.get()).build(null)
    }

    internal val BRASS_RINSE_SHOWER_BE: BlockEntityType<BrassRinseShowerBlockEntity> by
    REGISTRY.register("brass_rinse_shower") { ->
        BlockEntityType.Builder.of(::BrassRinseShowerBlockEntity, ModBlocks.BRASS_RINSE_SHOWER.get()).build(null)
    }

    internal val BRASS_ICE_SHAVER_BE: BlockEntityType<BrassIceShaverBlockEntity> by
    REGISTRY.register("brass_ice_shaver") { ->
        BlockEntityType.Builder.of(::BrassIceShaverBlockEntity, ModBlocks.BRASS_ICE_SHAVER.get()).build(null)
    }

    internal val BRASS_CURRENT_JET_BE: BlockEntityType<BrassCurrentJetBlockEntity> by
    REGISTRY.register("brass_current_jet") { ->
        BlockEntityType.Builder.of(::BrassCurrentJetBlockEntity, ModBlocks.BRASS_CURRENT_JET.get()).build(null)
    }

    internal val BRASS_RIVER_SPRINT_TARGET_BE: BlockEntityType<RiverSprintBlockEntity> by
    REGISTRY.register("brass_river_sprint_target") { ->
        BlockEntityType.Builder.of(::RiverSprintBlockEntity, ModBlocks.BRASS_RIVER_SPRINT_TARGET.get()).build(null)
    }

    internal val BRASS_RAFT_DOCK_BE: BlockEntityType<BrassRaftDockBlockEntity> by
    REGISTRY.register("brass_raft_dock") { ->
        BlockEntityType.Builder.of(::BrassRaftDockBlockEntity, ModBlocks.BRASS_RAFT_DOCK.get()).build(null)
    }

    val ROLLER_HINGE_SHAFT_BE: BlockEntityType<RollerWorldShaftBlockEntity> by
    REGISTRY.register("roller_hinge_shaft") { ->
        var resolvedType: BlockEntityType<RollerWorldShaftBlockEntity>? = null
        val type = BlockEntityType.Builder.of(
            { pos, state -> RollerWorldShaftBlockEntity(resolvedType!!, pos, state) },
            ModBlocks.ROLLER_HINGE_SHAFT
        ).build(null)
        resolvedType = type
        type
    }
}
