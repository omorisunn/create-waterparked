package net.omori_sunny.create_waterparked.client.editor

import com.simibubi.create.AllItems
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockItem
import dev.silvergold.simulatedcoasters.SimulatedCoasters
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.*
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.InputEvent
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.client.attachment.GrabBarHoldClient
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
import net.omori_sunny.create_waterparked.client.editor.pliers.BrassPliersEditor
import net.omori_sunny.create_waterparked.client.editor.pliers.PliersRadialOverlay
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.*
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.network.SlideEditStamp
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload
import net.omori_sunny.create_waterparked.network.WaterslideSectorEditPayload

/** Only this listener commits a use gesture. Attack, pick block and unclaimed uses stay vanilla. */
object WaterparkedToolArbiter : ClientToolArbiter {
    private var sequence = 0L
    private var held = false
    private var capture: Gesture? = null
    private class Drag(val session: HandleSession, val handle: SlideHandle, val library: Boolean, val anchor: BlockPos) {
        // Coasters switches to the other end when grabbing its tangent.
        val endpoint = handle.endpoint(anchor)
    }
    private val use = HandleUse<Drag>()
    private var cancelPending = false
    private const val COASTER_NAMESPACE = SimulatedCoasters.MOD_ID

    override fun resolve(gesture: Gesture, candidates: List<Candidate>): Candidate? = ToolDepthRules.winner(
        minOf(gesture.eye.distanceTo(gesture.rayEnd), gesture.vanillaDepth ?: Double.MAX_VALUE), candidates)

    private fun canEdit(mc: Minecraft): Boolean {
        val p = mc.player ?: return false
        val level = mc.level ?: return false
        if (!level.isClientSide || p.level() !== level || !mc.isWindowActive || mc.screen != null || p.isSpectator ||
            !p.isAlive || p.isUsingItem || p.isPassenger || SlideClientSession.isSliding() || GrabBarHoldClient.isHolding(p.id)) return false
        return true
    }

    internal fun available(mc: Minecraft): Boolean {
        if (!canEdit(mc)) return false
        val level = mc.level ?: return false
        // Crossing another object changes the hover, not an existing capture.
        if (use.owner != null || WaterslideRadiusEdit.isDragging() || WaterslideSectorEdit.isDraggingControlPoint() ||
            BrassPliersEditor.isDragging()) return true
        // A native coaster edit session is never a slide session, even with an old Sable fallback.
        BezierHandleEditMode.getActiveAnchor()?.let { if (level.getBlockEntity(it) !is WaterslideAnchorBlockEntity) return false }
        when (val hit = mc.hitResult) {
            is EntityHitResult -> if (BuiltInRegistries.ENTITY_TYPE.getKey(hit.entity.type).namespace == COASTER_NAMESPACE) return false
            is BlockHitResult -> if (hit.type == HitResult.Type.BLOCK) {
                val be = level.getBlockEntity(hit.blockPos)
                if (be is CoasterAnchorpointBlockEntity && be !is WaterslideAnchorBlockEntity ||
                    BuiltInRegistries.BLOCK.getKey(level.getBlockState(hit.blockPos).block).namespace == COASTER_NAMESPACE) return false
            }
        }
        return true
    }

    internal fun material(stack: ItemStack): Boolean {
        val item = stack.item as? BlockItem ?: return false
        return item !is ClipboardBlockItem && item !is SlideAttachmentBlockItem && item.block !is EntityBlock &&
            BuiltInRegistries.ITEM.getKey(item).namespace != COASTER_NAMESPACE &&
            !stack.has(DataComponents.BLOCK_ENTITY_DATA) && !stack.has(DataComponents.CONTAINER)
    }

    internal fun handleDepth(mc: Minecraft, tip: Vec3, radius: Double): Double? {
        val ray = WaterparkedToolRay.current(mc) ?: return null
        return ToolDepthRules.handleDepth(ray.eye, ray.end, tip, radius, ray.limit)
    }

    @JvmStatic fun slideSession(mc: Minecraft): Boolean = BezierHandleEditMode.getActiveAnchor()?.let {
        mc.level?.getBlockEntity(it) is WaterslideAnchorBlockEntity
    } == true

    internal fun hover(mc: Minecraft): SlideHandle? {
        if (cancelPending || !use.canGrab || capture != null || SlideEditState.isEditingAttachment()) return null
        if (mc.level?.let(SubLevelEditFocus::activeAnchor) == null) return null
        val stack = mc.player?.mainHandItem ?: return null
        if (!AllItems.WRENCH.isIn(stack) && stack.item !== ModItems.BRASS_PLIER) return null
        val result = pick(mc, InteractionHand.MAIN_HAND, fresh = false, handleOnly = true) ?: return null
        return result.ray.handle?.handle.takeIf { result.winner.owner == "slide_handle" }
    }

