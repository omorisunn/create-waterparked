package net.omori_sunny.create_waterparked.client.editor

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.AllItems
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import dev.silvergold.simulatedcoasters.client.track.BezierHandleLiftTextures
import dev.silvergold.simulatedcoasters.client.track.BezierHandleOverlayRenderTypes
import dev.silvergold.simulatedcoasters.track.CoasterBezierHandleEdit
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.network.WaterslideRadiusEditPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor
import org.joml.Matrix4f
import kotlin.math.abs

@OnlyIn(Dist.CLIENT)
object WaterslideRadiusEdit {

    private const val WALL_SEGMENTS = 24

    private val previewRadii = mutableMapOf<BlockPos, Float>()
    private var dragging = false
    private var dragAnchor: BlockPos? = null
    private var request: WaterslideRadiusEditPayload? = null
    private var lastDragSoundRadius = Float.NaN

    private data class CircleFrame(val lateral: Vec3, val up: Vec3)

    @JvmStatic
    fun isDragging(): Boolean = dragging

    @JvmStatic
    fun radiusAt(level: Level, anchorPos: BlockPos, fallback: Float): Float {
        previewRadii[anchorPos]?.let { return it }
        return (level.getBlockEntity(anchorPos) as? WaterslideAnchorBlockEntity)?.radius ?: fallback
    }

