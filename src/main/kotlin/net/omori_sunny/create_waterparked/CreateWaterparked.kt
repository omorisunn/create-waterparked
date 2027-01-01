package net.omori_sunny.create_waterparked

import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlockEntity
import com.simibubi.create.api.stress.BlockStressValues
import net.omori_sunny.create_waterparked.client.CreateWaterparkedClient
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.server.ServerLifecycleHooks
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollSlideCompat
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.logistics.SlideLogistics
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillPipe
import net.omori_sunny.create_waterparked.game.ServerLevelResources
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoServer
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.network.flow.FlowNetwork
import net.omori_sunny.create_waterparked.network.flow.FlowWire
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModDisplaySources
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.registry.ModMenus
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import net.omori_sunny.create_waterparked.content.registry.ModSounds
import net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration
import net.omori_sunny.create_waterparked.content.registry.LegacyPoolBlocks
import net.omori_sunny.create_waterparked.content.raft.ModRecipeSerializers
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.pool.BrassParasolStandBlockEntity
import net.omori_sunny.create_waterparked.content.pool.HoopContacts
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorInteraction
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportInteraction
import net.omori_sunny.create_waterparked.datagen.CreateWaterparkedDataGen
import net.omori_sunny.create_waterparked.game.command.WaterparkedCommands
import net.omori_sunny.create_waterparked.game.contraption.WaterslideContraptionIntegration
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.network.ModPayloads
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent
import net.neoforged.fml.event.lifecycle.FMLDedicatedServerSetupEvent
import net.neoforged.neoforge.common.NeoForge
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import thedarkcolour.kotlinforforge.neoforge.forge.MOD_BUS
import thedarkcolour.kotlinforforge.neoforge.forge.runForDist

@Mod(CreateWaterparked.ID)
@EventBusSubscriber(bus = EventBusSubscriber.Bus.MOD)
object CreateWaterparked {
    const val ID = "create_waterparked"

    val LOGGER: Logger = LogManager.getLogger(ID)
    private var flowFxHandle: AutoCloseable? = null

