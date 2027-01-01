package net.omori_sunny.create_waterparked.client.editor

import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
import com.simibubi.create.AllItems
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory
import net.omori_sunny.create_waterparked.content.attachment.logistics.SlideLogistics
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor

@OnlyIn(Dist.CLIENT)
object SlideAttachmentEdit {

    private var pendingRebind: SlideAttachmentPos? = null
    private var target: SlideAttachmentBlockEntity? = null
    private var binding = 0L
    private var slot = -1

    private val editingBePos: BlockPos?
        get() = SlideEditState.editingAttachmentPos()

    @JvmStatic
    fun isEditing(): Boolean = SlideEditState.isEditingAttachment()

    @JvmStatic
    fun isEditing(be: SlideAttachmentBlockEntity): Boolean = editingBe() === be

    @JvmStatic
    fun pickHitsAttachment(): Boolean {
        val mc = Minecraft.getInstance()
        if (!holdingWrench(mc)) return false
        if (mc.player?.isShiftKeyDown == true) return false
        if (isEditing() && SlideControlPointEditor.hitDepth(mc) != null) return true
        return pickAttachment(mc) != null
    }

    fun editingBe(): SlideAttachmentBlockEntity? {
        val pos = editingBePos ?: return null
        return target?.takeIf { it.blockPos == pos && it.bindingRev == binding && !it.isRemoved && it.level === Minecraft.getInstance().level }
    }

    // Only accept the very next bind of this same block after releasing its position or angle.
    // A replacement block or a bind during a drag must invalidate the edit as usual.
    fun expectRebind(pos: BlockPos, t: Float? = null, angle: Float? = null) {
        val e = editingBe()?.takeIf { it.blockPos == pos }?.entry ?: return
        val degrees = angle?.let { ((it % 360) + 360) % 360 } ?: e.angle
        pendingRebind = SlideAttachmentPos(e.curveA, e.curveB, e.site, t ?: e.t, degrees)
    }

    fun pickAttachment(mc: Minecraft) = hit(mc)?.first

    private fun base(ray: WaterparkedToolRay): SlideAttachmentBlockEntity? {
        val hit = ray.block ?: return null
        if (!ray.visible(ray.vanilla ?: return null)) return null
        val be = ray.level.getBlockEntity(hit.blockPos) as? SlideAttachmentBlockEntity ?: return null
        // The skin, filter panel and extractor mode already have wrench actions.
        if (be.isRemoved || be.entry == null || be.hasCustomMaterial()) return null
        if (PortalAttachmentBlock.modePeer(be,hit.direction) != null) return null
        be.getBehaviour(PortInventory.TYPE)?.let { port ->
            val panel = SlideLogistics.panel(be.blockState)
            if (hit.direction == panel || !port.input && hit.direction == panel.opposite) return null
        }
        return be
    }

    private fun hit(mc: Minecraft): Pair<SlideAttachmentBlockEntity,Double>? {
        val level = mc.level ?: return null
        val ray = WaterparkedToolRay.current(mc) ?: return null
        val eye = ray.eye
        val rayEnd = ray.end
        var best = base(ray)
        var bestD = (if (best != null) ray.vanilla!! else ray.limit + ToolDepthRules.EPS).let { it*it }
        for (be in SlideAttachmentClientIndex.all()) {
            if (be.isRemoved || be.level !== level) continue
            val entry = be.entry ?: continue
            val type = SlideAttachmentTypes.byTypeIdString(entry.typeId) ?: continue
            // There is no solid model to pick in a portal's opening.
            if (type === ModSlideAttachments.PORTAL) continue
            val ctx = SlideAttachmentGeometry.resolve(level,entry.curveA,entry.curveB,entry.t,entry.angle,be.blockPos,entry.data,
                SlideAttachmentRenderer.renderTransform(level,entry.curveA))?.context ?: continue
            val (x,y,z) = SlideAttachmentGeometry.basis(ctx)
            fun local(p:Vec3):Vec3 { val v=p.subtract(ctx.position); return Vec3(v.dot(x),v.dot(y),v.dot(z)) }
            val a=local(eye); val b=local(rayEnd)
            val provider=type.providerFactory()
            val bounds = provider.boundingBox(ctx).inflate(.05)
            if (!bounds.contains(a) && bounds.clip(a,b).isEmpty) continue
            val d = pickParts(provider.parts(ctx), a, b)
            if (d < bestD) {
                bestD = d
                best = be
            }
        }
        return best?.let { it to kotlin.math.sqrt(bestD) }
    }

