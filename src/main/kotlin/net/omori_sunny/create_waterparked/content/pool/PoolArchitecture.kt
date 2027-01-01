package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.omori_sunny.create_waterparked.content.court.BeachNetBlock
import net.omori_sunny.create_waterparked.content.court.BeachTargetBlock
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock
import net.omori_sunny.create_waterparked.content.court.ScoreCabinetBlock
import net.omori_sunny.create_waterparked.content.gallery.BrassDuckRaceBlock
import net.omori_sunny.create_waterparked.content.gallery.BrassSplashTargetBlock
import net.omori_sunny.create_waterparked.content.gallery.BrassTideLampBlock
import net.minecraft.core.Direction
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.GlazedTerracottaBlock
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.RedstoneLampBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction
import net.neoforged.neoforge.registries.DeferredBlock
import net.neoforged.neoforge.registries.DeferredRegister

/** Registration order is also the pool section of the creative catalogue. */
internal object PoolArchitecture {
    val awningColors = listOf(DyeColor.RED, DyeColor.CYAN, DyeColor.YELLOW)
    val markings = listOf("lane_line_tiles", "lane_end_tiles", "lane_corner_tiles", "lane_arrow_tiles")

    private fun ceramic(color: DyeColor = DyeColor.WHITE) = BlockBehaviour.Properties.of()
        .mapColor(color.mapColor).strength(1.4f, 4.2f).sound(SoundType.CALCITE).requiresCorrectToolForDrops()

    private fun brass(base: BlockBehaviour.Properties = BlockBehaviour.Properties.of()) = base
        .mapColor(MapColor.GOLD).strength(2f, 6f).sound(SoundType.COPPER).requiresCorrectToolForDrops()

    fun registerParasolStand(registry: DeferredRegister.Blocks) = registry.registerBlock(
        "brass_parasol_stand", ::BrassParasolStandBlock, brass().noOcclusion().pushReaction(PushReaction.BLOCK)
    )

    fun registerParasolPart(registry: DeferredRegister.Blocks) = registry.registerBlock(
        "parasol_part", ::ParasolPartBlock, BlockBehaviour.Properties.of().mapColor(MapColor.WOOL)
            .strength(.5f).sound(SoundType.WOOL).noOcclusion().noLootTable().pushReaction(PushReaction.BLOCK)
    )

    fun registerDirectory(registry: DeferredRegister.Blocks) = registry.registerBlock(
        "brass_directory_board", ::BrassDirectoryBoardBlock,
        brass().noOcclusion().lightLevel { 8 }.pushReaction(PushReaction.BLOCK)
    )

    fun registerScoreboard(registry: DeferredRegister.Blocks) = registry.registerBlock(
        "brass_scoreboard", ::BrassScoreboardBlock, brass().noOcclusion().pushReaction(PushReaction.BLOCK)
    )

    fun registerRinseShower(registry: DeferredRegister.Blocks) = registry.registerBlock(
        "brass_rinse_shower", ::BrassRinseShowerBlock, brass().noOcclusion().pushReaction(PushReaction.BLOCK)
    )

    private fun seat(color: MapColor, sound: SoundType) = BlockBehaviour.Properties.of()
        .mapColor(color).sound(sound).strength(1.5f).noOcclusion().pushReaction(PushReaction.BLOCK)