    init {
        LegacyPoolBlocks.registerAliases()
        NeoForge.EVENT_BUS.addListener(LegacyPoolBlocks::onChunkRead)
        ModBlocks.REGISTRY.register(MOD_BUS)
        ModBlockEntities.REGISTRY.register(MOD_BUS)
        ModItems.REGISTRY.register(MOD_BUS)
        CurrentFlow.REGISTRY.register(MOD_BUS)
        MicroRegistry.register(MOD_BUS)
        net.omori_sunny.create_waterparked.content.pump.CreativePumpRegistry.register(MOD_BUS)
        net.omori_sunny.create_waterparked.content.parkwork.ParkworkRegistry.register(MOD_BUS, NeoForge.EVENT_BUS)
        ParkSplash.microWaterOfferHook = MicroWaterWorld::offerExternalSplash
        ModDisplaySources.REGISTRY.register(MOD_BUS)
        net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments.init()
        SlideLogistics.register(MOD_BUS)
        ModEntityTypes.REGISTRY.register(MOD_BUS)
        ModRecipeSerializers.REGISTRY.register(MOD_BUS)
        ModDataComponents.REGISTRY.register(MOD_BUS)
        HoopContacts.REGISTRY.register(MOD_BUS)
        ModMenus.REGISTRY.register(MOD_BUS)
        ModSounds.REGISTRY.register(MOD_BUS)
        ModParticles.REGISTRY.register(MOD_BUS)
        MOD_BUS.addListener(CoasterCreativeTabIntegration::onBuildCreativeModeTabContents)
        MOD_BUS.addListener<net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent> { event ->
            event.put(ModEntityTypes.INFLATABLE_BOAT_1X2, InflatableBoat1x2Entity.createAttributes().build())
            event.put(ModEntityTypes.INFLATABLE_BOAT_2X2, InflatableBoat1x2Entity.createAttributes().build())
        }

        MOD_BUS.addListener(ModPayloads::register)
        MOD_BUS.addListener(CreateWaterparkedDataGen::gatherData)

        NeoForge.EVENT_BUS.addListener(PlayerSlideController::onServerTick)
        NeoForge.EVENT_BUS.addListener(ServerLevelResources::onUnload)
        NeoForge.EVENT_BUS.addListener(CurrentFlow::onTick)
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.tick.LevelTickEvent.Post> { event ->
            (event.level as? net.minecraft.server.level.ServerLevel)?.let(
                net.omori_sunny.create_waterparked.content.parkwork.SpillwayRows::tick
            )
        }
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.content.park.ParkGearEvents::tick)
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.content.park.ParkGearEvents::attack)
        NeoForge.EVENT_BUS.addListener(
            net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager::onServerTick
        )
        NeoForge.EVENT_BUS.addListener<net.neoforged.neoforge.event.tick.ServerTickEvent.Pre> { event ->
            RagdollSlideCompat.refresh(event.server)
        }
        NeoForge.EVENT_BUS.addListener<ServerStartingEvent> { event ->
            flowFxHandle = FlowNetwork.installFx()
            SlideCargoServer.start(event.server, ServerWaterSimulation::epochFor, ServerWaterSimulation::arcAt)
            RagdollSlideCompat.start(event.server)
        }
        NeoForge.EVENT_BUS.addListener<ServerStoppingEvent> { event ->
            RagdollSlideCompat.stop(event.server)
        }
        NeoForge.EVENT_BUS.addListener<ServerStoppedEvent> { event ->
            RagdollSlideCompat.stop(event.server)
            PlayerSlideController.clear()
            SlideCargoServer.stop()
            SlideAttachmentManager.clear()
            try {
                flowFxHandle?.close()
            } finally {
                flowFxHandle = null
                FlowWire.releaseScratch()
                ServerWaterSimulation.clear()
            }
        }
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.content.roller.RollerDeckGuard::onBreak)
        net.omori_sunny.create_waterparked.content.roller.RollerLegacyAdoption.register()
        NeoForge.EVENT_BUS.addListener(WaterslideSupportInteraction::onPlayerLoggedOut)
        NeoForge.EVENT_BUS.addListener(
            EventPriority.HIGHEST,
            WaterslideAnchorInteraction::onRightClickBlock
        )
        MOD_BUS.addListener(WaterslideAnchorBlockEntity::registerCapabilities)
        MOD_BUS.addListener(BrassRinseShowerBlockEntity::registerCapabilities)
        MOD_BUS.addListener(RefillPipe::register)
        MOD_BUS.addListener(BrassIceShaverBlockEntity::registerCapabilities)
        MOD_BUS.addListener(BrassRaftDockBlockEntity::registerCapabilities)
        MOD_BUS.addListener(
            net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity::registerItemCapability
        )
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerLoggedOutEvent> { event ->
            (event.entity as? ServerPlayer)?.let(RagdollSlideCompat::forget)
            PlayerSlideController.onPlayerLoggedOut(event)
        }
        NeoForge.EVENT_BUS.addListener(PlayerSlideController::onPlayerLoggedIn)
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerChangedDimensionEvent> { event ->
            (event.entity as? ServerPlayer)?.let(RagdollSlideCompat::forget)
            resendWater(event)
        }
        NeoForge.EVENT_BUS.addListener<LivingDeathEvent>(EventPriority.LOWEST) { event ->
            (event.entity as? ServerPlayer)?.let(RagdollSlideCompat::forget)
        }
        NeoForge.EVENT_BUS.addListener<PlayerEvent.PlayerRespawnEvent> { resendWater(it) }

        ModConfig.register()

        runForDist(
            clientTarget = {
                ModClientConfig.register()
                CreateWaterparkedClient.registerClientEvents()
                "client"
            },
            serverTarget = {
                MOD_BUS.addListener(::onServerSetup)
                "server"
            }
        )
    }

    private fun resendWater(event: PlayerEvent) {
        val player = event.entity as? ServerPlayer ?: return
        ServerWaterSimulation.resendTo(player.serverLevel(), player)
    }

    private fun onServerSetup(event: FMLDedicatedServerSetupEvent) {
        LOGGER.info("Server starting...")
    }

    @SubscribeEvent
    fun onCommonSetup(event: FMLCommonSetupEvent) {
        LOGGER.info("Create Waterparked loaded.")
        registerStressValues()
        ModDisplaySources.bindToBlocks()
        BrassParasolStandBlockEntity.registerSchematicProcessor()
        BrassRinseShowerBlockEntity.registerSchematicProcessor()
        RefillPipe.schematicProcessors()
        BrassIceShaverBlockEntity.registerSchematicProcessor()
        BrassRaftDockBlockEntity.registerSchematicProcessor()
        WaterslideContraptionIntegration.register()
        WaterparkedCommands.register()
    }

    private fun registerStressValues() {
        for (type in SlideAttachmentTypes.all()) {
            if (type.stressImpact <= 0.0 && type.stressImpactSupplier == null) continue
            val block = type.block.get()
            BlockStressValues.IMPACTS.register(
                block,
                java.util.function.DoubleSupplier {
                    type.stressImpactSupplier?.invoke() ?: type.stressImpact
                }
            )
            LOGGER.debug("Stress impact {} x RPM for {}", type.stressImpact, type.id)
        }
        BlockStressValues.IMPACTS.register(
            ModBlocks.BRASS_ICE_SHAVER.get(),
            java.util.function.DoubleSupplier { ModConfig.iceShaverStressImpact() }
        )
        BlockStressValues.IMPACTS.register(
            ModBlocks.BRASS_CURRENT_JET.get(),
            java.util.function.DoubleSupplier { ModConfig.currentJetStressImpact() }
        )
        BlockStressValues.IMPACTS.register(
            ModBlocks.ROLLER_CONVEYOR,
            java.util.function.DoubleSupplier { ModConfig.rollerConveyorStressImpact() }
        )
    }

    @SubscribeEvent
    fun onConfigLoaded(event: ModConfigEvent.Loading) {
        if (event.config.spec !== ModConfig.SERVER_SPEC) return
        val dedicated = net.neoforged.fml.loading.FMLEnvironment.dist ==
            net.neoforged.api.distmarker.Dist.DEDICATED_SERVER
        if (!ModConfig.subLevelSlideRiding()) {
            if (dedicated) {
                LOGGER.info(
                    "[Waterparked] Sub-level slide riding is DISABLED: dedicated servers default to off for performance. " +
                        "Set slide.subLevelSlideRiding = true in create_waterparked-server.toml to enable it."
                )
            } else {
                LOGGER.info("[Waterparked] Sub-level slide riding is disabled via config.")
            }
        } else {
            LOGGER.info("[Waterparked] Sub-level slide riding is enabled.")
        }
        ServerLifecycleHooks.getCurrentServer()?.let { server ->
            server.execute { RagdollSlideCompat.reload(server) }
        }
    }

    @SubscribeEvent
    fun onConfigReloading(event: ModConfigEvent.Reloading) {
        if (event.config.spec !== ModConfig.SERVER_SPEC) return
        ServerLifecycleHooks.getCurrentServer()?.let { server ->
            server.execute { RagdollSlideCompat.reload(server) }
        }
    }
}