    @JvmStatic @JvmName("libraryPick")
    internal fun libraryPick(mc: Minecraft): SlideHandle? = use.owner?.let { if (it.library) it.handle else null }
        ?: hover(mc)

    @JvmStatic fun libraryOwner() = use.owner?.library == true

    @JvmStatic fun releasePacket(mc: Minecraft, packet: CustomPacketPayload, library: Boolean): CustomPacketPayload? {
        val slide = !library || slideSession(mc)
        val drag = if (slide) use.takeRelease()?.takeIf { it.library == library } else null
        val stamp = drag?.session?.let { SlideEditStamp(it.space, it.revision) }
        return SlideHandles.forRelease(slide, drag?.handle, stamp, packet)
    }

    @JvmStatic @JvmOverloads fun invalid(mc: Minecraft, reason: SlideEditFailure = SlideEditFailure.INVALID) {
        mc.player?.displayClientMessage(Component.translatable(reason.key)
            .withStyle(net.minecraft.ChatFormatting.RED), true)
    }

    private data class Pick(val ray: WaterparkedToolRay, val gesture: Gesture, val winner: Candidate)

    private fun pick(mc: Minecraft, hand: InteractionHand, fresh: Boolean, handleOnly: Boolean = false): Pick? {
        if (!available(mc)) return null
        val p = mc.player ?: return null
        val main = hand == InteractionHand.MAIN_HAND
        if (!main && !p.mainHandItem.isEmpty) return null
        val stack = p.getItemInHand(hand)
        if (stack.isEmpty) return null
        val item = stack.item
        if (BuiltInRegistries.ITEM.getKey(item).namespace == COASTER_NAMESPACE) return null
        val wrench = AllItems.WRENCH.isIn(stack)
        val block = material(stack)
        if (item === ModItems.BRASS_PLIER && PliersRadialOverlay.active(mc)) return null
        if (!block && !wrench && item !is AxeItem && item !is DyeItem && item !is SlideAttachmentBlockItem &&
            !(main && (item is ClipboardBlockItem || item === ModItems.SLIDE_SKETCH || item === ModItems.BRASS_PLIER))) return null
        val ray = WaterparkedToolRay.current(mc,fresh) ?: return null
        val handle = if (main && !cancelPending && use.canGrab && capture == null && !SlideEditState.isEditingAttachment() &&
            (wrench || BrassPliersEditor.isSession(mc))) ray.handle else null
        if (handleOnly && handle == null) return null
        val epoch = WaterFlowSimulation.currentEpoch()
        val g = Gesture(sequence+1,Button.USE,hand,p.inventory.selected,System.identityHashCode(stack).toLong(),epoch,
            FlowSpaceKey.Main(epoch,ray.level.dimension().location()),ray.eye,ray.end,ray.vanilla,p.isShiftKeyDown,
            Screen.hasControlDown(),Screen.hasAltDown())
        val choices = mutableListOf<Candidate>()
        fun claim(owner: String, depth: Double?, priority: Priority = Priority.DEDICATED_TOOL) {
            if (depth != null) choices += Candidate(owner,priority,depth,Decision.Claim(owner))
        }
        // Only an incident tube is see-through for its own handles. Do not widen ray.limit
        // for ordinary placement, supports, attachments or other tools.
        val wall = ray.surface()
        val anchor = ray.block?.blockPos?.takeIf { ray.visible(ray.vanilla ?: ray.length) && ray.level.getBlockEntity(it) is WaterslideAnchorBlockEntity }
        if (item is SlideAttachmentBlockItem) SlideAttachmentPlacement.candidate(g)?.let(choices::add)
        if (wrench || block || item is AxeItem) WaterslideSupportEdit.candidate(ray,g)?.let(choices::add)
        if (item is DyeItem || item is AxeItem && g.shift) claim("sector",wall?.depth)
        if (main) {
            when {
                item is ClipboardBlockItem -> if (stack.has(ModDataComponents.SLIDE_PASTE_LINE))
                    claim("paste",if (g.shift) 0.0 else wall?.depth,Priority.UI_OR_MODE) else claim("copy",wall?.depth)
                item === ModItems.SLIDE_SKETCH -> claim("sketch",wall?.depth)
                item === ModItems.BRASS_PLIER && handle == null -> {
                    claim("pliers",if (anchor != null) ray.vanilla else wall?.depth)
                }
                wrench -> {
                    SlideAttachmentEdit.candidate(g)?.let(choices::add)
                }
            }
            if (!g.shift && (wrench || item is AxeItem)) {
                val ghost = WaterslideGhostPlacement.candidate(mc)
                claim("ghost",ghost?.worldSurface?.distanceTo(ray.eye),Priority.VALID_COMBO)
            }
            if (!g.shift && (item is AxeItem || block)) {
                val pending = WaterslideSectorEdit.pendingFor(p)
                val pos = anchor ?: pending
                if (pos != null && (item !is BlockItem || Block.isShapeFullBlock(item.block.defaultBlockState().getShape(ray.level,pos)))) {
                    if (anchor != null) claim("add_anchor",ray.vanilla,Priority.BUILDING_MATERIAL)
                    else if (pending != null) claim("add_wall",wall?.depth,Priority.UI_OR_MODE)
                }
            }
        }
        choices.removeAll { !ray.visible(it.depth) }
        if (handle != null) choices += Candidate("slide_handle", Priority.CAPTURED_HANDLE, handle.depth, Decision.Drag(g.seq))
        val winner = resolve(g,choices) ?: return null
        return Pick(ray,g,winner)
    }

