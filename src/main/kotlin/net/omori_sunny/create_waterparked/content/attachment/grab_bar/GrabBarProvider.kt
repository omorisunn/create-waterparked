package net.omori_sunny.create_waterparked.content.attachment.grab_bar

import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider

class GrabBarProvider : SlideAttachmentModelProvider() {

    companion object {
        private const val BAR_THICKNESS = 0.15
        private const val WALL_INSET = 0.1f
    }

    override fun boundingBox(ctx: SlideAttachmentModelContext): AABB = barBox(ctx)

    override fun parts(ctx: SlideAttachmentModelContext): List<Part> {
        val (left, right) = GrabBarAttachment.chord(ctx, GrabBarAttachment.height(ctx.data).toDouble()) ?: return emptyList()
        val (axisX, axisY) = axis(ctx)
        val height = GrabBarAttachment.height(ctx.data).toDouble()
        return listOf(
            BoxPart(
                axisX + (left + right) * .5, axisY + height, 0.0,
                right - left, BAR_THICKNESS, BAR_THICKNESS
            )
        )
    }

    private fun barBox(ctx: SlideAttachmentModelContext): AABB {
        val (left, right) = GrabBarAttachment.chord(ctx, GrabBarAttachment.height(ctx.data).toDouble()) ?: (0.0 to 0.0)
        val (axisX, axisY) = axis(ctx)
        val half = BAR_THICKNESS / 2.0
        val height = GrabBarAttachment.height(ctx.data).toDouble()
        return ctx.localAABB(
            axisX + left, axisY + height - half, -half,
            axisX + right, axisY + height + half, half
        )
    }

    private fun axis(ctx: SlideAttachmentModelContext): Pair<Double, Double> =
        SlideAttachmentGeometry.axisOffset(
            ctx, (ctx.radius + ctx.wallThickness - WALL_INSET).toDouble()
        )
}