    // A band can surround the entire player. Its empty centre must not capture a wrench.
    private fun pickParts(parts: List<SlideAttachmentModelProvider.Part>, a: Vec3, b: Vec3): Double {
        val ray = b.subtract(a)
        var nearest = Double.POSITIVE_INFINITY
        fun box(bounds: AABB, eye: Vec3, end: Vec3) {
            val hit = bounds.clip(eye,end).orElse(null) ?: return
            nearest = minOf(nearest,eye.distanceToSqr(hit))
        }
        fun triangle(p: Vec3, q: Vec3, r: Vec3) {
            val e = q.subtract(p); val f = r.subtract(p)
            val h = ray.cross(f); val det = e.dot(h)
            if (kotlin.math.abs(det) < 1e-10) return
            val s = a.subtract(p); val u = s.dot(h) / det
            if (u !in 0.0..1.0) return
            val k = s.cross(e); val v = ray.dot(k) / det
            if (v < 0.0 || u + v > 1.0) return
            val t = f.dot(k) / det
            if (t in 0.0..1.0) nearest = minOf(nearest,t*t*ray.lengthSqr())
        }
        fun quad(q: SlideAttachmentModelProvider.Quad) {
            val p = Vec3(q.x0,q.y0,q.z0); val r = Vec3(q.x2,q.y2,q.z2)
            triangle(p, Vec3(q.x1,q.y1,q.z1), r)
            triangle(p, r, Vec3(q.x3,q.y3,q.z3))
        }
        for (part in parts) when (part) {
            is SlideAttachmentModelProvider.TiledPart -> part.quads.forEach(::quad)
            is SlideAttachmentModelProvider.PolygonPart -> part.quads.forEach(::quad)
            is SlideAttachmentModelProvider.BoxPart -> box(AABB.ofSize(Vec3(part.cx,part.cy,part.cz),part.sizeX,part.sizeY,part.sizeZ),a,b)
            is SlideAttachmentModelProvider.ModelPart -> {
                // Both port nozzles share the same 10 x 6 x 10 voxel flange envelope.
                val angle = Math.toRadians(-part.rollDeg)
                val c = kotlin.math.cos(angle); val s = kotlin.math.sin(angle)
                fun unroll(p: Vec3): Vec3 {
                    val v = p.subtract(part.offsetX,part.offsetY,part.offsetZ)
                    return Vec3(c*v.x-s*v.y,s*v.x+c*v.y,v.z)
                }
                box(AABB(.1875,0.0,.1875,.8125,.375,.8125),unroll(a),unroll(b))
            }
        }
        return nearest
    }

    internal fun resolveCurve(
        level: net.minecraft.world.level.Level,
        curveA: BlockPos,
        curveB: BlockPos
    ): com.simibubi.create.content.trains.track.BezierConnection? {
        val anchor = level.getBlockEntity(curveA)
            as? net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
            ?: return null
        val raw = anchor.anchorPeerCurvesView[curveB.immutable()] ?: return null
        return if (raw.isPrimary) raw else raw.secondary()
    }

    private fun holdingWrench(mc: Minecraft): Boolean {
        val player = mc.player ?: return false
        return AllItems.WRENCH.isIn(player.mainHandItem)
    }

    // any control point belonging to the slide itself owns the click while it is dragged
    @JvmStatic
    fun slideDragging(): Boolean =
        WaterslideRadiusEdit.isDragging() ||
            WaterslideSectorEdit.isDraggingControlPoint() ||
            dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager.isDraggingHandle()

