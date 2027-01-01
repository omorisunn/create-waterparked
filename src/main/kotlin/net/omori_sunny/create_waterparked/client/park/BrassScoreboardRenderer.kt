package net.omori_sunny.create_waterparked.client.park

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.omori_sunny.create_waterparked.content.park.RaceCard
import net.omori_sunny.create_waterparked.content.park.StopwatchTime
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity
import java.util.WeakHashMap

/** A single model supplies the frame and all back faces. Only the letters are dynamic. */
internal class BrassScoreboardRenderer(private val font: Font) : BlockEntityRenderer<BrassScoreboardBlockEntity> {
    private class Lettering(val text: String, val x: Float, val y: Float, val color: Int)
    private class Layout(val card: RaceCard?, val lettering: List<Lettering>)
    private val cached = WeakHashMap<BrassScoreboardBlockEntity, Layout>()

    override fun render(board: BrassScoreboardBlockEntity, partialTick: Float, pose: PoseStack,
                        buffers: MultiBufferSource, packedLight: Int, packedOverlay: Int) {
        val previous = cached[board]
        val card = board.card
        val layout = if (previous != null && previous.card === card) previous
            else layout(card).also { cached[board] = it }
        val facing = board.blockState.getValue(HORIZONTAL_FACING)
        pose.pushPose()
        pose.translate(.5, .5625, .5)
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()))
        pose.translate(.0, .0, 3.02 / 16.0)
        pose.scale(1 / 128f, -1 / 128f, 1 / 128f)
        val matrix = pose.last().pose()
        for (line in layout.lettering) font.drawInBatch(
            line.text, line.x, line.y, line.color, false, matrix, buffers,
            Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT
        )
        pose.popPose()
    }

    private fun layout(card: RaceCard?) = Layout(card, buildList {
        val header = if (card == null) "- - -" else "${card.length} m"
        add(Lettering(header, -font.width(header) / 2f, -33f, 0x72F6DA))
        for (i in 0 until RaceCard.CAPACITY) {
            val y = -17f + i * 16
            val row = card?.rows?.getOrNull(i)
            val color = when (i) { 0 -> 0xFFDB67; 1 -> 0xE2F1F6; else -> 0xFFAE7B }
            add(Lettering((i + 1).toString(), -50f, y, color))
            val time = row?.let { StopwatchTime.format(it.ticks) } ?: "--:--.--"
            val width = font.width(time)
            if (width > 88) {
                add(Lettering("...", 37f, y, color))
                continue
            }
            add(Lettering(time, 50f - width, y, if (row == null) 0x628687 else color))
            if (row != null) {
                val name = font.plainSubstrByWidth(row.name, (84 - width).coerceAtLeast(0))
                if (name.isNotEmpty()) add(Lettering(name, -39f, y, 0xE1F9F2))
            }
        }
    })
}
