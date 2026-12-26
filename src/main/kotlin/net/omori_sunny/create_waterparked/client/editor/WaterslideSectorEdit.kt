package net.omori_sunny.create_waterparked.client.editor

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.simibubi.create.AllKeys
import com.simibubi.create.AllItems
import com.simibubi.create.content.trains.track.BezierConnection
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace
import dev.silvergold.simulatedcoasters.client.track.BezierHandleOverlayRenderTypes
import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import dev.silvergold.simulatedcoasters.client.track.EndpointHandleTextures
import dev.silvergold.simulatedcoasters.client.track.BezierHandleTangentTextures
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import dev.silvergold.simulatedcoasters.track.graph.CoasterPathGraphManager
import net.createmod.catnip.outliner.Outliner
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.SectorType
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.network.SectorEditAction
import net.omori_sunny.create_waterparked.network.WaterslideSectorBlockEditPayload
import net.omori_sunny.create_waterparked.network.WaterslideSectorEditPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.item.AxeItem
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.DyeItem
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.network.PacketDistributor
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.max

@OnlyIn(Dist.CLIENT)
object WaterslideSectorEdit {

    private const val CONTROL_RING_OFFSET = 0.75f
    private const val BOUNDARY_RING_GAP = 0.55f
    private const val BOUNDARY_ALIGN_RANGE = 3f
    private const val KEY_PENDING = "waterslide_sector_pending"
    private const val KEY_TARGET_OK = "waterslide_sector_target_ok"
    private const val KEY_TARGET_BAD = "waterslide_sector_target_bad"
    private val animatedAngles = mutableMapOf<Pair<Pair<Long, Long>, Int>, Float>()
    private class Drag(val pick: ControlPoint, val request: WaterslideSectorEditPayload, val original: WaterslideSectorConfig) {
        var preview = original
        var angle = request.angleDegrees
        var lastSound = Float.NaN
        fun targets(key: Pair<Long, Long>, id: Int, boundary: Boolean = false) =
            pick.key == key && pick.sectorId == id && pick.boundary == boundary
    }

    private var drag: Drag? = null
    private var pendingBlockAnchor: BlockPos? = null
    private var lastTargetState = 0
    private var lastTargetPos: BlockPos? = null

    fun previewConfigFor(a: BlockPos, b: BlockPos): WaterslideSectorConfig? =
        drag?.takeIf { it.pick.key == curveKey(a, b) }?.preview

    private var pendingSlot = -1
    private var pendingItem: net.minecraft.world.item.ItemStack? = null

    internal fun pendingFor(player: net.minecraft.world.entity.player.Player): BlockPos? = pendingBlockAnchor?.takeIf {
        pendingSlot == player.inventory.selected && pendingItem?.let { item ->
            net.minecraft.world.item.ItemStack.isSameItemSameComponents(item,player.mainHandItem)
        } == true
    }

    internal fun commitAdd(mc: Minecraft, pos: BlockPos?, wall: WallHit?): Boolean {
        val player = mc.player ?: return false
        val level = mc.level ?: return false
        val item = player.mainHandItem.item
        val blockId = (item as? BlockItem)?.let { BuiltInRegistries.BLOCK.getKey(it.block) }
        if (blockId == null && item !is AxeItem) return false
        val pending = pendingFor(player)
        if (pending == null) {
            if (pos == null || level.getBlockState(pos).block !is WaterslideAnchorBlock) return false
            pendingBlockAnchor = pos.immutable()
            pendingSlot = player.inventory.selected
            pendingItem = player.mainHandItem.copyWithCount(1)
            showPendingBox(level,pos)
            player.displayClientMessage(Component.translatable("create_waterparked.sector.select_second").withStyle(ChatFormatting.YELLOW),true)
            return true
        }
        if (pos == pending) { clearPending(level); return true }
        val action = if (blockId == null) SectorEditAction.ADD_OPEN else SectorEditAction.ADD_BLOCK
        val curve = if (pos != null) findCurveByAnchors(level,pending,pos) else wall?.curve
        if (curve == null || pending != curve.bePositions.first && pending != curve.bePositions.second) {
            player.displayClientMessage(Component.translatable("create_waterparked.track.must_attach_to_slide_anchors").withStyle(ChatFormatting.RED),true)
            return true
        }
        sendSector(level,curve,action,if (pos == null) wall?.angle ?: return false else 0f,blockId)
        clearPending(level)
        return true
    }

