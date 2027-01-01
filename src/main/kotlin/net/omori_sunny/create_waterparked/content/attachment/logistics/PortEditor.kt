package net.omori_sunny.create_waterparked.content.attachment.logistics

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideDistanceHandleEditor
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.network.SlideAttachmentEditPayload
import org.joml.Matrix4f
import kotlin.math.*

class PortEditor(pos: BlockPos) : SlideDistanceHandleEditor(pos, EDITOR_KEY) {
    companion object { const val EDITOR_KEY = "slide_port" }
    override val readoutKey = "create_waterparked.port.position"
    override val commitPrefix = "port"
    override val positionOnly = true
    override fun handleTag(side: Int) = ""
    private var preview: Double? = null
    private fun angle() = preview ?: clientBe()?.entry?.angle?.toDouble() ?: 0.0
    private fun context(): net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext? {
        val be = clientBe() ?: return null
        val e = be.entry ?: return null
        return SlideAttachmentGeometry.resolve(be.level ?: return null,e.curveA,e.curveB,currentT(),angle().toFloat(),bePos)?.context
    }
    override fun points(): List<ControlPoint> {
        val ctx = context() ?: return emptyList()
        return super.points() + ControlPoint("A",ctx.position,.22,ctx.tangent)
    }
    override fun rawValue(point: ControlPoint, eye: Vec3, view: Vec3): Double? {
        if (point.key != "A") return super.rawValue(point,eye,view)
        val ctx = context() ?: return null
        val center = frame()?.first ?: return null
        val proj = view.dot(ctx.tangent)
        if (abs(proj) < 1e-5) return null
        val along = center.subtract(eye).dot(ctx.tangent) / proj
        if (along <= 0) return null
        val delta = eye.add(view.scale(along)).subtract(center)
        if (delta.lengthSqr() < 1e-8) return null
        return Math.toDegrees(atan2(delta.dot(ctx.up),delta.dot(ctx.lateral)))
    }
    override fun snap(point: ControlPoint, raw: Double) = if (point.key == "A" && snapEnabled()) round(raw/5)*5 else super.snap(point,raw)
    override fun currentValue(point: ControlPoint) = if (point.key == "A") angle() else super.currentValue(point)
    override fun applyValue(point: ControlPoint,value: Double) {
        if (point.key == "A") preview = (value%360+360)%360 else super.applyValue(point,value)
    }
    override fun onClear() { preview = null; super.onClear() }
    override fun commit(point: ControlPoint) {
        if (point.key != "A") return super.commit(point)
        net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.expectRebind(bePos, angle = angle().toFloat())
        PacketDistributor.sendToServer(SlideAttachmentEditPayload(bePos,"portAngle",angle().toFloat(),clientBe()?.bindingRev ?: return))
    }
    override fun line() = Component.translatable(readoutKey, "%.2f".format(positionMeters()), "%.1f".format(angle()))
    override fun renderExtra(poseStack: PoseStack,bufferSource: MultiBufferSource,cameraPos: Vec3,cameraRotation: Matrix4f) = Unit
}
