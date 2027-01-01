package net.omori_sunny.create_waterparked.client.park

import com.mojang.blaze3d.vertex.PoseStack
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
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.Pose
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.material.FogType
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.ViewportEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.RescueRingEntity
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import org.joml.Quaternionf
import kotlin.math.abs

object ParkClient {
    fun registerProperties() {
        ItemProperties.register(ModItems.BRASS_STOPWATCH, ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "running")) { stack, _, _, _ ->
            if (stack.get(ModDataComponents.STOPWATCH_TIME)?.running == true) 1f else 0f
        }
        ItemProperties.register(ModItems.BRASS_WATER_BLASTER,
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "water_level")) { stack, _, _, _ ->
            WaterBlasterItem.fillRatio(stack)
        }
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
        event.registerEntityRenderer(ModEntityTypes.BEACH_BALL) { ctx -> ParkItemRenderer<BeachBallEntity>(ctx, "beach_ball", .75f) { it.ballStack } }
        event.registerEntityRenderer(ModEntityTypes.RESCUE_RING) { ctx -> ParkItemRenderer<RescueRingEntity>(ctx, "rescue_ring", .85f) { it.item } }
        event.registerEntityRenderer(ModEntityTypes.WATER_BALLOON) { ctx -> ParkItemRenderer<WaterBalloonEntity>(ctx, "water_balloon", 1f / 3f) { it.item } }
    }
}

private fun draw(stack: ItemStack, entity: Entity, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
    Minecraft.getInstance().itemRenderer.renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.id)
}

internal const val SWIM_RING_SCALE = 1.2f

/** Model pixels below the shoulders. Lower the ring clear of swinging wrists on foot.
 * The vanilla crouch bends the body by half a radian. Use the model's existing blends
 * to tuck the ring back up for swimming and keep it clear of seats and raft tubes. */
internal fun swimRingCenter(pose: Pose, passenger: Boolean, bodyPitch: Float, swim: Float): Float {
    if (passenger || (pose != Pose.STANDING && pose != Pose.CROUCHING && pose != Pose.SWIMMING)) return 10f
    val tuck = maxOf(abs(bodyPitch) * 2f, swim).coerceIn(0f, 1f)
    return 14f - 4f * tuck
}

private class RingLayer(parent: PlayerRenderer) : RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(parent) {
    override fun render(pose: PoseStack, buffers: MultiBufferSource, light: Int, player: AbstractClientPlayer, swing: Float,
                        amount: Float, pt: Float, age: Float, yaw: Float, pitch: Float) {
        val stack = player.getItemBySlot(EquipmentSlot.CHEST)
        val mc = Minecraft.getInstance()
        if (!stack.`is`(ModItems.STRIPED_SWIM_RING) || player.isInvisible || (player === mc.cameraEntity && mc.options.cameraType.isFirstPerson)) return
        val body = parentModel.body
        val center = swimRingCenter(player.pose, player.isPassenger, body.xRot, parentModel.swimAmount)
        pose.pushPose()
        body.translateAndRotate(pose)
        pose.translate(0f, center / 16f, 0f)
        pose.scale(SWIM_RING_SCALE, -SWIM_RING_SCALE, -SWIM_RING_SCALE)
        draw(stack, player, pose, buffers, light)
        pose.popPose()
    }
}

/** The tied end trails the throw. The 12-pixel bulb is centred two pixels below the model origin. */
internal fun aimBalloon(pose: PoseStack, turn: Quaternionf, size: Float, yaw: Float, pitch: Float) {
    pose.mulPose(turn.rotationY(yaw * Mth.DEG_TO_RAD).rotateX((-90f - pitch) * Mth.DEG_TO_RAD))
    pose.translate(0f, size * (2f / 16f), 0f)
}

private class ParkItemRenderer<T : Entity>(context: EntityRendererProvider.Context, name: String, val size: Float, val item: (T) -> ItemStack) : EntityRenderer<T>(context) {
    private val turn = Quaternionf()
    private val texture = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/$name.png")
    override fun getTextureLocation(entity: T) = texture
    override fun render(entity: T, yaw: Float, pt: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        pose.pushPose()
        pose.translate(0f, entity.bbHeight / 2f, 0f)
        if (entity is RescueRingEntity && !RescueReelClient.renderLine(entity, pt, pose, buffers, light)) {
            pose.popPose()
            return
        }
        when (entity) {
            is RescueRingEntity -> if (entity.held) {
                pose.scale(.7f, .7f, .7f)
            } else pose.mulPose(turn.rotationY((entity.tickCount + pt) * 15f * Mth.DEG_TO_RAD))
            is BeachBallEntity -> entity.roll?.let { pose.mulPose(it.sample(pt)) }
            is WaterBalloonEntity -> aimBalloon(pose, turn, size,
                Mth.rotLerp(pt, entity.yRotO, entity.yRot), Mth.rotLerp(pt, entity.xRotO, entity.xRot))
        }
        pose.scale(size, size, size)
        draw(item(entity), entity, pose, buffers, light)
        pose.popPose()
    }
}