    private fun sendSector(
        level: Level,
        curve: BezierConnection,
        action: SectorEditAction,
        angle: Float,
        blockId: net.minecraft.resources.ResourceLocation?
    ) {
        val request = WaterslideSectorEditPayload.forEdit(level, curve, action, angle, blockId)
            ?: return WaterparkedToolArbiter.invalid(Minecraft.getInstance(), SlideEditFailure.MISSING)
        PacketDistributor.sendToServer(request)
    }

    private fun radiusAt(level: Level, pos: BlockPos): Float =
        SableClientEdit.resolve(level, pos)?.be?.radius ?: ModConfig.defaultSlideRadius()

    private fun findCurveByAnchors(level: Level, a: BlockPos, b: BlockPos): BezierConnection? {
        return findCurveOneWay(level, a, b) ?: findCurveOneWay(level, b, a)
    }

    private fun findCurveOneWay(level: Level, a: BlockPos, b: BlockPos): BezierConnection? {
        val ctx = SableClientEdit.resolve(level, a) ?: return null
        val peer = SableClientEdit.resolve(level, b)?.globalPos ?: b
        val raw = ctx.be.getAnchorPeerCurvesView()[peer] ?: return null
        val primary = if (raw.isPrimary) raw else raw.secondary()
        return if (WaterslideTrackMaterials.isWaterslide(primary)) primary else null
    }

