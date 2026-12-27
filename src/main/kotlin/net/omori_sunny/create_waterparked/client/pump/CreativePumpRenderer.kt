package net.omori_sunny.create_waterparked.client.pump

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.resources.ResourceLocation
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.micro.MicroPartialModels
import net.omori_sunny.create_waterparked.client.micro.MicroWaterMesh
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.content.micro.micro
import net.omori_sunny.create_waterparked.content.pump.CreativePumpBlockEntity
import net.omori_sunny.create_waterparked.content.pump.CreativePumpRegistry
import java.util.WeakHashMap

class CreativePumpRenderer : BlockEntityRenderer<CreativePumpBlockEntity> {
    private class Rotor(var time: Double, var angle: Double = 0.0)
    private val rotors = WeakHashMap<CreativePumpBlockEntity,Rotor>()

    override fun render(be: CreativePumpBlockEntity, partial: Float, stack: PoseStack, buffers: MultiBufferSource,
                        light: Int, overlay: Int) {
        val world = be.level ?: return
        val sample = be.sampleCopy()
        val time = if (world is PonderLevel) AnimationTickHolder.getRenderTime(world).toDouble() else world.gameTime + partial.toDouble()
        val rotor = rotors.getOrPut(be) { Rotor(time) }
        val speed = when { sample.isEmpty -> 0.0; be.running -> 12.0; else -> 2.0 }
        rotor.angle = (rotor.angle+(time-rotor.time).coerceAtLeast(0.0)*speed)%360
        rotor.time = time
        stack.pushPose()
        stack.translate(.5,.5,.5); stack.mulPose(MicroPartialModels.rotation(be.facing.micro))
        stack.pushPose()
        stack.mulPose(Axis.ZP.rotationDegrees(rotor.angle.toFloat())); stack.translate(-.5,-.5,-.5)
        Minecraft.getInstance().blockRenderer.modelRenderer.renderModel(stack.last(),
            buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)),be.blockState,
            model.get(),1f,1f,1f,light,overlay)
        stack.popPose()
        if (!sample.isEmpty) {
            stack.translate(-.5,-.5,-.5); stack.scale(1f/16,1f/16,1f/16)
            MicroWaterMesh(stack.last(),ponderBuffers(world,buffers),light,overlay,-1,false,visual=ClientFluidVisualResolver.resolve(sample)).core(4.0)
        }
        stack.popPose()
    }
    companion object {
        private val model = PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/creative_pump/rotor"))
        fun register(modBus: IEventBus) {
            modBus.addListener { event: EntityRenderersEvent.RegisterRenderers ->
                event.registerBlockEntityRenderer(CreativePumpRegistry.blockEntity.get()) { CreativePumpRenderer() }
            }
        }
    }
}
