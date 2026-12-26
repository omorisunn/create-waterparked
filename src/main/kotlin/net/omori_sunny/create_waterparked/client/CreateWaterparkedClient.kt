package net.omori_sunny.create_waterparked.client

import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.compat.itrp.IterationRPPatcher
import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorVisual
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideDyeOutline
import net.omori_sunny.create_waterparked.client.editor.WaterslideSupportOutline
import net.omori_sunny.create_waterparked.client.editor.WaterslideEditorRenderTypes
import net.omori_sunny.create_waterparked.client.editor.WaterslideSectorEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideSupportEdit
import net.omori_sunny.create_waterparked.client.editor.WaterslideGhostPlacement
import net.omori_sunny.create_waterparked.client.editor.WaterparkedToolArbiter
import net.omori_sunny.create_waterparked.client.editor.SlideEditState
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
import net.omori_sunny.create_waterparked.client.editor.WaterslidePlacementPreview
import net.omori_sunny.create_waterparked.client.editor.WaterslideClipboardPaste
import net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit
import net.omori_sunny.create_waterparked.client.editor.SlideAttachmentPlacement
import net.omori_sunny.create_waterparked.client.editor.SlideAttachmentPlacementLine
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer
import net.omori_sunny.create_waterparked.client.cargo.SlideCargoClient
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.editor.WaterslideHotbarSync
import net.omori_sunny.create_waterparked.client.particle.WaterslideSplashParticle
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxController
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxInputs
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortEditor
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortProvider
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideFluidSpec
import net.omori_sunny.create_waterparked.ponder.WaterslidePonderRestore
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.omori_sunny.create_waterparked.client.placement.RollerConveyorPlacementHelper
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostRenderer
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.network.WaterslideDebugRequestPayload
import net.omori_sunny.create_waterparked.ponder.WaterslidePonderPlugin
import net.createmod.ponder.foundation.PonderIndex
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.resources.ResourceLocation
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.bus.api.EventPriority
import net.neoforged.fml.ModLoadingContext
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent
import net.omori_sunny.create_waterparked.client.park.ParkClient
import net.omori_sunny.create_waterparked.client.micro.MicroClientBridge
import net.omori_sunny.create_waterparked.client.micro.MicroWaterparkRenderer
import net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient
import net.omori_sunny.create_waterparked.client.parkwork.WaterRibbons
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.createmod.catnip.config.ui.BaseConfigScreen
import net.neoforged.neoforge.client.gui.IConfigScreenFactory
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.network.PacketDistributor
import thedarkcolour.kotlinforforge.neoforge.forge.MOD_BUS

@OnlyIn(Dist.CLIENT)
object CreateWaterparkedClient {

    private var realLevel: ClientLevel? = null
    private var slideFxHandle: AutoCloseable? = null
    private val slideFxInputs = object : SlideFxInputs {
        override fun epoch() = WaterFlowSimulation.currentEpoch()
        override fun edges(visit: (SlideEdgeKey) -> Unit) = WaterFlowSimulation.forEachVisibleEdge(visit)
        override fun position(space: FlowSpaceKey, point: Vec3) = WaterFlowSimulation.toWorldPosition(space, point)
        override fun direction(space: FlowSpaceKey, vector: Vec3) = WaterFlowSimulation.toWorldDirection(space, vector)
        override fun carrierVelocity(space: FlowSpaceKey, point: Vec3) = WaterFlowSimulation.carrierVelocity(space, point)
        override fun visual(spec: SlideFluidSpec) = ClientFluidVisualResolver.resolve(spec)
        override fun cargo(visit: (Long, SlideEdgeKey, Double) -> Unit) = SlideCargoClient.forEachVisible(visit)
    }