    internal fun supportPreview(fresh: Boolean): Pair<WaterparkedToolRay,InteractionHand>? {
        val mc = Minecraft.getInstance()
        val p = mc.player ?: return null
        val hand = if (p.mainHandItem.isEmpty) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
        val stack = p.getItemInHand(hand)
        if (!AllItems.WRENCH.isIn(stack) && stack.item !is AxeItem && !material(stack)) return null
        val result = pick(mc,hand,fresh) ?: return null
        return if (result.winner.owner == "support") result.ray to hand else null
    }

    fun onInput(event: InputEvent.InteractionKeyMappingTriggered) {
        if (event.isCanceled || !event.isUseItem) return
        val mc = Minecraft.getInstance()
        if (cancelPending || use.blocked || slideSession(mc) && BezierHandleDragManager.isDraggingHandle()) {
            event.setCanceled(true)
            event.setSwingHand(false)
            return
        }
        if (!available(mc)) return
        if (held) {
            if (capture?.let { it.eventHand == event.hand && sameTool(mc,it) } == true) {
                event.setCanceled(true)
                event.setSwingHand(false)
            }
            return
        }
        val (ray,g,winner) = pick(mc,event.hand,true) ?: run {
            if (event.hand == InteractionHand.MAIN_HAND && mc.level?.let(SubLevelEditFocus::isActive) == true) {
                val stack = mc.player?.mainHandItem ?: return
                if (AllItems.WRENCH.isIn(stack) || stack.item === ModItems.BRASS_PLIER) use.missPress()
            }
            return
        }
        val decision = winner.decision
        val committed = if (decision is Decision.Reject) {
            mc.player?.displayClientMessage(Component.translatable(decision.reason),true)
            true
        } else when (winner.owner) {
            "attachment_place" -> SlideAttachmentPlacement.commit(g)
            "attachment_edit" -> SlideAttachmentEdit.commit(g)
            "support" -> WaterslideSupportEdit.commit(ray,g)
            "slide_handle" -> beginHandle(mc, g, ray)
            "ghost" -> WaterslideGhostPlacement.commit(mc)
            "sector" -> WaterslideSectorEdit.commitWall(mc,g.eventHand)
            "add_anchor" -> WaterslideSectorEdit.commitAdd(mc,ray.block?.blockPos,null)
            "add_wall" -> WaterslideSectorEdit.commitAdd(mc,null,ray.surface())
            else -> {
                when (winner.owner) {
                    "copy" -> SlideClipboardCopy.onUseItemKey(event)
                    "paste" -> WaterslideClipboardPaste.onUseItemKey(event)
                    "sketch" -> SlideSketchApply.onUseItemKey(event)
                    "pliers" -> BrassPliersEditor.onUseItemKey(event)
                }
                event.isCanceled
            }
        }
        if (!committed) return
        if (!event.isCanceled) {
            event.setCanceled(true)
            event.setSwingHand(decision is Decision.Claim)
        }
        sequence = g.seq
        held = true
        if (winner.owner != "slide_handle") capture = g
    }

    private fun stampAt(level: Level, handle: SlideHandle, endpoint: BlockPos): SlideEditStamp? =
        if (handle is SlideHandle.Sector) {
            val (a, b) = handle.point.key
            WaterslideSectorEditPayload.capture(level, BlockPos.of(a), BlockPos.of(b))
        } else WaterslideHandleEditPayload.capture(level, endpoint, handle is SlideHandle.Tangent)