    private fun showPendingBox(level: Level, pos: BlockPos) {
        val state = level.getBlockState(pos)
        val shape = state.getShape(level, pos)
        val box = if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos)
        Outliner.getInstance().showAABB(KEY_PENDING, box.inflate(0.05))
            .colored(0xFFFFFF)
            .lineWidth(0.0625f)
    }

    private fun clearPending(level: Level?) {
        pendingBlockAnchor = null
        pendingSlot = -1
        pendingItem = null
        Outliner.getInstance().remove(KEY_PENDING)
        Outliner.getInstance().remove(KEY_TARGET_OK)
        Outliner.getInstance().remove(KEY_TARGET_BAD)
        lastTargetState = 0
        lastTargetPos = null
    }

    @JvmStatic
    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return clearPending(null)
        val level = mc.level ?: return clearPending(null)
        val pending = pendingBlockAnchor ?: return
        if (pendingFor(player) == null || !WaterparkedToolArbiter.available(mc) || !isSectorAddTool(player.mainHandItem)) {
            clearPending(level)
            return
        }
        val be = level.getBlockEntity(pending)
        if (be !is WaterslideAnchorBlockEntity || be.isRemoved) {
            CreateWaterparked.LOGGER.debug(
                "WaterslideSectorEdit: pending cleared, BE at {} is {}",
                pending, be
            )
            clearPending(level)
            return
        }
        showPendingBox(level, pending)
        updateTargetPreview(mc, level, pending)
    }

    private fun isSectorAddTool(stack: net.minecraft.world.item.ItemStack): Boolean =
        stack.item is BlockItem || stack.item is AxeItem

    private fun updateTargetPreview(mc: Minecraft, level: Level, pending: BlockPos) {
        val ray = WaterparkedToolRay.current(mc)
        val target = ray?.block?.blockPos?.takeIf { ray.visible(ray.vanilla ?: ray.length) }
        val valid = target != null &&
            target != pending &&
            level.getBlockState(target).block is WaterslideAnchorBlock &&
            findCurveByAnchors(level, pending, target) != null &&
            (configForCurve(level, curveKey(pending, target))?.sectors?.size ?: 0) < ModConfig.maxSectors()
        val state = when {
            target == null || target == pending -> 0
            valid -> 1
            else -> 2
        }
        Outliner.getInstance().remove(KEY_TARGET_OK)
        Outliner.getInstance().remove(KEY_TARGET_BAD)
        if (state == 0) {
            lastTargetState = 0
            lastTargetPos = null
            return
        }
        showTargetBox(
            level, target!!,
            if (state == 1) KEY_TARGET_OK else KEY_TARGET_BAD,
            if (state == 1) 0xFFFFFF else 0xFF4444
        )
        if (lastTargetState == state && lastTargetPos == target) return
        lastTargetState = state
        lastTargetPos = target
        val player = mc.player ?: return
        player.displayClientMessage(
            Component.translatable(
                if (state == 1) "create_waterparked.sector.add_ok"
                else "create_waterparked.sector.add_fail"
            ).withStyle(if (state == 1) ChatFormatting.WHITE else ChatFormatting.RED),
            true
        )
    }

    private fun showTargetBox(level: Level, pos: BlockPos, key: String, color: Int) {
        val state = level.getBlockState(pos)
        val shape = state.getShape(level, pos)
        val box = if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos)
        Outliner.getInstance().showAABB(key, box.inflate(0.08))
            .colored(color)
            .lineWidth(0.08f)
    }

    @JvmStatic
    fun pickWallAtCursor(mc: Minecraft): WallHit? = WaterparkedToolRay.current(mc)?.surface()

    // Compatibility adapter for the Coasters rivet preview, which samples every .075 blocks.
    fun resolveWallHit(level: Level, hitVec: Vec3, requireAnchor: BlockPos?): WallHit? {
        val ray = WaterparkedToolRay.current(Minecraft.getInstance()) ?: return null
        val wall = ray.surface() ?: return null
        if (ray.level !== level || requireAnchor != null && requireAnchor != wall.curve.bePositions.first &&
            requireAnchor != wall.curve.bePositions.second) return null
        return wall.takeIf { hitVec.distanceTo(ray.eye.lerp(ray.end,it.depth/ray.length)) <= .075 }
    }

    data class WallHit(
        val curve: BezierConnection,
        val t: Float,
        val angle: Float,
        val surfacePlot: Vec3? = null,
        val spaceAnchor: BlockPos? = null,
        val depth: Double = 0.0
    )

    @JvmStatic
    fun isPendingSectorEdit(): Boolean = Minecraft.getInstance().player?.let(::pendingFor) != null

    data class SectorHit(
        val curve: BezierConnection,
        val sectorId: Int,
        val t: Float,
        val angleDegrees: Float,
        val startAngleDegrees: Float,
        val endAngleDegrees: Float,
        val blockId: net.minecraft.resources.ResourceLocation?,
        val widthDegrees: Float,
        val arcLengthBlocks: Float
    )

    @JvmStatic
    fun sectorIdUnderCursor(mc: Minecraft): Int? = sectorUnderCursor(mc)?.sectorId

    @JvmStatic
    fun setSectorBlock(mc: Minecraft, sectorId: Int, blockId: net.minecraft.resources.ResourceLocation?): Boolean {
        val hit = sectorUnderCursor(mc) ?: return false
        if (sectorId >= 0 && hit.sectorId != sectorId) return false
        PacketDistributor.sendToServer(
            WaterslideSectorBlockEditPayload(
                hit.curve.bePositions.getFirst(),
                hit.curve.bePositions.getSecond(),
                hit.sectorId,
                blockId
            )
        )
        WaterslideEditSounds.playCommitSuccess()
        return true
    }

    @JvmStatic
    fun sectorUnderCursor(mc: Minecraft): SectorHit? {
        val player = mc.player ?: return null
        val level = mc.level ?: return null
        val wall = pickWallAtCursor(mc) ?: return null
        val key = curveKey(wall.curve.bePositions.getFirst(), wall.curve.bePositions.getSecond())
        val config = configForCurve(level, key) ?: return null
        val placed = WaterslideSectorLayout.place(config)
        val p = WaterslideSectorLayout.sectorAt(placed, wall.angle) ?: return null
        val r0 = radiusAt(level, wall.curve.bePositions.getFirst())
        val r1 = radiusAt(level, wall.curve.bePositions.getSecond())
        val radius = Mth.lerp(wall.t, r0, r1)
        val arc = Math.toRadians((p.endAngle - p.startAngle).toDouble()).toFloat() * radius
        return SectorHit(
            wall.curve, p.sector.id, wall.t, wall.angle,
            p.startAngle, p.endAngle, p.sector.blockId,
            p.endAngle - p.startAngle, arc
        )
    }

    internal fun commitWall(mc: Minecraft, hand: net.minecraft.world.InteractionHand): Boolean {
        val stack = mc.player?.getItemInHand(hand) ?: return false
        return when (val item = stack.item) {
            is AxeItem -> mc.player?.isShiftKeyDown == true && trySendAxeDelete(mc)
            is DyeItem -> trySendDyeApply(mc,item)
            else -> false
        }
    }

    private fun trySendAxeDelete(mc: Minecraft): Boolean {
        val hit = sectorUnderCursor(mc)
        if (hit == null) {
            CreateWaterparked.LOGGER.debug(
                "axe delete: no sector under cursor eye={} view={}",
                mc.player?.eyePosition, mc.player?.getViewVector(1f)
            )
            return false
        }
        val level = mc.level ?: return false
        val key = curveKey(hit.curve.bePositions.getFirst(), hit.curve.bePositions.getSecond())
        val config = configForCurve(level, key)
        if (config != null && config.sectors.size <= 1) {
            mc.player?.displayClientMessage(
                Component.translatable("create_waterparked.sector.delete_last")
                    .withStyle(ChatFormatting.RED),
                true
            )
            return true
        }
        sendSector(level, hit.curve, SectorEditAction.DELETE, hit.angleDegrees, null)
        return true
    }

    private fun trySendDyeApply(mc: Minecraft, dye: DyeItem): Boolean {
        val hit = sectorUnderCursor(mc)
        if (hit == null) {
            return false
        }
        val blockId = hit.blockId
        if (blockId == null) {
            return false
        }
        val newBlock = WaterslideDyeRules.dyedBlockFor(blockId, dye.dyeColor)
        if (newBlock == null) {
            return false
        }
        PacketDistributor.sendToServer(
            WaterslideSectorBlockEditPayload(
                hit.curve.bePositions.getFirst(),
                hit.curve.bePositions.getSecond(),
                hit.sectorId,
                newBlock
            )
        )
        WaterslideEditSounds.playCommitSuccess()
        return true
    }

    data class LiveAnchorFrame(val center: Vec3, val lateral: Vec3, val up: Vec3)

    internal fun anchorOpeningFrame(level: Level, anchor: BlockPos): LiveAnchorFrame? {
        liveAnchorFrame(level, anchor)?.let { return it }
        val be = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity ?: return null
        for ((_, raw) in be.anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(primary)) continue
            val t = if (primary.bePositions.getFirst() == anchor) 0f else 1f
            return LiveAnchorFrame(
                primary.getPosition(t.toDouble()),
                CoasterBezierRailFrames.lateralAt(primary, t, level),
                CoasterBezierRailFrames.faceUpAt(primary, t, level)
            )
        }
        return null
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
        val anchorGlobal = ctx.globalPos
        val be = ctx.be
        if (WaterslideRadiusEdit.isDragging() || BezierHandleDragManager.isDraggingHandle()) return
        tickPointAnimation(level, be)

        val useDown = mc.options.keyUse.isDown
        val eye = CoasterAnchorClientSpace.toPlotLocal(level, anchorGlobal, player.eyePosition)
        val view = CoasterAnchorClientSpace.toPlotLocalDirection(
            level, anchorGlobal, player.getViewVector(1f)
        ).normalize()
        val active = drag
        if (active != null) {
            val key = active.pick.key
            val draggingBoundary = active.pick.boundary
            if (anchorGlobal.asLong() != key.first && anchorGlobal.asLong() != key.second) return clear()
            val curve = findCurve(level, key) ?: return clear()
            if (draggingBoundary && level.gameTime % 20 == 0L) {
                player.displayClientMessage(
                    Component.translatable(
                        "create_waterparked.track.sector_boundary_snap_hint",
                        Component.literal("[${AllKeys.ALT_MODIFIER.getBoundKey()}]")
                    ),
                    true
                )
            }
            val targetAngle = angleFromDrag(level, anchorGlobal, curve, eye, view)
            if (targetAngle == null || !targetAngle.isFinite()) {
                if (!useDown) {
                    WaterparkedToolArbiter.invalid(mc)
                    clear()
                }
                return
            }
            val snappedAngle: Float = if (draggingBoundary) {
                if (AllKeys.ALT_MODIFIER.isPressed()) targetAngle
                else alignedBoundaryAngle(level, anchorGlobal, curve, key, targetAngle)
                    ?: Math.round(targetAngle / 2f) * 2f
            } else if (AllKeys.ALT_MODIFIER.isPressed()) {
                targetAngle
            } else {
                Math.round(targetAngle / 2f) * 2f
            }
            active.angle = easeAngle(active.angle, snappedAngle)
            val edit = active.request.withAngle(active.angle)
            active.preview = edit.edited(active.original) ?: return clear()
            if (active.lastSound.isNaN() || abs(active.angle - active.lastSound) >= 2f) {
                val inCell = if (active.lastSound.isNaN()) 0f
                else (abs(active.angle - active.lastSound) % 2f).coerceIn(0f, 2f) / 2f
                WaterslideEditSounds.playDragTick(inCell)
                active.lastSound = active.angle
            }
            if (!useDown) {
                drag = null
                if (!edit.isCurrent(level)) {
                    WaterparkedToolArbiter.invalid(mc, SlideEditFailure.STALE)
                    return clear()
                }
                PacketDistributor.sendToServer(edit)
                if (!draggingBoundary) animatedAngles[key to active.pick.sectorId] = active.angle
                WaterslideEditSounds.playCommitSuccess()
            }
        }
    }

    internal fun press(mc: Minecraft, pick: ControlPoint): Boolean {
        val level = mc.level ?: return false
        val curve = findCurve(level, pick.key) ?: return false
        val config = configForCurve(level, curve) ?: return false
        val p = WaterslideSectorLayout.place(config).firstOrNull { it.sector.id == pick.sectorId } ?: return false
        val action = if (pick.boundary) SectorEditAction.RESIZE else SectorEditAction.MOVE
        val angle = if (pick.boundary) WaterslideSectorLayout.normalize(p.endAngle) else p.centerAngle
        val request = WaterslideSectorEditPayload.forEdit(level, curve, action, angle, sectorId = pick.sectorId) ?: return false
        drag = Drag(pick, request, config.copyOf())
        return true
    }

    private fun tickPointAnimation(level: Level, be: WaterslideAnchorBlockEntity) {
        for ((peer, raw) in be.anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            val key = curveKey(be.blockPos, peer)
            val config = previewConfigFor(be.blockPos, peer) ?: configForCurve(level, key) ?: continue
            val placed = WaterslideSectorLayout.place(config)
            for (p in placed) {
                val pointKey = key to p.sector.id
                if (drag?.targets(key, p.sector.id) == true) continue
                val target = p.centerAngle
                val current = animatedAngles.getOrPut(pointKey) { target }
                val eased = easeAngle(current, target)
                animatedAngles[pointKey] =
                    if (abs(WaterslideSectorLayout.normalize(target - eased)) < 0.05f) target else eased
            }
        }
    }

    private fun easeAngle(current: Float, target: Float): Float {
        var delta = WaterslideSectorLayout.normalize(target - current)
        if (delta > 180f) delta -= 360f
        return WaterslideSectorLayout.normalize(current + delta * 0.3f)
    }

    @JvmStatic
    fun renderControlPoints(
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
        val anchorGlobal = ctx.globalPos
        val be = ctx.be

        poseStack.pushPose()

        val live = anchorOpeningFrame(level, anchorGlobal)
        val centerPlot = live?.center ?: CoasterAnchorpointBlockEntity.worldCenter(level, anchorGlobal)
        val framePlot = live?.let { CircleFrame(it.lateral, it.up) } ?: anchorFrame(level, be)
        val ringRadius = be.radius + CONTROL_RING_OFFSET
        val strips = bufferSource.getBuffer(WaterslideEditorRenderTypes.COLORED_QUADS)
        val center = CoasterAnchorClientSpace.toRenderWorld(level, anchorGlobal, centerPlot)
        val frame = CircleFrame(
            CoasterAnchorClientSpace.toRenderDirection(level, anchorGlobal, framePlot.lateral),
            CoasterAnchorClientSpace.toRenderDirection(level, anchorGlobal, framePlot.up)
        )
        drawCircle(poseStack, strips, cameraPos, cameraRotation, center, frame, ringRadius, 0.15f, 0.85f, 1.0f, 1.0f)

        val hover = (WaterparkedToolArbiter.hover(mc) as? SlideHandle.Sector)?.point
        for (cp in controlPoints(level, be)) {
            val draggingThis = drag?.targets(cp.key, cp.sectorId, cp.boundary) == true
            val hoveringThis = hover != null && hover.key == cp.key && hover.sectorId == cp.sectorId &&
                hover.boundary == cp.boundary
            val world = CoasterAnchorClientSpace.toRenderWorld(level, anchorGlobal, cp.world)
            if (cp.boundary) {
                val tex = boundaryHandleTexture(mc, draggingThis, hoveringThis)
                val normal = cp.normal?.let {
                    CoasterAnchorClientSpace.toRenderDirection(level, anchorGlobal, it)
                } ?: Vec3(0.0, 1.0, 0.0)
                WaterslideEditorRenderTypes.billboardOrientedTexturedQuad(
                    poseStack,
                    bufferSource.getBuffer(WaterslideEditorRenderTypes.boundaryHandleBillboard(tex)),
                    cameraPos, cameraRotation, world,
                    normal,
                    0.11f, 0.11f
                )
            } else {
                val tex = when {
                    draggingThis -> BezierHandleTangentTextures.DRAGGING
                    hoveringThis -> BezierHandleTangentTextures.HOVER
                    else -> BezierHandleTangentTextures.DEFAULT
                }
                drawHandleTexturedQuad(
                    poseStack,
                    bufferSource.getBuffer(BezierHandleOverlayRenderTypes.tangentHandleBillboard(tex)),
                    cameraPos, cameraRotation, world
                )
            }
        }

        poseStack.popPose()
    }

    @JvmStatic
    fun isDraggingControlPoint(): Boolean = drag != null

    internal data class ControlPoint(
        val key: Pair<Long, Long>,
        val sectorId: Int,
        val world: Vec3,
        val boundary: Boolean = false,
        val normal: Vec3? = null
    )

    internal fun controlPoints(level: Level, be: WaterslideAnchorBlockEntity): List<ControlPoint> {
        val out = mutableListOf<ControlPoint>()
        val anchor = be.blockPos
        for ((peer, raw) in be.anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            val config = previewConfigFor(anchor, peer) ?: configForCurve(level, curveKey(anchor, peer)) ?: continue
            val placed = WaterslideSectorLayout.place(config)
            val t = if (primary.bePositions.getFirst() == anchor) 0f else 1f
            val live = anchorOpeningFrame(level, anchor)
            val center = live?.center ?: CoasterAnchorpointBlockEntity.worldCenter(level, anchor)
            val lateral = live?.lateral ?: CoasterBezierRailFrames.lateralAt(primary, t, level)
            val up = live?.up ?: CoasterBezierRailFrames.faceUpAt(primary, t, level)
            val ringRadius = be.radius + CONTROL_RING_OFFSET
            val key = curveKey(anchor, peer)
            for (p in placed) {
                val pointKey = key to p.sector.id
                val target = p.centerAngle
                val display = drag?.takeIf { it.targets(key, p.sector.id) }?.angle ?: animatedAngles[pointKey] ?: target
                val rad = Math.toRadians(display.toDouble())
                val pos = center
                    .add(lateral.scale(Math.cos(rad) * ringRadius))
                    .add(up.scale(Math.sin(rad) * ringRadius))
                out += ControlPoint(key, p.sector.id, pos)
            }
            if (placed.size < 2) continue
            val boundaryRadius = ringRadius + BOUNDARY_RING_GAP
            val seenBoundaries = HashSet<Float>()
            for (p in placed) {
                val angle = WaterslideSectorLayout.normalize(p.endAngle)
                if (!seenBoundaries.add(angle)) continue
                val rad = Math.toRadians(angle.toDouble())
                val pos = center
                    .add(lateral.scale(Math.cos(rad) * boundaryRadius))
                    .add(up.scale(Math.sin(rad) * boundaryRadius))
                val normal = lateral.scale(Math.cos(rad)).add(up.scale(Math.sin(rad))).normalize()
                out += ControlPoint(key, p.sector.id, pos, boundary = true, normal = normal)
            }
        }
        return out
    }

    private fun angleFromDrag(
        level: Level,
        anchor: BlockPos,
        curve: BezierConnection,
        eye: Vec3,
        view: Vec3
    ): Float? {
        val frame = anchorOpeningFrame(level, anchor)
        val center = frame?.center ?: CoasterAnchorpointBlockEntity.worldCenter(level, anchor)
        val t = if (curve.bePositions.getFirst() == anchor) 0f else 1f
        val lateral = frame?.lateral ?: CoasterBezierRailFrames.lateralAt(curve, t, level)
        val up = frame?.up ?: CoasterBezierRailFrames.faceUpAt(curve, t, level)
        val normal = lateral.cross(up)
        val denom = view.dot(normal)
        if (abs(denom) < 1.0E-6) return null
        val d = normal.dot(center.subtract(eye)) / denom
        if (d < 0.0) return null
        val hit = eye.add(view.scale(d))
        val rel = hit.subtract(center)
        val degrees = Math.toDegrees(Math.atan2(rel.dot(up), rel.dot(lateral)))
        return WaterslideSectorLayout.normalize(degrees.toFloat())
    }

    private fun alignedBoundaryAngle(
        level: Level,
        anchor: BlockPos,
        curve: BezierConnection,
        draggedKey: Pair<Long, Long>,
        target: Float
    ): Float? {
        val be = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity ?: return null
        val tDrag = if (curve.bePositions.getFirst() == anchor) 0f else 1f
        val live = anchorOpeningFrame(level, anchor)
        val latD = live?.lateral ?: CoasterBezierRailFrames.lateralAt(curve, tDrag, level)
        val upD = live?.up ?: CoasterBezierRailFrames.faceUpAt(curve, tDrag, level)
        val radD = Math.toRadians(target.toDouble())
        val dirD = latD.scale(Math.cos(radD)).add(upD.scale(Math.sin(radD)))
        var best: Float? = null
        var bestCos = Math.cos(Math.toRadians(BOUNDARY_ALIGN_RANGE.toDouble()))
        for ((peer, raw) in be.anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(primary)) continue
            val otherKey = curveKey(anchor, peer)
            if (otherKey == draggedKey) continue
            val config = previewConfigFor(anchor, peer) ?: configForCurve(level, otherKey) ?: continue
            val placed = WaterslideSectorLayout.place(config)
            if (placed.size < 2) continue
            val seen = HashSet<Float>()
            for (p in placed) {
                val angle = WaterslideSectorLayout.normalize(p.endAngle)
                if (!seen.add(angle)) continue
                val rad = Math.toRadians(angle.toDouble())
                val dirA = latD.scale(Math.cos(rad)).add(upD.scale(Math.sin(rad)))
                val cos = dirD.dot(dirA).coerceIn(-1.0, 1.0)
                if (cos > bestCos) {
                    bestCos = cos
                    best = Math.toDegrees(Math.atan2(dirA.dot(upD), dirA.dot(latD))).toFloat()
                }
            }
        }
        return best?.let { WaterslideSectorLayout.normalize(it) }
    }

    private fun findCurve(level: Level, key: Pair<Long, Long>): BezierConnection? {
        val a = BlockPos.of(key.first)
        val b = BlockPos.of(key.second)
        val be = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return null
        val raw = be.getAnchorPeerCurvesView()[b] ?: return null
        val primary = if (raw.isPrimary) raw else raw.secondary()
        return if (WaterslideTrackMaterials.isWaterslide(primary)) primary else null
    }

    private fun configForCurve(level: Level, key: Pair<Long, Long>): WaterslideSectorConfig? =
        findCurve(level, key)?.let { configForCurve(level, it) }

    private fun configForCurve(level: Level, curve: BezierConnection): WaterslideSectorConfig? {
        val a = curve.bePositions.first
        val b = curve.bePositions.second
        val storage = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return null
        return storage.sectorConfigs[b] ?: (level.getBlockEntity(b) as? WaterslideAnchorBlockEntity)?.sectorConfigs?.get(a)
            ?: WaterslideSectorConfig.defaultConfig()
    }

    private fun curveKey(a: BlockPos, b: BlockPos): Pair<Long, Long> {
        val la = a.asLong()
        val lb = b.asLong()
        return if (la <= lb) la to lb else lb to la
    }

    private data class CircleFrame(val lateral: Vec3, val up: Vec3)

    private fun anchorFrame(level: Level, be: WaterslideAnchorBlockEntity): CircleFrame {
        liveAnchorFrame(level, be.blockPos)?.let { return CircleFrame(it.lateral, it.up) }
        for ((_, raw) in be.anchorPeerCurvesView) {
            val primary = if (raw.isPrimary) raw else raw.secondary()
            val t = if (primary.bePositions.getFirst() == be.blockPos) 0f else 1f
            return CircleFrame(
                CoasterBezierRailFrames.lateralAt(primary, t, level),
                CoasterBezierRailFrames.faceUpAt(primary, t, level)
            )
        }
        val up = CoasterAnchorpointBlockEntity.localUp(level, be.blockPos)
        val ref = if (abs(up.y) < 0.9f) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        return CircleFrame(up.cross(ref).normalize(), up)
    }

    @JvmStatic
    fun liveAnchorFrame(level: Level, anchor: BlockPos): LiveAnchorFrame? {
        val be = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity ?: return null
        for ((_, raw) in be.anchorPeerCurvesView) {
            val world = if (raw.isPrimary) raw else raw.secondary()
            if (!WaterslideTrackMaterials.isWaterslide(world)) continue
            val preview = BezierHandleDragManager.previewCurveOrWorld(BezierHandleDragManager.edgeKey(world), world)
            if (preview === world) continue
            val first = preview.bePositions.getFirst() == anchor
            val t = if (first) 0f else 1f
            val centerLocal = if (first) preview.starts.getFirst() else preview.starts.getSecond()
            val center = CoasterPathGraphManager.pathCenterlineWorld(centerLocal)
            var lateral = CoasterBezierRailFrames.lateralAt(preview, t, level)
            var up = CoasterBezierRailFrames.faceUpAt(preview, t, level)
            if (lateral.lengthSqr() < 1.0E-12 || up.lengthSqr() < 1.0E-12) continue
            lateral = lateral.normalize()
            up = up.normalize()
            return LiveAnchorFrame(center, lateral, up)
        }
        return null
    }

    private fun drawCircle(
        poseStack: PoseStack,
        consumer: VertexConsumer,
        cameraPos: Vec3,
        cameraRotation: Matrix4f,
        center: Vec3,
        frame: CircleFrame,
        radius: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val crossN = WaterslideTubeMesh.crossSections()
        val degStep = 360.0 / crossN
        for (i in 0 until crossN) {
            val a0 = Math.toRadians(90.0 + i * degStep)
            val a1 = Math.toRadians(90.0 + (i + 1) * degStep)
            val p0 = circlePoint(center, frame, radius, a0)
            val p1 = circlePoint(center, frame, radius, a1)
            WaterslideEditorRenderTypes.billboardStrip(
                poseStack, consumer, cameraPos, cameraRotation, p0, p1, 0.045f, r, g, b, a
            )
        }
    }

    private fun boundaryHandleTexture(
        mc: Minecraft,
        dragging: Boolean,
        hovering: Boolean
    ): ResourceLocation {
        val ours = when {
            dragging -> WaterslideEditorRenderTypes.SECTOR_BOUNDARY_HANDLE_DRAGGING
            hovering -> WaterslideEditorRenderTypes.SECTOR_BOUNDARY_HANDLE_HOVER
            else -> WaterslideEditorRenderTypes.SECTOR_BOUNDARY_HANDLE_DEFAULT
        }
        val fallback = when {
            dragging -> EndpointHandleTextures.DRAGGING
            hovering -> EndpointHandleTextures.HOVER
            else -> EndpointHandleTextures.DEFAULT
        }
        return if (mc.resourceManager.getResource(ours).isPresent) ours else fallback
    }

    private fun circlePoint(center: Vec3, frame: CircleFrame, radius: Float, rad: Double): Vec3 =
        center
            .add(frame.lateral.scale(Math.cos(rad) * radius))
            .add(frame.up.scale(Math.sin(rad) * radius))

    private fun drawHandleTexturedQuad(
        poseStack: PoseStack,
        consumer: VertexConsumer,
        cameraPos: Vec3,
        cameraRotation: Matrix4f,
        center: Vec3
    ) {
        WaterslideEditorRenderTypes.billboardTexturedQuad(
            poseStack, consumer, cameraPos, cameraRotation, center, 0.11f
        )
    }

    fun reset() {
        clearPending(null)
        clear()
    }

    private fun clear() {
        drag = null
        animatedAngles.clear()
    }
}
