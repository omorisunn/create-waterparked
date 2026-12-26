package net.omori_sunny.create_waterparked.client.editor

import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter
import net.createmod.catnip.outliner.Outliner
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockItem
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentSite
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.content.attachment.SlideHandleDistance
import net.omori_sunny.create_waterparked.network.SlideAttachmentSelectPayload

// phase 1 of SAB placement: holding the binding-block item and hovering the
// slide shows a green preview box (the type provider's bounds); right click
// stores the position on the item (glint) for the ground placement phase 2.
@OnlyIn(Dist.CLIENT)
object SlideAttachmentPlacement {

    private const val OUTLINE_KEY = "waterparked:slide_attachment_preview"
    private const val GREEN = 0x30FF60
    private const val RED = 0xE04040

    private var lastOutlineShown = false

    /** main-hand SAB item + its type, or null */
    private fun heldSab(mc: Minecraft): Pair<ItemStack, net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType>? {
        val player = mc.player ?: return null
        val stack = player.getMainHandItem()
        val item = stack.item as? SlideAttachmentBlockItem ?: return null
        return stack to item.type()
    }

    private var sequence = 0L
    private class Pick(val packet: SlideAttachmentSelectPayload, val depth: Double, val valid: Boolean)

    private fun pick(mc: Minecraft, hand: InteractionHand, limit: Double?): Pick? {
        val player = mc.player ?: return null
        val level = mc.level ?: return null
        if (!mc.isWindowActive || mc.screen != null || player.isSpectator || player.isUsingItem) return null
        val stack = player.getItemInHand(hand)
        val type = (stack.item as? SlideAttachmentBlockItem)?.type() ?: return null
        val stored = stack.get(ModDataComponents.SLIDE_ATTACHMENT_POS)
        if (stored != null) {
            if (!player.isShiftKeyDown) return null // let vanilla place the selected host
            return Pick(SlideAttachmentSelectPayload(type.id.toString(), stored.curveA, stored.curveB, type.site,
                0f, 0f, hand, level.dimension().location(), sequence+1, 0L, true), 0.0, true)
        }
        if (player.isShiftKeyDown) return null
        val wall = WaterslideSectorEdit.pickWallAtCursor(mc) ?: return null
        val a = wall.curve.bePositions.getFirst(); val b = wall.curve.bePositions.getSecond()
        val depth = wall.depth
        if (depth > player.blockInteractionRange() + .35 || limit != null && depth > limit + .15) return null
        val t = if (type.site == SlideAttachmentSite.ENDPOINT) (if (wall.t < .5f) 0f else 1f) else wall.t
        val target = net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos(a,b,type.site,t,wall.angle)
        return Pick(SlideAttachmentSelectPayload(type.id.toString(),a,b,type.site,wall.t,wall.angle,hand,
            level.dimension().location(),sequence+1,AttachmentAccess.stamp(wall.curve),false),depth,
            siteValid(type,wall) && AttachmentAccess.resolve(level,type,target) != null)
    }

    fun candidate(g: ClientToolArbiter.Gesture): ClientToolArbiter.Candidate? {
        if (g.button != ClientToolArbiter.Button.USE) return null
        val pick = pick(Minecraft.getInstance(),g.eventHand,g.vanillaDepth) ?: return null
        return ClientToolArbiter.Candidate("attachment_place", ClientToolArbiter.Priority.DEDICATED_TOOL, pick.depth,
            if (pick.valid) ClientToolArbiter.Decision.Claim(if (pick.packet.cancel) "cancel" else "select")
            else ClientToolArbiter.Decision.Reject("create_waterparked.attachment.wrong_site"))
    }

    fun commit(g: ClientToolArbiter.Gesture): Boolean = g.button == ClientToolArbiter.Button.USE && commit(g.eventHand,g.vanillaDepth)
    private fun commit(hand: InteractionHand, limit: Double?): Boolean {
        val mc = Minecraft.getInstance()
        val pick = pick(mc,hand,limit) ?: return false
        if (!pick.valid) mc.player?.displayClientMessage(net.minecraft.network.chat.Component.translatable("create_waterparked.attachment.wrong_site"),true)
        else { sequence++; PacketDistributor.sendToServer(pick.packet) }
        return true
    }

    fun clear() {
        if (lastOutlineShown) Outliner.getInstance().remove(OUTLINE_KEY)
        lastOutlineShown = false
        SlideAttachmentPlacementLine.clear()
    }

    // ---- per-tick hover preview ----

    /** site gate result for a wall hit */
    private fun siteValid(
        type: net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType,
        wall: WaterslideSectorEdit.WallHit
    ): Boolean = when (type.site) {
        SlideAttachmentSite.INTERIOR ->
            wall.t in SlideHandleDistance.MIN_T..SlideHandleDistance.MAX_T
        SlideAttachmentSite.ENDPOINT -> wall.t < 0.2f || wall.t > 0.8f
    }

    @JvmStatic
    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val held = heldSab(mc)
        val player = mc.player
        val level = mc.level ?: return clear()
        val limit = mc.hitResult?.takeIf { it.type != net.minecraft.world.phys.HitResult.Type.MISS }?.location?.let { player?.eyePosition?.distanceTo(it) }
        val resolved = pick(mc,InteractionHand.MAIN_HAND,limit)
        var hover: Pair<net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType, WaterslideSectorEdit.WallHit>? = null
        if (held != null && player != null && resolved != null && !resolved.packet.cancel) {
            WaterslideSectorEdit.pickWallAtCursor(mc)
                ?.let { hover = held.second to it }
        }
        if (hover == null) {
            if (lastOutlineShown) {
                Outliner.getInstance().remove(OUTLINE_KEY)
                lastOutlineShown = false
            }
            return
        }
        val (type, wall) = hover!!
        val valid = resolved?.valid == true
        val ctx = SlideAttachmentGeometry.contextAt(
            level, BlockPos.ZERO, wall.curve,
            if (type.site == SlideAttachmentSite.ENDPOINT) (if (wall.t < 0.5f) 0f else 1f) else wall.t,
            wall.angle,
            CompoundTag(),
            SlideAttachmentRenderer.renderTransform(level, wall.curve.bePositions.getFirst())
        )
        val provider = type.providerFactory()
        val worldBox = SlideAttachmentGeometry.worldBounds(ctx, provider.boundingBox(ctx))
        // frogport style: green when mountable, red when the site is wrong
        Outliner.getInstance()
            .showAABB(OUTLINE_KEY, worldBox.inflate(0.02))
            .colored(if (valid) GREEN else RED)
            .lineWidth(0.0625f)
        lastOutlineShown = true
        if (valid && level.gameTime % 6L == 0L) {
            val c = worldBox.center
            level.addParticle(
                net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                c.x + (Math.random() - 0.5) * worldBox.xsize,
                c.y + (Math.random() - 0.5) * worldBox.ysize,
                c.z + (Math.random() - 0.5) * worldBox.zsize,
                0.0, 0.05, 0.0
            )
        }
    }
}