    private fun beginHandle(mc: Minecraft, g: Gesture, ray: WaterparkedToolRay): Boolean {
        val handle = ray.handle?.handle ?: return false
        val anchor = ray.editAnchor ?: return false
        val endpoint = handle.endpoint(anchor)
        val stamp = stampAt(ray.level, handle, endpoint)
        if (stamp == null) {
            use.rejectPress()
            invalid(mc, missingOrSpace(ray.level, endpoint))
            return true
        }
        val pliers = BrassPliersEditor.holdsPlier(mc)
        val library = handle.isLibrary(pliers)
        val session = HandleSession(g.slot, g.stackId, g.session, stamp.space, stamp.revision)
        if (!use.begin(Drag(session, handle, library, anchor))) return true
        val started = when {
            library -> true // The original press and release edges stay in Coasters.clientTick.
            handle is SlideHandle.Sector -> WaterslideSectorEdit.press(mc, handle.point)
            pliers -> BrassPliersEditor.press(mc, handle)
            handle is SlideHandle.Radius -> WaterslideRadiusEdit.press(mc)
            else -> false
        }
        if (!started) {
            use.tick(mc.options.keyUse.isDown, false)
            invalid(mc)
        }
        return true
    }

    private fun missingOrSpace(level: Level, anchor: BlockPos): SlideEditFailure {
        val be = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity ?: return SlideEditFailure.MISSING
        val space = SlideSpace.ofLevelAndSub(level, anchor)
        return if (be.anchorPeerCurvesView.keys.any { level.getBlockEntity(it) is WaterslideAnchorBlockEntity &&
                SlideSpace.ofLevelAndSub(level, it) != space }) SlideEditFailure.SPACE else SlideEditFailure.MISSING
    }

    /** Called at the head of Coasters.clientTick, after edit mode has processed focus changes. */
    @JvmStatic fun tickHandle(mc: Minecraft): Boolean {
        if (cancelPending) {
            cancelPending = false
            use.tick(mc.options.keyUse.isDown, false)
            return true
        }
        val drag = use.owner
        val down = mc.options.keyUse.isDown
        if (drag == null) {
            use.tick(down, false)
            return false
        }
        val level = mc.level
        val player = mc.player
        var current: HandleSession? = null
        if (level != null && player != null && canEdit(mc) && !PliersRadialOverlay.active(mc)) {
            val anchor = SubLevelEditFocus.activeAnchor(level)
            if (anchor == drag.anchor || drag.library && anchor == drag.endpoint) {
                val stamp = stampAt(level, drag.handle, drag.endpoint)
                if (stamp == null) invalid(mc, missingOrSpace(level, drag.endpoint)) else {
                    current = HandleSession(player.inventory.selected, System.identityHashCode(player.mainHandItem).toLong(),
                        WaterFlowSimulation.currentEpoch(), stamp.space, stamp.revision)
                    if (stamp.space != drag.session.space) invalid(mc, SlideEditFailure.SPACE)
                    else if (stamp.revision != drag.session.revision) invalid(mc, SlideEditFailure.STALE)
                }
            } else if (level.getBlockEntity(drag.anchor) !is WaterslideAnchorBlockEntity) invalid(mc, SlideEditFailure.MISSING)
        }
        if (use.tick(down, current == drag.session) == HandleUse.Edge.CANCEL) {
            cancelCapture()
            return true
        }
        return false
    }

    private fun releaseUse() {
        held = false
        use.keyReleased()
    }

    fun onMouse(event: InputEvent.MouseButton.Post) {
        if (event.action == 0 && Minecraft.getInstance().options.keyUse.matchesMouse(event.button)) releaseUse()
    }
    fun onKey(event: InputEvent.Key) {
        if (event.action == 0 && Minecraft.getInstance().options.keyUse.matches(event.key,event.scanCode)) releaseUse()
    }

    private fun sameTool(mc: Minecraft, g: Gesture): Boolean {
        val p = mc.player ?: return false
        return p.inventory.selected == g.slot && System.identityHashCode(p.getItemInHand(g.eventHand)).toLong() == g.stackId &&
            g.session == WaterFlowSimulation.currentEpoch() && g.space.dimension == p.level().dimension().location()
    }

    fun tick() {
        WaterparkedToolRay.reset()
        val mc = Minecraft.getInstance()
        if (!mc.options.keyUse.isDown) held = false
        val g = capture ?: return
        if (!available(mc) || !sameTool(mc,g)) {
            cancelCapture()
        } else if (!held) capture = null
    }

    private fun cancelCapture() {
        capture = null
        WaterslideRadiusEdit.clear()
        WaterslideSectorEdit.reset()
        BrassPliersEditor.reset()
        if (SlideControlPointEditor.anyDragging()) SlideAttachmentEdit.exit()
        WaterslideGhostPlacement.clear()
    }

    fun clear() {
        val mc = Minecraft.getInstance()
        if (libraryOwner()) cancelPending = true
        use.tick(mc.options.keyUse.isDown, false)
        cancelCapture()
        held = mc.options.keyUse.isDown
        WaterparkedToolRay.reset()
        WaterslideSupportEdit.clear()
        WaterslideClipboardPaste.reset()
        WaterslideHotbarSync.reset()
        SlideAttachmentPlacement.clear()
        SlideAttachmentEdit.exit()
        SubLevelEditFocus.clear()
        PliersRadialOverlay.reset()
    }
}
