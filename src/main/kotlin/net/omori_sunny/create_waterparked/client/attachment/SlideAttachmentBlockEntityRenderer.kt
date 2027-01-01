package net.omori_sunny.create_waterparked.client.attachment

import com.simibubi.create.content.kinetics.base.ShaftRenderer
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity

// Ponder sections do not participate in the world attachment pass. Only the shaft has a Flywheel visual.
class SlideAttachmentBlockEntityRenderer(ctx: BlockEntityRendererProvider.Context) :
    ShaftRenderer<SlideAttachmentBlockEntity>(ctx) {

    override fun renderSafe(
        be: SlideAttachmentBlockEntity,
        partialTick: Float,
        poseStack: com.mojang.blaze3d.vertex.PoseStack,
        buffers: net.minecraft.client.renderer.MultiBufferSource,
        packedLight: Int,
        packedOverlay: Int
    ) {
        val level = be.level ?: return
        if (be.type()?.let(net.omori_sunny.create_waterparked.content.attachment.logistics.SlideLogistics::isPort) == true) {
            com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringRenderer.renderOnBlockEntity(
                be, partialTick, poseStack, buffers, packedLight, packedOverlay)
        }
        (be.blockState.block as? SlideAttachmentBlock)?.instrument?.let {
            InstrumentRenderer.draw(be, it, partialTick, poseStack, buffers, packedLight)
        }
        if (level is PonderLevel) {
            SlideAttachmentRenderer.renderOne(be, poseStack, buffers, Vec3.atLowerCornerOf(be.blockPos), partialTick)
        }
        super.renderSafe(be, partialTick, poseStack, buffers, packedLight, packedOverlay)
    }

    override fun getViewDistance(): Int = 128
}
