package net.omori_sunny.create_waterparked.client.renderer

import com.mojang.blaze3d.vertex.PoseStack
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.BoatRideClient
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftPose

class InflatableBoat1x2Renderer(ctx: EntityRendererProvider.Context) :
    RaftRenderer<InflatableBoat1x2Entity>(ctx, "inflatable_boat_1x2")

abstract class RaftRenderer<T : InflatableBoat1x2Entity>(ctx: EntityRendererProvider.Context, name: String) : EntityRenderer<T>(ctx) {
    private val texture = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/$name.png")
    init { shadowRadius = if (name == "inflatable_boat_2x2") .9f else .5f }
    override fun getTextureLocation(entity: T) = texture

    override fun render(entity: T, entityYaw: Float, partialTick: Float, poseStack: PoseStack, buffers: MultiBufferSource, packedLight: Int) {
        poseStack.pushPose()
        poseStack.translate(0.0, entity.slideCentreOffsetY(), 0.0)
        // Scene instructions supply the boat's yaw and pitch, not a world ride session.
        val basis = if (entity.level() is PonderLevel) {
            val yaw = Mth.rotLerp(partialTick, entity.yRotO, entity.yRot)
            RaftPose.from(Vec3.directionFromRotation(entity.getViewXRot(partialTick), yaw), Vec3(0.0, 1.0, 0.0))
        } else BoatRideClient.basis(entity, partialTick)
        poseStack.mulPose(basis.rotation())
        poseStack.translate(-.5, -.09375, -1.0)
        Minecraft.getInstance().itemRenderer.renderStatic(entity.createItemStack(), ItemDisplayContext.NONE, packedLight,
            OverlayTexture.NO_OVERLAY, poseStack, buffers, entity.level(), entity.id)
        poseStack.popPose()
        super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight)
    }
}
