package net.omori_sunny.create_waterparked.content.attachment.accelerator

import com.mojang.blaze3d.vertex.PoseStack
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.editor.WaterslideEditorRenderTypes
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideDistanceHandleEditor
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import org.joml.Matrix4f

/** The wrench edits the visible direction. AccelDir is always stored relative
 * to a positive shaft so reversing the real motor still reverses the pulse. */
internal class AcceleratorDirectionEdit {
    private var dragged: Double? = null
    private var pending: Sent? = null

    private class Sent(val source: CompoundTag, val angle: Float, val tick: Long)

    // Half a turn is its own inverse. A stopped motor edits the forward setting.
    private fun convert(degrees: Double, data: CompoundTag): Double {
        val rate = data.getFloat(AcceleratorAttachment.TAG_RATE)
        return (degrees + if (rate.isFinite() && rate < 0f) 180.0 else 0.0).mod(360.0)
    }

    fun drag(degrees: Double) {
        dragged = degrees.mod(360.0)
    }

    fun clearDrag() {
        dragged = null
    }

    fun commit(data: CompoundTag, tick: Long): Float? {
        val angle = convert(dragged ?: return null, data).toFloat()
        pending = Sent(data, angle, tick)
        return angle
    }

    private fun awaiting(data: CompoundTag, tick: Long): Float? {
        // A server update replaces the whole entry. Also drop the prediction
        // after a refused edit or a replay seek, without touching the live NBT.
        val sent = pending ?: return null
        if (sent.source === data && tick - sent.tick in 0L..20L) return sent.angle
        pending = null
        return null
    }

    fun direction(data: CompoundTag, tick: Long): Double = dragged
        ?: convert((awaiting(data, tick) ?: AcceleratorAttachment.directionDegrees(data)).toDouble(), data)

    fun preview(data: CompoundTag, tick: Long): CompoundTag? {
        val angle = dragged?.let { convert(it, data).toFloat() } ?: awaiting(data, tick) ?: return null
        return data.copy().apply { putFloat(AcceleratorAttachment.TAG_DIR, angle) }
    }
}