    // the press that starts a slide drag happens before that drag is registered, so hover counts too
    @JvmStatic
    fun slideOwnsClick(mc: Minecraft): Boolean =
        slideDragging() || WaterparkedToolArbiter.libraryOwner() || WaterparkedToolArbiter.hover(mc) != null

    private fun tryEnter(mc: Minecraft): Boolean {
        if (slideDragging()) return false
        val be = pickAttachment(mc) ?: return false
        if (isEditing(be)) return true
        if (SlideControlPointEditor.anyDragging()) return false
        if (isEditing()) exit()
        if (SlideAttachmentEditorRegistry.editorFor(be) == null) return false
        if (!SlideEditState.enterAttachment(be.blockPos)) { SlideAttachmentEditorRegistry.discard(be.blockPos); return false }
        target = be; binding = be.bindingRev; slot = mc.player?.inventory?.selected ?: -1
        return true
    }
    fun toggle(mc: Minecraft) { if (editingBePos == null) tryEnter(mc) }
    fun exit() {
        target?.let { SlideAttachmentEditorRegistry.discard(it.blockPos) }
        target = null; slot = -1; pendingRebind = null
        SlideEditState.exitAttachment()
    }

    @JvmStatic
    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        if (!SlideEditState.isEditingAttachment()) { if (target != null) exit(); return }
        val be = target ?: return exit()
        if (be.bindingRev != binding) {
            val e = be.entry ?: return exit()
            if (be.bindingRev != binding + 1 || SlideControlPointEditor.anyDragging() ||
                pendingRebind != SlideAttachmentPos(e.curveA, e.curveB, e.site, e.t, e.angle)) return exit()
            binding = be.bindingRev
            pendingRebind = null
        }
        // The base may be several chunks from its mount. Keep the handles while walking
        // over to them, without picking every attachment mesh on every idle tick.
        if (!holdingWrench(mc) || editingBe() == null || !WaterparkedToolArbiter.available(mc) ||
            mc.player?.inventory?.selected != slot) exit()
    }

    private fun resolve(mc: Minecraft, shift: Boolean, limit: Double?, seq: Long): ClientToolArbiter.Candidate? {
        if (!holdingWrench(mc) || mc.screen != null || !mc.isWindowActive || mc.player?.isSpectator != false) return null
        if (shift && isEditing()) return ClientToolArbiter.Candidate("attachment_edit", ClientToolArbiter.Priority.UI_OR_MODE,0.0,ClientToolArbiter.Decision.Claim("exit"))
        if (shift || slideDragging()) return null
        if (isEditing()) SlideControlPointEditor.hitDepth(mc)?.let { depth ->
            if (limit != null && depth > limit + .05) return null
            return ClientToolArbiter.Candidate("attachment_edit", ClientToolArbiter.Priority.CAPTURED_HANDLE, depth, ClientToolArbiter.Decision.Drag(seq))
        }
        val (_,depth) = hit(mc) ?: return null
        if (limit != null && depth > limit + .05) return null
        return ClientToolArbiter.Candidate("attachment_edit",ClientToolArbiter.Priority.DEDICATED_TOOL,depth,ClientToolArbiter.Decision.Claim("enter"))
    }
    fun candidate(g: ClientToolArbiter.Gesture): ClientToolArbiter.Candidate? =
        if (g.button == ClientToolArbiter.Button.USE && g.eventHand == net.minecraft.world.InteractionHand.MAIN_HAND)
            resolve(Minecraft.getInstance(),g.shift,g.vanillaDepth,g.seq) else null
    fun commit(g: ClientToolArbiter.Gesture): Boolean = candidate(g)?.let { perform(it) } ?: false
    private fun perform(candidate: ClientToolArbiter.Candidate): Boolean {
        val mc = Minecraft.getInstance()
        if (candidate.decision is ClientToolArbiter.Decision.Drag) return SlideControlPointEditor.press(mc)
        if (candidate.decision == ClientToolArbiter.Decision.Claim("exit")) { exit(); return true }
        return tryEnter(mc)
    }

}
