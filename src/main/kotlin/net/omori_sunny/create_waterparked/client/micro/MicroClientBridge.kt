package net.omori_sunny.create_waterparked.client.micro

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.block.BlockModelShaper
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.createmod.catnip.placement.PlacementHelpers
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent
import net.neoforged.neoforge.event.level.LevelEvent
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.micro.MicroEdit
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity

object MicroClientBridge {
    fun initModBus(modBus: IEventBus) {
        MicroWaterparkBlockEntity.goggleSlot = { be ->
            val mc = Minecraft.getInstance()
            val hit = mc.hitResult
            if (mc.level === be.level && hit is BlockHitResult && hit.type == HitResult.Type.BLOCK)
                MicroEdit.selected(hit, be) else null
        }
        MicroPartialModels.init()
        PlacementHelpers.register(MicroSpillwayPlacementHelper)
        modBus.addListener(MicroClientSetup::bake)
        modBus.addListener(MicroClientSetup::renderers)
        modBus.addListener(MicroClientSetup::reload)
        modBus.addListener(MicroClientSetup::configChanged)
    }
    fun initGameBus(neoBus: IEventBus) {
        neoBus.addListener(MicroOutlineRenderer::highlight)
        neoBus.addListener(MicroParticles::tick)
        neoBus.addListener { event: LevelEvent.Unload -> if (event.level.isClientSide) MicroParticles.clear() }
    }
}

object MicroClientSetup {
    private var shaders = false
    private val currentMode get() = ModClientConfig.microWaterMode()
    val streamsCutout get() = currentMode == ModClientConfig.MicroWaterMode.CUTOUT ||
        currentMode == ModClientConfig.MicroWaterMode.AUTO && shaders
    val surfacesCutout get() = currentMode == ModClientConfig.MicroWaterMode.CUTOUT
    fun configChanged(event: ModConfigEvent.Reloading) {
        if (event.config.spec === ModClientConfig.SPEC) shaders = IrisColorwheelCompat.shadersInUse()
    }
    fun bake(event: ModelEvent.ModifyBakingResult) {
        MicroWaterparkBakedModel.invalidate()
        for (state in MicroRegistry.block.get().stateDefinition.possibleStates) {
            val id = BlockModelShaper.stateToModelLocation(state)
            event.models.computeIfPresent(id) { _,model -> if (model is MicroWaterparkBakedModel) model else MicroWaterparkBakedModel(model) }
        }
    }
    fun renderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(MicroRegistry.blockEntity.get()) { MicroWaterparkRenderer() }
    }
    fun reload(event: RegisterClientReloadListenersEvent) {
        event.registerReloadListener(ResourceManagerReloadListener {
            MicroWaterparkBakedModel.invalidate(); MicroParticles.clear()
            shaders = IrisColorwheelCompat.shadersInUse()
        })
    }
}
