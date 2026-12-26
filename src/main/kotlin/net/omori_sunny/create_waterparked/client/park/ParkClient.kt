package net.omori_sunny.create_waterparked.client.park

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.player.PlayerRenderer
import net.minecraft.client.renderer.item.ItemProperties
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.material.FogType
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import org.joml.Quaternionf
import kotlin.math.atan2

object ParkClient {
    fun registerProperties() {
        ItemProperties.register(ModItems.SUN_PARASOL, ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "open")) { stack, _, living, _ ->
            if (living != null && living.isUsingItem && living.useItem === stack) 1f else 0f
        }
    }

    fun layers(event: EntityRenderersEvent.AddLayers) {
        for (skin in event.skins) event.getSkin<PlayerRenderer>(skin)?.let { it.addLayer(RingLayer(it)) }
    }

    fun fog(event: ViewportEvent.RenderFog) {
        if (event.type != FogType.WATER || event.farPlaneDistance >= 24f) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (event.camera.entity !== player || !player.getItemBySlot(EquipmentSlot.HEAD).`is`(ModItems.SNORKEL_GOGGLES) || IrisColorwheelCompat.shadersInUse()) return
        val far = minOf(24f, mc.options.effectiveRenderDistance * 16f)
        if (event.farPlaneDistance >= far) return
        event.farPlaneDistance = far
        event.isCanceled = true
    }

    fun renderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerEntityRenderer(ModEntityTypes.BEACH_BALL) { ctx -> BallRenderer<BeachBallEntity>(ctx, "beach_ball", .75f) { it.ballStack } }
        event.registerEntityRenderer(ModEntityTypes.WATER_BALLOON) { ctx -> BallRenderer<WaterBalloonEntity>(ctx, "water_balloon", 1f / 3f) { it.item } }
    }
}

private fun draw(stack: ItemStack, entity: Entity, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
    Minecraft.getInstance().itemRenderer.renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.id)
}

private class RingLayer(parent: PlayerRenderer) : RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
    override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer, swing: Float,
                        amount: Float, pt: Float, age: Float, yaw: Float, pitch: Float) {
        val stack = player.getItemBySlot(EquipmentSlot.CHEST)
        val mc = Minecraft.getInstance()
        if (!stack.`is`(ModItems.STRIPED_SWIM_RING) || player.isInvisible || (player === mc.cameraEntity && mc.options.cameraType.isFirstPerson)) return
        pose.pushPose()
        parentModel.body.translateAndRotate(pose)
        pose.translate(0f, 10f / 16f, 0f)
        pose.scale(1.2f, -1.2f, -1.2f)
        draw(stack, player, pose, buffers, light)
        pose.popPose()
    }
}

private class BallRenderer<T : Entity>(context: EntityRendererProvider.Context, name: String, val size: Float, val item: (T) -> ItemStack) : EntityRenderer<T>(context) {
    private val texture = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/$name.png")
    override fun getTextureLocation(entity: T) = texture
    override fun render(entity: T, yaw: Float, pt: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.translate(0f, entity.bbHeight / 2f, 0f)
        val v = entity.deltaMovement
        if (entity is BeachBallEntity) {
            val speed = v.horizontalDistance()
            if (speed > .001) pose.mulPose(Quaternionf().rotationAxis(((entity.tickCount + pt) * speed / .375).toFloat(), (v.z / speed).toFloat(), 0f, (-v.x / speed).toFloat()))
        } else {
            pose.mulPose(Axis.YP.rotation(atan2(v.x, v.z).toFloat()))
            pose.mulPose(Axis.XP.rotation(atan2(v.horizontalDistance(), v.y).toFloat()))
        }
        pose.scale(size, size, size)
        draw(item(entity), entity, pose, buffers, light)
        pose.popPose()
    }
}
