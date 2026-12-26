package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.sqrt

class CrossBladeAttachment(type: SlideAttachmentType, entry: SlideAttachmentEntry) : SlideAttachment(type, entry) {
    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>, isPlayerSneaking: Boolean) {
        val rpm = BladeRules.rpm(sab.speed)
        speedGoggles(sab, tooltip)
        LangBuilder(CreateWaterparked.ID).translate("cross_blade.damage").style(ChatFormatting.GRAY).space()
            .text(ChatFormatting.GOLD, "%.1f".format(Locale.ROOT, BladeRules.damage(rpm))).forGoggles(tooltip, 1)
        LangBuilder(CreateWaterparked.ID).translate("cross_blade.warning").style(ChatFormatting.RED).forGoggles(tooltip, 1)
    }
}

class CrossBladeModelProvider : SlideAttachmentModelProvider() {
    companion object {
        // Interpolation between adjacent profile samples cannot dip below the smaller sample.
        fun radius(ctx: SlideAttachmentModelContext): Double {
            val r = ctx.baseRadius.toDouble()
            val mult = ctx.sectionRadii?.minOrNull()?.toDouble() ?: 1.0
            if (!r.isFinite() || r <= 0 || !mult.isFinite() || mult <= 0) return 0.0
            return SlideAnchorLiftContract.innerRadius(r, mult) - 1.0 / 16
        }
        fun fits(ctx: SlideAttachmentModelContext): Boolean {
            val reach = ctx.radius + ctx.wallThickness - .1f
            return reach.isFinite() && reach in .125f..128f && radius(ctx) in .125..reach.toDouble()
        }
        fun pivot(ctx: SlideAttachmentModelContext): Vec3 {
            val (x, y, z) = SlideAttachmentGeometry.basis(ctx)
            val delta = ctx.radialOut.scale(-((ctx.radius + ctx.wallThickness - .1f).toDouble()))
            return Vec3(delta.dot(x), delta.dot(y), delta.dot(z))
        }
    }

    override fun boundingBox(ctx: SlideAttachmentModelContext): AABB {
        val center = pivot(ctx)
        val r = radius(ctx).coerceAtLeast(0.0)
        return AABB(center.x - r, center.y - r, -.25, center.x + r, center.y + r, .375)
            .minmax(AABB(-.45, -.45, -.25, .45, .45, .375))
    }

    // Wrench picking uses the swept disc, not a pose that might rotate between
    // eye ray and click. The dedicated renderer consumes neither proxy as a box.
    override fun parts(ctx: SlideAttachmentModelContext): List<Part> = buildList {
        if (!fits(ctx)) return@buildList
        val p = pivot(ctx)
        val r = radius(ctx)
        val step = r / 6
        for (i in -6 until 6) {
            val dy = (i + .5) * step
            add(BoxPart(p.x, p.y + dy, p.z, 2 * sqrt(r * r - dy * dy), step, .10))
        }
        val count = ceil(p.length() / .15).toInt().coerceIn(1, 128)
        for (i in 0..count) {
            val q = p.scale(i.toDouble() / count)
            add(BoxPart(q.x, q.y, .22, .17, .17, .14))
        }
    }
}