// the shared distance handles plus a 2D boost direction handle
class AcceleratorDistanceEditor(bePos: BlockPos) :
    SlideDistanceHandleEditor(bePos, EDITOR_KEY) {

    companion object {
        const val EDITOR_KEY = "accelerator_direction"
        private const val SNAP_DEGREES = 5.0
        private const val HANDLE_RADIUS = 1.5
        private const val DEGREES = "\u00B0"
        private const val LINE_HALF = 0.035f
        private const val HEAD_LENGTH = 0.45
        private const val HEAD_HALF = 0.3

        private fun handle(name: String): ResourceLocation =
            ResourceLocation.fromNamespaceAndPath("create_waterparked", "textures/ui/$name.png")

        // the billboard marks the arrow tip; the arrow itself is geometry
        private val ARROW_HANDLE = CPTextures(
            handle("accelerator_handle"),
            handle("accelerator_handle_hover"),
            handle("accelerator_handle_drag")
        )
    }

    private val edit = AcceleratorDirectionEdit()

    internal fun preview(data: CompoundTag, tick: Long): CompoundTag? = edit.preview(data, tick)

    override fun handleTag(side: Int): String =
        if (side < 0) AcceleratorAttachment.TAG_DIST_L else AcceleratorAttachment.TAG_DIST_R

    override val commitPrefix: String = "accel"

    override val readoutKey: String = "create_waterparked.track.accelerator_edit_readout"

    private fun direction(): Double {
        val be = clientBe() ?: return 0.0
        return edit.direction(be.entry?.data ?: return 0.0, be.level?.gameTime ?: 0L)
    }

    private fun angleText(): String = (Math.round(direction()) % 360).toString() + DEGREES

    private data class Axes(val centre: Vec3, val tangent: Vec3, val lateral: Vec3, val up: Vec3)

    private fun axes(): Axes? {
        val ctx = currentContext() ?: return null
        val outer = ctx.radius + ctx.wallThickness - .1f
        val centre = ctx.position.subtract(ctx.radialOut.scale(outer.toDouble()))
        val (lateral, up, tangent) = SlideAttachmentGeometry.arcTable(ctx.curve).bandBasis(ctx)
        return Axes(centre, tangent, lateral, up)
    }

    // Drag in the same tangent plane and orientation as the rendered lining.
    private fun Axes.handlePos(): Vec3 {
        val radians = Math.toRadians(direction())
        return centre
            .add(tangent.scale(Math.cos(radians) * HANDLE_RADIUS))
            .add(lateral.scale(Math.sin(radians) * HANDLE_RADIUS))
    }

    override fun points(): List<ControlPoint> {
        val list = ArrayList(super.points())
        val axes = axes() ?: return list
        list.add(ControlPoint("D", axes.handlePos(), 0.3, axes.up, ARROW_HANDLE))
        return list
    }

    // a 5 degree grid measured from the tangent, so the local axes land on exact multiples
    override fun snap(point: ControlPoint, raw: Double): Double =
        if (point.key != "D") super.snap(point, raw)
        else if (!snapEnabled()) raw
        else Math.round(raw / SNAP_DEGREES) * SNAP_DEGREES

    // the direction control point is a green arrow pointing along the boost
    override fun renderExtra(
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        cameraPos: Vec3,
        cameraRotation: Matrix4f
    ) {
        super.renderExtra(poseStack, bufferSource, cameraPos, cameraRotation)
        val axes = axes() ?: return
        val (centre, tangent, lateral) = axes
        val pos = axes.handlePos()
        val root = toRender(centre)
        val tip = toRender(pos)
        val span = tip.subtract(root)
        if (span.lengthSqr() < 1.0E-8) return
        val unit = span.normalize()
        val phi = Math.toRadians(direction())
        val side = toRenderDir(lateral.scale(kotlin.math.cos(phi)).subtract(tangent.scale(kotlin.math.sin(phi)))).scale(HEAD_HALF)
        val back = tip.subtract(unit.scale(HEAD_LENGTH))
        val consumer = bufferSource.getBuffer(WaterslideEditorRenderTypes.COLORED_QUADS)
        fun stroke(a: Vec3, b: Vec3) {
            WaterslideEditorRenderTypes.worldLine(
                poseStack, consumer, cameraPos, cameraRotation, a, b,
                LINE_HALF, 0.2f, 1.0f, 0.3f, 1.0f
            )
        }
        stroke(root, tip)
        stroke(tip, back.add(side))
        stroke(tip, back.subtract(side))
    }

    override fun rawValue(point: ControlPoint, eye: Vec3, view: Vec3): Double? {
        if (point.key != "D") return super.rawValue(point, eye, view)
        val (centre, tangent, lateral, up) = axes() ?: return null
        val denom = view.dot(up)
        if (kotlin.math.abs(denom) < 1.0E-4) return null
        val hit = eye.add(view.scale(centre.subtract(eye).dot(up) / denom))
        val offset = hit.subtract(centre)
        if (offset.lengthSqr() < 1.0E-8) return null
        return Math.toDegrees(Math.atan2(offset.dot(lateral), offset.dot(tangent)))
    }

    override fun applyValue(point: ControlPoint, value: Double) {
        if (point.key != "D") {
            super.applyValue(point, value)
            return
        }
        edit.drag(value)
    }

    override fun currentValue(point: ControlPoint): Double =
        if (point.key == "D") direction() else super.currentValue(point)

    override fun onClear() {
        super.onClear()
        edit.clearDrag()
    }

    override fun commit(point: ControlPoint) {
        if (point.key != "D") {
            super.commit(point)
            return
        }
        val be = clientBe() ?: return
        val value = edit.commit(be.entry?.data ?: return, be.level?.gameTime ?: return) ?: return
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            net.omori_sunny.create_waterparked.network.SlideAttachmentEditPayload(
                bePos, "accelDir", value, be.bindingRev
            )
        )
    }

    override fun readout(point: ControlPoint, value: Double): Component =
        if (point.key == "D") directionLine() else line()

    private fun directionLine(): Component = Component.translatable(
        "create_waterparked.track.accelerator_direction",
        angleText()
    )

    override fun line(): Component = Component.translatable(
        readoutKey,
        CoasterBezierHandleEdit.formatLiftMetersReadout(positionMeters()),
        CoasterBezierHandleEdit.formatLiftMetersReadout(value("L").toFloat()),
        CoasterBezierHandleEdit.formatLiftMetersReadout(value("R").toFloat()),
        angleText()
    )
}
