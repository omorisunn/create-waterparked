package net.omori_sunny.create_waterparked.client.renderer

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.foundation.item.render.CustomRenderedItemModel
import com.simibubi.create.foundation.item.render.CustomRenderedItemModelRenderer
import com.simibubi.create.foundation.item.render.PartialItemModelRenderer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.ItemRenderer
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Item
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace

internal object TransportedBoatPose {
    private const val UNDO_PACKAGE_SCALE = 1f / 1.5f

    // Mirror the 4/16 between the deck and the pivot, not the world-space item origin.
    fun rollerOffset(face: RollerDeckFace, origin: Double) = face.surface + face.lift * (4.0 / 16.0) - origin

    // Both package origins are 6/16 above the surface: rollers (7 + 2 - 3), belts (15 + 4 - 13).
    @JvmStatic fun applyToPackage(ms: PoseStack): ItemDisplayContext {
        ms.scale(UNDO_PACKAGE_SCALE, UNDO_PACKAGE_SCALE, UNDO_PACKAGE_SCALE)
        ms.translate(-.5f, -6f / 16f, -1f)
        return ItemDisplayContext.NONE // Same unscaled model as RaftRenderer, centred on its bottom.
    }
}

class InflatableBoatItemRenderer : CustomRenderedItemModelRenderer() {

    override fun render(
        stack: ItemStack,
        model: CustomRenderedItemModel,
        renderer: PartialItemModelRenderer,
        transformType: ItemDisplayContext,
        ms: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int
    ) {
        val itemRenderer = Minecraft.getInstance().itemRenderer
        val consumer = ItemRenderer.getFoilBufferDirect(
            buffer, RenderType.cutout(), true, stack.hasFoil()
        )
        val square = stack.item is InflatableBoat2x2Item
        if (transformType == ItemDisplayContext.FIXED) {
            ms.translate(0f, -.25f, 0f)
            // Keep compact displays (e.g. item frames) independent of belt transport.
            ms.scale(.30f, .30f, .30f)
            ms.translate(-.5f, 0f, -1f)
        } else if (transformType != ItemDisplayContext.NONE && (square || transformType != ItemDisplayContext.GUI)) {
            ms.translate(-.5f, -.09375f, -1f)
        }
        itemRenderer.renderModelLists(
            model.originalModel, stack, light, overlay, ms, consumer
        )
    }
}