    @JvmStatic
    fun mixinClientTick(mc: Minecraft) {
        if (!WaterparkedToolArbiter.available(mc)) return clear()
        val player = mc.player ?: return clear()
        val level = mc.level ?: return clear()
        if (!SubLevelEditFocus.isActive(level)) return clear()
        if (!AllItems.WRENCH.isIn(player.mainHandItem) && !AllItems.WRENCH.isIn(player.offhandItem) &&
            player.mainHandItem.item !== net.omori_sunny.create_waterparked.content.registry.ModItems.BRASS_PLIER &&
            player.offhandItem.item !== net.omori_sunny.create_waterparked.content.registry.ModItems.BRASS_PLIER
        ) return clear()
        val anchor = SubLevelEditFocus.activeAnchor(level) ?: return clear()
        val ctx = SableClientEdit.resolve(level, anchor) ?: return clear()
        if (SlideEditState.isEditingAttachment()) {
            if (net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
                    .anyDragging()) return
            if (!dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode.isActive()) {
                return clear()
            }
        }
        SlideEditState.enterSlide()
        if (WaterslideSectorEdit.isDraggingControlPoint() || BezierHandleDragManager.isDraggingHandle()) return
        if (BrassPliersEditor.isDragging()) return

        val useDown = mc.options.keyUse.isDown
        if (dragging) {
            if (dragAnchor != anchor) return clear()
            val eye = Space.toPlotLocal(level, ctx.globalPos, player.eyePosition)
            val view = Space.toPlotLocalDirection(level, ctx.globalPos, player.getViewVector(1f)).normalize()
            val center = anchorCenter(level, ctx.globalPos)
            val distance = eye.add(view.scale(view.dot(center.subtract(eye)))).distanceTo(center).toFloat()
            if (!distance.isFinite()) {
                WaterparkedToolArbiter.invalid(mc)
                return clear()
            }
            val raw = ModConfig.clampSlideRadius(distance)
            val radius = ModConfig.clampSlideRadius(Math.round(raw / 0.05f) * 0.05f)
            previewRadii[anchor] = radius
            player.displayClientMessage(
                Component.translatable(
                    "create_waterparked.track.bezier_edit_radius_meters",
                    CoasterBezierHandleEdit.formatLiftMetersReadout(radius)
                ).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFFFFFF))),
                true
            )
            if (lastDragSoundRadius.isNaN() || abs(radius - lastDragSoundRadius) >= 0.05f) {
                val inCell = if (lastDragSoundRadius.isNaN()) 0f
                else (abs(radius - lastDragSoundRadius) % 0.05f).coerceIn(0f, 0.05f) / 0.05f
                WaterslideEditSounds.playDragTick(inCell)
                lastDragSoundRadius = radius
            }
            if (!useDown) {
                PacketDistributor.sendToServer((request ?: return clear()).withRadius(radius))
                clear()
                WaterslideEditSounds.playCommitSuccess()
            }
        }
    }

    internal fun press(mc: Minecraft): Boolean {
        val level = mc.level ?: return false
        val anchor = SubLevelEditFocus.activeAnchor(level) ?: return false
        val ctx = SableClientEdit.resolve(level,anchor) ?: return false
        dragging = true
        dragAnchor = anchor.immutable()
        previewRadii[anchor] = ctx.be.radius
        request = WaterslideRadiusEditPayload.forEdit(level, ctx.globalPos, ctx.be.radius)
        return true
    }

    @JvmStatic
    fun renderHandle(
        mc: Minecraft,
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        cameraPos: Vec3,
        cameraRotation: Matrix4f
    ) {
        val level = mc.level ?: return
        if (SlideEditState.isEditingAttachment()) return
        if (!SubLevelEditFocus.isActive(level)) return
        val anchor = SubLevelEditFocus.activeAnchor(level) ?: return
        val ctx = SableClientEdit.resolve(level, anchor) ?: return
        val be = ctx.be

        poseStack.pushPose()

        val subScale = ctx.sub?.let {
            val s = it.logicalPose().scale()
            maxOf(s.x(), s.y(), s.z()).coerceAtLeast(0.1).toFloat()
        } ?: 1f
        val radius = previewRadii[anchor] ?: be.radius
        drawAnchorCircle(level, ctx, poseStack, bufferSource, cameraPos, cameraRotation, radius * subScale, 0.2f, 0.9f, 1.0f)
        val tipPlot = handleTipWorld(level, ctx.globalPos, radius)
        val tip = Space.toRenderWorld(level, ctx.globalPos, tipPlot)
        val lateralPlot = handleLateral(level, ctx.globalPos)
        val lateral = Space.toRenderDirection(level, ctx.globalPos, lateralPlot)
        val hovering = WaterparkedToolArbiter.hover(mc) is SlideHandle.Radius
        val pliersDrag = BrassPliersEditor.draggedAnchorOf(BrassPliersEditor.Kind.RADIUS) ==
            ctx.globalPos
        drawHandleTip(
            poseStack, bufferSource, cameraPos, cameraRotation, tip,
            lateral, dragging || pliersDrag, hovering && !pliersDrag
        )

        poseStack.popPose()
    }

    private fun drawAnchorCircle(
        level: Level,
        ctx: SableClientEdit.AnchorCtx,
        poseStack: PoseStack,
        buffers: MultiBufferSource,
        cameraPos: Vec3,
        cameraRotation: Matrix4f,
        radius: Float,
        r: Float,
        g: Float,
        b: Float
    ) {
        val centerPlot = anchorCenter(level, ctx.globalPos)
        val center = Space.toRenderWorld(level, ctx.globalPos, centerPlot)
        val framePlot = WaterslideSectorEdit.anchorOpeningFrame(level, ctx.globalPos)?.let { CircleFrame(it.lateral, it.up) }
            ?: run {
                val up = CoasterAnchorpointBlockEntity.localUp(level, ctx.globalPos)
                val ref = if (abs(up.y) < 0.9f) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
                CircleFrame(up.cross(ref).normalize(), up)
            }
        val frame = if (ctx.sub == null) framePlot else CircleFrame(
            Space.toRenderDirection(level, ctx.globalPos, framePlot.lateral),
            Space.toRenderDirection(level, ctx.globalPos, framePlot.up)
        )
        val consumer = buffers.getBuffer(WaterslideEditorRenderTypes.COLORED_QUADS)
        for (i in 0 until WALL_SEGMENTS) {
            val a0 = i.toDouble() / WALL_SEGMENTS * 2.0 * Math.PI
            val a1 = (i + 1).toDouble() / WALL_SEGMENTS * 2.0 * Math.PI
            val p0 = circlePoint(center, frame, radius, a0)
            val p1 = circlePoint(center, frame, radius, a1)
            WaterslideEditorRenderTypes.billboardStrip(
                poseStack, consumer, cameraPos, cameraRotation, p0, p1, 0.045f, r, g, b, 1.0f
            )
        }
    }

    private fun circlePoint(center: Vec3, frame: CircleFrame, radius: Float, rad: Double): Vec3 =
        center
            .add(frame.lateral.scale(Math.cos(rad) * radius))
            .add(frame.up.scale(Math.sin(rad) * radius))

    private fun drawHandleTip(
        poseStack: PoseStack,
        buffers: MultiBufferSource,
        cameraPos: Vec3,
        cameraRotation: Matrix4f,
        tip: Vec3,
        upWorld: Vec3,
        draggingThis: Boolean,
        hovering: Boolean
    ) {
        val tex = when {
            draggingThis -> BezierHandleLiftTextures.DRAGGING
            hovering -> BezierHandleLiftTextures.HOVER
            else -> BezierHandleLiftTextures.DEFAULT
        }
        WaterslideEditorRenderTypes.billboardOrientedTexturedQuad(
            poseStack,
            buffers.getBuffer(BezierHandleOverlayRenderTypes.tangentHandleBillboard(tex)),
            cameraPos, cameraRotation, tip, upWorld, 0.22f, 0.22f
        )
    }

    private fun anchorCenter(level: Level, pos: BlockPos): Vec3 =
        WaterslideSectorEdit.anchorOpeningFrame(level, pos)?.center ?: CoasterAnchorpointBlockEntity.worldCenter(level, pos)

    private fun handleLateral(level: Level, pos: BlockPos): Vec3 {
        return WaterslideSectorEdit.anchorOpeningFrame(level, pos)?.lateral
            ?: run {
                val up = CoasterAnchorpointBlockEntity.localUp(level, pos)
                val ref = if (abs(up.y) < 0.9f) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
                up.cross(ref).normalize()
            }
    }

    private fun handleTipWorld(level: Level, pos: BlockPos, radius: Float): Vec3 {
        val center = anchorCenter(level, pos)
        return center.add(handleLateral(level, pos).scale(radius.toDouble()))
    }

    @JvmStatic
    fun pliersAnchorCenter(level: Level, pos: BlockPos): Vec3 = anchorCenter(level, pos)

    @JvmStatic
    fun pliersHandleTip(level: Level, pos: BlockPos): Vec3 {
        val be = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: return Vec3.ZERO
        return handleTipWorld(level, pos, previewRadii[pos] ?: be.radius)
    }

    @JvmStatic
    fun pliersPreviewRadius(anchor: BlockPos, radius: Float?) {
        if (radius == null) previewRadii.remove(anchor) else previewRadii[anchor] = radius
    }

    @JvmStatic
    fun pliersHandleLateral(level: Level, pos: BlockPos): Vec3 = handleLateral(level, pos).normalize()

    internal fun clear() {
        previewRadii.clear()
        dragging = false
        dragAnchor = null
        request = null
        lastDragSoundRadius = Float.NaN
    }
}