    fun registerQueuePosts(registry: DeferredRegister.Blocks) = awningColors.associateWith { color ->
        registry.registerBlock("${color.serializedName}_queue_post", ::QueuePostBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK))
    }

    fun register(registry: DeferredRegister.Blocks,
                 queuePosts: Collection<DeferredBlock<QueuePostBlock>>) = buildList<DeferredBlock<out Block>> {
        add(registry.registerSimpleBlock("brass_pool_lamp", brass().lightLevel { 15 }))
        add(registry.registerBlock("brass_starting_block", ::BrassStartingBlock, brass()))
        add(registry.registerBlock("brass_finish_pad", ::BrassFinishPadBlock,
            brass().noCollission().lightLevel { if (it.getValue(BlockStateProperties.TRIGGERED)) 10 else 0 }))
        add(registry.registerBlock("brass_swim_hoop", ::BrassSwimHoopBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK)
                .lightLevel { if (it.getValue(BlockStateProperties.TRIGGERED)) 14 else 0 }))
        add(registry.registerBlock("brass_signal_lamp", ::RedstoneLampBlock,
            brass().lightLevel { if (it.getValue(BlockStateProperties.LIT)) 15 else 0 }))
        add(registry.registerBlock("beach_net", ::BeachNetBlock,
            BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(.8f).sound(SoundType.WOOL).noOcclusion()))
        for (color in awningColors) {
            add(registry.registerBlock("${color.serializedName}_beach_target", ::BeachTargetBlock,
                brass().lightLevel { if (it.getValue(BlockStateProperties.TRIGGERED)) 12 else 0 }))
        }
        add(registry.registerBlock("brass_rally_counter", ::BrassRallyCounterBlock, brass()))
        add(registry.registerBlock("brass_splash_target", ::BrassSplashTargetBlock,
            brass().noOcclusion().lightLevel(BrassSplashTargetBlock::power)))
        add(registry.registerBlock("brass_duck_race", ::BrassDuckRaceBlock,
            brass().noOcclusion().lightLevel { if (it.getValue(ScoreCabinetBlock.POINTS) == ScoreCabinetBlock.LIMIT) 15 else 0 }))
        add(registry.registerBlock("brass_tide_lamp", ::BrassTideLampBlock,
            brass().noOcclusion().lightLevel(BrassTideLampBlock::light)))
        add(registry.registerBlock("brass_pool_ladder", ::LadderBlock,
            brass(BlockBehaviour.Properties.ofFullCopy(Blocks.LADDER))))
        add(registry.registerBlock("brass_pool_railing", ::FenceBlock, brass().noOcclusion()))
        add(registry.registerBlock("brass_directory_post", ::BrassDirectoryPostBlock,
            brass().noOcclusion().lightLevel { 10 }))
        add(registry.registerBlock("brass_pool_sign", ::BrassPoolSignBlock,
            brass().noOcclusion().pushReaction(PushReaction.DESTROY)))
        add(registry.registerBlock(FloatingLaneRopeBlock.ID, ::FloatingLaneRopeBlock,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).sound(SoundType.WOOL)
                .strength(.4f).noCollission().pushReaction(PushReaction.DESTROY)))
        add(registry.registerBlock(FloatingLotusLanternBlock.ID, ::FloatingLotusLanternBlock,
            BlockBehaviour.Properties.of().mapColor(DyeColor.PINK.mapColor).strength(.35f).sound(SoundType.LILY_PAD)
                .noCollission().pushReaction(PushReaction.DESTROY)
                .lightLevel { it.getValue(FloatingLotusLanternBlock.BLOOM).brightness }))
        add(registry.registerBlock("glazed_pool_planter", ::GlazedPoolPlanterBlock, ceramic()))
        add(registry.registerBlock("brass_vine_trellis", ::BrassVineTrellisBlock, brass().noOcclusion()))
        add(registry.registerBlock("brass_pool_window", ::BrassPoolWindowBlock,
            brass(BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS)).sound(SoundType.GLASS)))
        add(registry.registerBlock("brass_skylight", { BrassSkylightBlock(it, smoked = false) },
            brass().noOcclusion().sound(SoundType.GLASS)))
        add(registry.registerBlock("smoked_brass_skylight", { BrassSkylightBlock(it, smoked = true) },
            brass().noOcclusion().sound(SoundType.GLASS)))
        add(registry.registerBlock("brass_ridge_light", ::BrassRidgeLightBlock, brass().noOcclusion().lightLevel { 14 }))
        add(registry.registerBlock("brass_walkway_grate", ::BrassWalkwayGrateBlock, brass().noOcclusion()))
        add(registry.registerBlock("brass_awning_post", ::BrassAwningPostBlock, brass().noOcclusion()))
        for (color in awningColors) {
            add(registry.registerBlock("${color.serializedName}_pool_awning", ::PoolAwningBlock,
                BlockBehaviour.Properties.of().mapColor(color.mapColor).strength(.6f).sound(SoundType.WOOL)
                    .noCollission().pushReaction(PushReaction.DESTROY)))
        }
        add(registry.registerBlock("brass_turnstile", ::BrassTurnstileBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK)
                .lightLevel { if (it.getValue(BlockStateProperties.OPEN)) 8 else 3 }))
        add(registry.registerBlock("brass_swing_gate", ::BrassSwingGateBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK)))
        addAll(queuePosts)
        add(registry.registerBlock("pool_pennants", ::PoolPennantsBlock,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN).strength(.3f).sound(SoundType.WOOL)
                .noCollission().pushReaction(PushReaction.DESTROY)))
        add(registry.registerBlock("slatted_pool_bench", ::PoolBenchBlock, seat(MapColor.WOOD, SoundType.WOOD)))
        add(registry.registerBlock("brass_cafe_table", ::BrassCafeTableBlock, brass().noOcclusion()))
        for (color in awningColors) {
            add(registry.register("${color.serializedName}_sun_lounger") { ->
                SunLoungerBlock(seat(color.mapColor, SoundType.WOOL), color)
            })
        }
        add(registry.registerBlock("brass_changing_partition", ::ChangingPartitionBlock, ceramic().noOcclusion()))
        add(registry.registerBlock("brass_towel_rail", ::BrassTowelRailBlock, brass().noCollission()))
        for (color in awningColors) {
            add(registry.registerBlock("${color.serializedName}_changing_curtain", ::ChangingCurtainBlock,
                BlockBehaviour.Properties.of().mapColor(color.mapColor).strength(.7f).noCollission()
                    .pushReaction(PushReaction.DESTROY)))
        }
        add(registry.registerBlock("brass_lifeguard_chair", ::BrassLifeguardChairBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK)))
        add(registry.registerBlock("brass_rescue_reel", ::BrassRescueReelBlock,
            brass().noOcclusion().pushReaction(PushReaction.BLOCK)))
        add(registry.registerBlock("brass_springboard", ::BrassSpringboardBlock, BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_CYAN).strength(1.8f, 5f).sound(SoundType.WOOD).noOcclusion()
            .pushReaction(PushReaction.BLOCK)))
        add(registry.registerBlock("brass_deck_handrail", ::BrassDeckHandrailBlock, brass().noOcclusion()))
        add(registry.registerSimpleBlock("wave_border_tiles", ceramic()))
        for (id in markings) {
            add(registry.register(id) { -> LaneTileBlock(ceramic(), id == "lane_corner_tiles") })
        }

        for (color in DyeColor.entries) {
            val prefix = "${color.serializedName}_pool_tile"
            val tiles = registry.registerSimpleBlock("${prefix}s", ceramic(color))
            add(tiles)
            add(registry.registerBlock("${prefix}_slab", ::SlabBlock, ceramic(color)))
            add(registry.register("${prefix}_stairs") { -> StairBlock(tiles.get().defaultBlockState(), ceramic(color)) })
        }
    }
}

/** Floor markings point along the builder's heading. A wrench turns them in place. */
private class LaneTileBlock(properties: Properties, private val corner: Boolean) :
    GlazedTerracottaBlock(properties), IWrenchable {
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        rotate(state, Rotation.CLOCKWISE_90)

    override fun mirror(state: BlockState, mirror: Mirror): BlockState {
        val mirrored = super.mirror(state, mirror)
        // The elbow connects the back and right edges. Reflection also swaps its handedness.
        return if (corner && mirror != Mirror.NONE) rotate(mirrored, Rotation.CLOCKWISE_90) else mirrored
    }
}