    fun registerClientEvents() {
        MicroClientBridge.initModBus(MOD_BUS)
        net.omori_sunny.create_waterparked.client.pump.CreativePumpRenderer.register(MOD_BUS)
        net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient.register(MOD_BUS, NeoForge.EVENT_BUS)
        MOD_BUS.addListener(net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient::onRegisterAdditionalModels)
        MOD_BUS.addListener(net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient::onModifyBakingResult)
        MicroClientBridge.initGameBus(NeoForge.EVENT_BUS)
        Thread { IterationRPPatcher.runIfNeeded() }.apply {
            isDaemon = true
            name = "Waterparked-IterationRPPatcher"
            start()
        }
        MOD_BUS.addListener(::onClientSetup)
        MOD_BUS.addListener(::onRegisterRenderers)
        MOD_BUS.addListener(ParkClient::layers)
        NeoForge.EVENT_BUS.addListener(ParkClient::fog)
        MOD_BUS.addListener(::onRegisterMenuScreens)
        MOD_BUS.addListener(::onRegisterParticleProviders)
        MOD_BUS.addListener(PortProvider::registerModels)
        MOD_BUS.addListener<RegisterClientReloadListenersEvent> {
            it.registerReloadListener(ResourceManagerReloadListener { refreshResources() })
        }
        MOD_BUS.addListener<ModConfigEvent.Loading> {
            if (it.config.spec === ModClientConfig.SPEC) {
                net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration.invalidateVisibility()
            }
        }
        MOD_BUS.addListener<ModConfigEvent.Reloading> {
            if (it.config.spec === ModClientConfig.SPEC) {
                net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration.invalidateVisibility()
                Minecraft.getInstance().execute(::refreshResources)
            }
        }
        MOD_BUS.addListener(::onItemColors)
        MOD_BUS.addListener(::onRegisterClientExtensions)
        MOD_BUS.addListener(::onRegisterTooltipComponentFactory)
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, WaterparkedToolArbiter::onInput)
        NeoForge.EVENT_BUS.addListener(WaterparkedToolArbiter::onMouse)
        NeoForge.EVENT_BUS.addListener(WaterparkedToolArbiter::onKey)
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Pre> { WaterparkedToolArbiter.tick() }
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.client.editor.pliers.PliersRadialOverlay::onClientTick)
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.client.editor.pliers.PliersRadialOverlay::onGuiRender)
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.client.editor.pliers.PliersRadialOverlay::onMouseScroll)
        NeoForge.EVENT_BUS.addListener(net.omori_sunny.create_waterparked.client.editor.pliers.PliersRadialOverlay::onKey)
        NeoForge.EVENT_BUS.addListener(SlideAttachmentPlacement::onClientTick)
        NeoForge.EVENT_BUS.addListener(SlideAttachmentPlacementLine::onClientTick)
        NeoForge.EVENT_BUS.addListener(SlideAttachmentEdit::onClientTick)
        NeoForge.EVENT_BUS.addListener(WaterslidePlacementPreview::onClientTick)
        NeoForge.EVENT_BUS.addListener(WaterslideHotbarSync::onClientTick)
        NeoForge.EVENT_BUS.addListener(WaterslideSectorEdit::onClientTick)
        NeoForge.EVENT_BUS.addListener(WaterslideGhostPlacement::onClientTick)
        NeoForge.EVENT_BUS.addListener(WaterslideClipboardPaste::onClientTick)
        NeoForge.EVENT_BUS.addListener(::onClientTick)
        NeoForge.EVENT_BUS.addListener(SlideClientSession::onClientTickPre)
        NeoForge.EVENT_BUS.addListener(SlideClientSession::onClientTickPost)
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, BoatRideClient::frame)
        NeoForge.EVENT_BUS.addListener(SlideCameraHandler::onComputeCameraAngles)
        NeoForge.EVENT_BUS.addListener(SlideCameraHandler::onComputeFov)
        NeoForge.EVENT_BUS.addListener(::onRenderLevelStage)
        NeoForge.EVENT_BUS.addListener<RenderFrameEvent.Pre> { SlideFxController.frame() }
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingIn> { bindWorld(Minecraft.getInstance()) }
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.Clone> {
            WaterparkedToolArbiter.clear()
            val mc = Minecraft.getInstance()
            if (it.newPlayer.level() === mc.level) bindWorld(mc)
        }
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { releaseWorld() }
        NeoForge.EVENT_BUS.addListener<ScreenEvent.Closing> {
            if (it.screen is net.createmod.ponder.foundation.ui.PonderUI) releaseScenes()
        }
        NeoForge.EVENT_BUS.addListener(::onRenderGuiLayerPost)
        NeoForge.EVENT_BUS.addListener(GrabBarHoldClient::onClientTickPost)
        NeoForge.EVENT_BUS.addListener(::onClientLevelUnload)
        NeoForge.EVENT_BUS.addListener(::onLeftClickBlock)

        @Suppress("DEPRECATION")
        ModLoadingContext.get().getActiveContainer().registerExtensionPoint(
            IConfigScreenFactory::class.java,
            IConfigScreenFactory { _, screen -> BaseConfigScreen(screen, CreateWaterparked.ID) }
        )
    }

    private fun onClientSetup(event: FMLClientSetupEvent) {
        net.omori_sunny.create_waterparked.client.flywheel.ModPartialModels.ROLLER
        net.omori_sunny.create_waterparked.client.flywheel.ModPartialModels.ROLLER_SHAFT
        IterationRPPatcher.runIfNeeded()
        net.minecraft.client.renderer.item.ItemProperties.register(
            net.omori_sunny.create_waterparked.content.registry.ModItems.SLIDE_SKETCH,
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "edited"),
            { stack, _, _, _ ->
                if (net.omori_sunny.create_waterparked.game.SlideSketchData.of(stack) != null) 1.0f else 0.0f
            }
        )
        net.omori_sunny.create_waterparked.client.item.WaterslideItemTooltips.register()
        event.enqueueWork {
            ParkClient.registerProperties()
            BaseConfigScreen.setDefaultActionFor(CreateWaterparked.ID) { base ->
                base.withSpecs(ModClientConfig.SPEC, ModConfig.SPEC, ModConfig.SERVER_SPEC)
            }
        }
        SlideAttachmentEditorRegistry.registerFactory(PortEditor.EDITOR_KEY, ::PortEditor)
        RollerConveyorPlacementHelper.register()
        if (net.neoforged.fml.ModList.get().isLoaded("ponder") ||
            Thread.currentThread().contextClassLoader.getResource("net/createmod/ponder/foundation/PonderIndex.class") != null
        ) {
            event.enqueueWork { PonderIndex.addPlugin(WaterslidePonderPlugin()) }
        }
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
            .registerFactory(
                net.omori_sunny.create_waterparked.content.attachment.door.DoorStopDistanceEditor.EDITOR_KEY
            ) { pos ->
                net.omori_sunny.create_waterparked.content.attachment.door.DoorStopDistanceEditor(pos)
            }
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
            .registerFactory(
                net.omori_sunny.create_waterparked.content.attachment.detector.DetectorDistanceEditor.EDITOR_KEY
            ) { pos ->
                net.omori_sunny.create_waterparked.content.attachment.detector.DetectorDistanceEditor(pos)
            }
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
            .registerFactory(
                net.omori_sunny.create_waterparked.content.attachment.accelerator
                    .AcceleratorDistanceEditor.EDITOR_KEY
            ) { pos ->
                net.omori_sunny.create_waterparked.content.attachment.accelerator
                    .AcceleratorDistanceEditor(pos)
            }
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
            .registerFactory(
                net.omori_sunny.create_waterparked.content.attachment.grab_bar
                    .GrabBarHeightEditor.EDITOR_KEY
            ) { pos ->
                net.omori_sunny.create_waterparked.content.attachment.grab_bar
                    .GrabBarHeightEditor(pos)
            }
        SimpleBlockEntityVisualizer.builder(ModBlockEntities.ROLLER_CONVEYOR_BE)
            .factory { ctx, be, pt -> RollerConveyorVisual(ctx, be, pt) }
            .neverSkipVanillaRender()
            .apply()
        SimpleBlockEntityVisualizer.builder(ModBlockEntities.WATERSLIDE_ANCHOR_BE)
            .factory { ctx, be, pt -> WaterslideTubeVisual(ctx, be, pt) }
            .neverSkipVanillaRender()
            .apply()
        for (type in net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes.all()) {
            SimpleBlockEntityVisualizer.builder(type.blockEntityType.get())
                .factory { ctx, be, pt ->
                    com.simibubi.create.content.kinetics.base.ShaftVisual(ctx, be, pt)
                }
                .neverSkipVanillaRender()
                .apply()
        }
        SimpleBlockEntityVisualizer.builder(ModBlockEntities.ROLLER_HINGE_SHAFT_BE)
            .factory { ctx, be, pt ->
                com.simibubi.create.content.kinetics.base.ShaftVisual(ctx, be, pt)
            }
            .apply()
    }

    private fun onRegisterTooltipComponentFactory(
        event: net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent
    ) {
        event.register(
            net.omori_sunny.create_waterparked.content.sketch.SlideSketchPreviewTooltip::class.java
        ) { marker ->
            net.omori_sunny.create_waterparked.client.gui.SlideSketchPreviewClientTooltip(marker)
        }
    }

    private fun onRegisterMenuScreens(event: net.neoforged.neoforge.client.event.RegisterMenuScreensEvent) {
        event.register(
            net.omori_sunny.create_waterparked.content.registry.ModMenus.SLIDE_DRAFTING_TABLE
        ) { menu, inv, title ->
            net.omori_sunny.create_waterparked.client.gui.SlideDraftingTableScreen(menu, inv, title)
        }
    }

    private fun onRegisterRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerEntityRenderer(ModEntityTypes.SLIDE_SIT) { ctx ->
            object : EntityRenderer<SlideSitEntity>(ctx) {
                override fun getTextureLocation(entity: SlideSitEntity): ResourceLocation =
                    ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/entity/slide_sit.png")
            }
        }
        event.registerBlockEntityRenderer(ModBlockEntities.ROLLER_CONVEYOR_BE) { ctx ->
            net.omori_sunny.create_waterparked.client.renderer.RollerConveyorBlockEntityRenderer(ctx)
        }
        event.registerBlockEntityRenderer(ModBlockEntities.WATERSLIDE_ANCHOR_BE) { ctx ->
            net.omori_sunny.create_waterparked.client.renderer.WaterslideTubeBlockEntityRenderer(ctx)
        }
        event.registerBlockEntityRenderer(ModBlockEntities.ROLLER_HINGE_SHAFT_BE) { ctx ->
            com.simibubi.create.content.kinetics.base.ShaftRenderer(ctx)
        }
        for (type in net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes.all()) {
            event.registerBlockEntityRenderer(type.blockEntityType.get()) { ctx ->
                net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentBlockEntityRenderer(ctx)
            }
        }
        event.registerEntityRenderer(ModEntityTypes.INFLATABLE_BOAT_1X2) { ctx ->
            net.omori_sunny.create_waterparked.client.renderer.InflatableBoat1x2Renderer(ctx)
        }
        event.registerEntityRenderer(ModEntityTypes.INFLATABLE_BOAT_2X2) { ctx ->
            net.omori_sunny.create_waterparked.client.renderer.InflatableBoat2x2Renderer(ctx)
        }
        ParkClient.renderers(event)
    }

    private fun onRegisterParticleProviders(event: RegisterParticleProvidersEvent) {
        WaterslideSplashParticle.registerProviders(event)
    }

    private fun onItemColors(event: net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item) {
        event.register({ stack, index ->
            val dye = stack.get(net.minecraft.core.component.DataComponents.DYED_COLOR)?.rgb()
            val rgb = dye ?: when (stack.item) {
                ModItems.STRIPED_SWIM_RING -> net.minecraft.world.item.DyeColor.ORANGE.textureDiffuseColor
                ModItems.BEACH_BALL -> net.minecraft.world.item.DyeColor.RED.textureDiffuseColor
                else -> -1
            }
            if (index == 0) rgb or 0xFF000000.toInt() else -1
        }, ModItems.INFLATABLE_BOAT_1X2, ModItems.INFLATABLE_BOAT_2X2, ModItems.STRIPED_SWIM_RING, ModItems.BEACH_BALL)
    }

    private fun onRegisterClientExtensions(event: net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent) {
        // both sizes render through the same BEWLR; the model is shifted so the
        // FIXED-context counter-translate inside it is identical for both
        for (item in listOf<net.minecraft.world.item.Item>(
            net.omori_sunny.create_waterparked.content.registry.ModItems.INFLATABLE_BOAT_1X2,
            net.omori_sunny.create_waterparked.content.registry.ModItems.INFLATABLE_BOAT_2X2
        )) {
            event.registerItem(
                com.simibubi.create.foundation.item.render.SimpleCustomRenderer.create(
                    item,
                    net.omori_sunny.create_waterparked.client.renderer.InflatableBoatItemRenderer()
                ),
                item
            )
        }
    }

    private var streamsPending = false

    private fun onRenderLevelStage(event: RenderLevelStageEvent) {
        val buffers = Minecraft.getInstance().renderBuffers().bufferSource()
        when (event.stage) {
            RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES ->
                {
                    SlideFxController.captureFrustum(event)
                    WaterslideCurveRenderer.renderWorldWater(event.poseStack, buffers, jetsOnly = false)
                    // Colour-only jets must blend over the pool, not under it. Keep shader packs
                    // and Fabulous on their original targets; neither uses the ordinary main pass.
                    streamsPending = !Minecraft.useShaderTransparency() && !IrisColorwheelCompat.shadersInUse()
                    if (!streamsPending) {
                        WaterslideCurveRenderer.renderWorldWater(event.poseStack, buffers, jetsOnly = true)
                        ParkworkClient.clearDeferredWater()
                        MicroWaterparkRenderer.clearDeferredWater()
                    }
                    WaterslideCurveRenderer.renderAllInEvent(event.poseStack, buffers)
                    WaterslideGhostRenderer.renderAllInEvent(event.poseStack, buffers)
                    val partial = event.partialTick.getGameTimeDeltaPartialTick(false)
                    SlideAttachmentRenderer.renderAll(event.poseStack, buffers, event.camera.position, partial)
                    SlideCargoClient.render(event.poseStack, buffers, event.camera.position, partial)
                }
            RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS,
            RenderLevelStageEvent.Stage.AFTER_PARTICLES -> if (streamsPending) {
                // Some renderers omit the tripwire stage. Consume the request at most once.
                streamsPending = false
                WaterslideCurveRenderer.renderWorldWater(event.poseStack, buffers, jetsOnly = true)
                val partial = event.partialTick.getGameTimeDeltaPartialTick(false)
                ParkworkClient.renderDeferredWater(event.poseStack, buffers, event.camera.position, partial)
                MicroWaterparkRenderer.renderDeferredWater(event.poseStack, buffers, event.camera.position, partial)
                buffers.endBatch(WaterRibbons.TRANSLUCENT_COLOR_ONLY)
            }
            RenderLevelStageEvent.Stage.AFTER_LEVEL ->
                {
                    streamsPending = false
                    ParkworkClient.clearDeferredWater()
                    MicroWaterparkRenderer.clearDeferredWater()
                    val mc = Minecraft.getInstance()
                    val camera = mc.gameRenderer.mainCamera
                    WaterslideCurveRenderer.endBatches(buffers)
                    WaterslideGhostRenderer.endBatches(buffers)
                    WaterslideDyeOutline.render(
                        mc, event.poseStack, buffers,
                        camera.position, event.modelViewMatrix
                    )
                    WaterslideSupportOutline.render(
                        mc, event.poseStack, buffers,
                        camera.position, event.modelViewMatrix
                    )
                    net.omori_sunny.create_waterparked.client.editor.controlpoint
                        .SlideControlPointEditor.renderAll(
                            mc, event.poseStack, buffers, camera.position, event.modelViewMatrix
                        )
                    net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor
                        .frameUpdate(mc)
                    net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersGizmo.render(
                        mc, event.poseStack,
                        buffers.getBuffer(WaterslideEditorRenderTypes.COLORED_QUADS),
                        camera.position, event.modelViewMatrix
                    )
                    buffers.endBatch(WaterslideEditorRenderTypes.COLORED_QUADS)
                    WaterslideEditorRenderTypes.endBoundaryHandleBillboardBatches(buffers)
                    buffers.endBatch(WaterslideEditorRenderTypes.SEE_THROUGH_LINES)
                }
            else -> {}
        }
    }

    private var lastDebugState: Boolean? = null

    private fun onRenderGuiLayerPost(event: net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Post) {
        if (event.getName() != net.neoforged.neoforge.client.gui.VanillaGuiLayers.SELECTED_ITEM_NAME) return
        val mc = Minecraft.getInstance()
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
            .renderStatusHud(mc, event.getGuiGraphics())
        GrabBarHoldClient.renderHud(event.getGuiGraphics(), mc.timer.getGameTimeDeltaPartialTick(false))
    }

    private fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        bindWorld(mc)
        if (mc.level == null) return
        WaterFlowSimulation.tick()
        WaterslideTubeVisual.tickVisibility()
        SlideAttachmentRenderer.tickCrossBlades()
        SlideFxController.tick(mc)
        net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity.tickClientDecks()
        WaterslideSupportEdit.onClientTick()
        net.omori_sunny.create_waterparked.client.editor.SubLevelEditFocus.tick(mc)
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
            .tickAll(mc)
        GrabBarHoldClient.onClientTick()
        val debug = ModClientConfig.waterSimDebug()
        if (mc.connection != null && lastDebugState != debug) {
            lastDebugState = debug
            PacketDistributor.sendToServer(WaterslideDebugRequestPayload(debug))
            if (!debug) WaterFlowSimulation.clearDebugTrajectories()
        }
    }

    private fun onLeftClickBlock(event: net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock) {
        if (event.isCanceled || !event.level.isClientSide || event.entity !== Minecraft.getInstance().player) return
        if (!net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock.isProtected(event.level, event.pos)) return
        event.useBlock = net.neoforged.neoforge.common.util.TriState.FALSE
        event.useItem = net.neoforged.neoforge.common.util.TriState.FALSE
        event.isCanceled = true
    }

    private fun releaseScenes() {
        WaterslidePonderRestore.releaseAll()
        WaterFlowSimulation.endScenes()
    }

    private fun refreshResources() {
        WaterslideTubeMesh.clearModels()
        WaterslideTubeVisual.refreshAll()
        // ClientFluidVisualResolver resolves against the current atlas; it owns no cache.
        SlideAttachmentRenderer.clear()
        releaseScenes()
        WaterparkedToolArbiter.clear()
    }

    private fun bindWorld(mc: Minecraft) {
        if (realLevel === mc.level) return
        if (realLevel != null) releaseWorld()
        realLevel = mc.level ?: return
        slideFxHandle = SlideFxController.install(slideFxInputs)
    }

    private fun onClientLevelUnload(event: LevelEvent.Unload) {
        if (event.level === realLevel) releaseWorld()
    }

    private fun releaseWorld() {
        realLevel = null
        lastDebugState = null
        slideFxHandle?.close()
        slideFxHandle = null
        net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity.forgetClientDecks()
        WaterslideCurveRenderer.clearClientAnchors()
        WaterparkedToolArbiter.clear()
        WaterslideGhostRenderer.clear()
        SlideAttachmentEditorRegistry.clear()
        SlideEditState.clear()
        SlideSableOrientation.clearAll()
        GrabBarHoldClient.clear()
        SlideClientSession.resetActive()
        SlideAttachmentClientIndex.clear()
        SlideAttachmentRenderer.clear()
        SlideCargoClient.clear()
        EntitySlideClientSessions.clear()
        WaterFlowSimulation.clear()
        ParkworkClient.clearDeferredWater()
        MicroWaterparkRenderer.clearDeferredWater()
        releaseScenes()
    }
}
