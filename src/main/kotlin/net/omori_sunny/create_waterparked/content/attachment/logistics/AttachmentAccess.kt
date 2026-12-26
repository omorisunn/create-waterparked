package net.omori_sunny.create_waterparked.content.attachment.logistics

import net.omori_sunny.create_waterparked.content.attachment.*

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.waterslide.*
import java.util.WeakHashMap

/** A foil is a UI hint, never an authorization to place a host. */
object AttachmentAccess {
    private class Selection(val level: ServerLevel, val stack: ItemStack, val hand: InteractionHand,
                            val slot: Int, val target: SlideAttachmentPos, val curve: BezierConnection,
                            val stamp: Long, val expiry: Long)
    private val selected = WeakHashMap<ServerPlayer, Selection>()
    private val sequences = WeakHashMap<ServerPlayer, Long>()
    fun clear() { selected.clear(); sequences.clear() }
    fun expire(level: ServerLevel) {
        selected.entries.removeIf { (player, ticket) ->
            if (ticket.level !== level) return@removeIf false
            val expired = player.level() !== level || player.isRemoved || ticket.expiry < level.gameTime ||
                player.inventory.selected != ticket.slot || player.getItemInHand(ticket.hand) !== ticket.stack
            if (expired) ticket.stack.remove(ModDataComponents.SLIDE_ATTACHMENT_POS)
            expired
        }
    }

    fun stamp(curve: BezierConnection): Long {
        var hash = 17L
        for (i in 0..4) {
            val p = curve.getPosition(i / 4.0)
            for (v in doubleArrayOf(p.x, p.y, p.z)) hash = 31 * hash + kotlin.math.round(v * 1024).toLong()
        }
        return hash
    }

    fun canEdit(player: ServerPlayer, level: ServerLevel, pos: BlockPos) =
        player.isAlive && !player.isSpectator && player.mayBuild() && player.level() === level &&
            level.isLoaded(pos) && level.worldBorder.isWithinBounds(pos) && level.mayInteract(player, pos)

    fun visible(player: ServerPlayer, level: ServerLevel, anchor: BlockPos, plot: Vec3, aim: Boolean): Boolean {
        val target = Sable.HELPER.getContaining(level, anchor)?.logicalPose()?.transformPosition(plot) ?: plot
        val eye = player.eyePosition; val d = target.subtract(eye)
        if (!d.lengthSqr().isFinite() || d.length() > player.blockInteractionRange() + .35) return false
        if (aim) {
            val ray = player.getViewVector(1f)
            if (d.dot(ray) < 0 || d.cross(ray).length() > .45) return false
        }
        val clip = level.clip(ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
        return clip.type == HitResult.Type.MISS || clip.location.distanceTo(target) < .35
    }

    fun resolve(level: Level, type: SlideAttachmentType, pos: SlideAttachmentPos, host: BlockPos? = null,
                except: SlideAttachmentBlockEntity? = null): SlideAttachmentGeometry.Resolved? {
        if (pos.site != type.site || pos.curveA == pos.curveB || !pos.angle.isFinite()) return null
        val endpoint = pos.site == SlideAttachmentSite.ENDPOINT
        if (endpoint && pos.t != 0f && pos.t != 1f || !endpoint && pos.t !in SlideHandleDistance.MIN_T..SlideHandleDistance.MAX_T) return null
        if (!level.isLoaded(pos.curveA) || !level.isLoaded(pos.curveB)) return null
        val sub = Sable.HELPER.getContaining(level, pos.curveA)
        if (Sable.HELPER.getContaining(level, pos.curveB) !== sub) return null
        if (host != null && (!level.isLoaded(host) || Sable.HELPER.getContaining(level, host) !== sub)) return null
        val peer = level.getBlockEntity(pos.curveB) as? WaterslideAnchorBlockEntity ?: return null
        if (pos.curveA !in peer.anchorPeerCurvesView) return null
        val r = SlideAttachmentGeometry.resolve(level,pos.curveA,pos.curveB,pos.t,pos.angle,host ?: pos.curveA) ?: return null
        if (r.curve.bePositions.getFirst() != pos.curveA || r.curve.bePositions.getSecond() != pos.curveB) return null
        if (type === ModSlideAttachments.CROSS_BLADE && !net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeModelProvider.fits(r.context)) return null
        val config = r.context.sectorConfig
        if (config != null && WaterslideSectorLayout.sectorAt(WaterslideSectorLayout.place(config),pos.angle)?.sector?.material != SectorMaterial.BLOCK) return null
        if (host != null && Vec3.atCenterOf(host).distanceTo(r.context.position) > type.maxHostDistance) return null
        if (endpoint) {
            if (except == null && type === ModSlideAttachments.GRAB_BAR &&
                net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarAttachment.chord(r.context, 0.0) == null) return null
            val anchor = if (pos.t == 0f) r.anchor else peer
            if (anchor.anchorPeerCurvesView.size != 1) return null
            if (level is ServerLevel && SlideAttachmentManager.onEdge(level,pos.curveA,pos.curveB).any {
                    it !== except && !it.isRemoved && it.entry?.site == pos.site && it.entry?.t == pos.t
                }) return null
        }
        return r
    }

    fun select(player: ServerPlayer, hand: InteractionHand, type: SlideAttachmentType, point: SlideAttachmentPos,
               seq: Long, rawT: Float, shape: Long, cancel: Boolean) {
        val level = player.serverLevel(); val stack = player.getItemInHand(hand)
        if ((stack.item as? SlideAttachmentBlockItem)?.type() !== type || seq <= (sequences[player] ?: Long.MIN_VALUE)) return
        sequences[player] = seq
        if (cancel) { forget(player); stack.remove(ModDataComponents.SLIDE_ATTACHMENT_POS); return }
        if (!canEdit(player,level,point.curveA) || !canEdit(player,level,point.curveB)) return
        val r = resolve(level,type,point) ?: return
        if (stamp(r.curve) != shape) return
        val hit = SlideAttachmentGeometry.contextAt(level, point.curveA, r.curve, rawT, point.angle)
        if (!visible(player,level,point.curveA,hit.position,true)) return
        forget(player)
        selected[player] = Selection(level,stack,hand,player.inventory.selected,point,r.curve,shape,level.gameTime+600)
        stack.set(ModDataComponents.SLIDE_ATTACHMENT_POS, point)
    }

    fun valid(player: ServerPlayer, hand: InteractionHand, point: SlideAttachmentPos, type: SlideAttachmentType, host: BlockPos): Boolean {
        val ticket = selected[player] ?: return false
        val level = player.serverLevel()
        if (level !== ticket.level || ticket.expiry < level.gameTime || ticket.hand != hand || ticket.slot != player.inventory.selected ||
            ticket.stack !== player.getItemInHand(hand) || point != ticket.target || !canEdit(player,level,host) ||
            !canEdit(player,level,point.curveA) || !canEdit(player,level,point.curveB)) return false
        val r = resolve(level,type,point,host) ?: return false
        return stamp(r.curve) == ticket.stamp && r.curve === ticket.curve
    }
    fun forget(player: ServerPlayer) { selected.remove(player)?.stack?.remove(ModDataComponents.SLIDE_ATTACHMENT_POS) }
}
