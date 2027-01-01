package net.omori_sunny.create_waterparked.client.editor

import com.simibubi.create.content.logistics.packagePort.PackagePortTargetSelectionHandler
import net.createmod.catnip.outliner.Outliner
import net.createmod.catnip.theme.Color
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentRenderer
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockItem
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents

@OnlyIn(Dist.CLIENT)
object SlideAttachmentPlacementLine {

    private const val KEY = "create_waterparked:attachment_site"

    private const val FACE_KEY = "create_waterparked:attachment_face"

    private val VALID = Color(0x9EDE73)
    private val INVALID = Color(0xFF7171)
    private val OUT_OF_VIEW = Color(0xE9B857)

    // The server keeps the selection ticket. Only remember where to draw
    // its endpoints if the client stops tracking the original chunk.
    private class Mount(val type: SlideAttachmentType, val pos: SlideAttachmentPos, val wall: Vec3, val target: Vec3)
    private var lastMount: Mount? = null

    private var shown = false
    private var faceShown = false

    @JvmStatic
    fun onClientTick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return clear()
        val level = mc.level ?: return clear()
        if (mc.screen != null || !mc.isWindowActive || player.isSpectator) return clear()
        val stack = player.mainHandItem
        val item = stack.item as? SlideAttachmentBlockItem
        val pos = if (item == null) null else stack.get(ModDataComponents.SLIDE_ATTACHMENT_POS)
        if (item == null || pos == null || player.isShiftKeyDown) {
            clear()
            return
        }
        val type = item.type()
        val loaded = level.isLoaded(pos.curveA) && level.isLoaded(pos.curveB)
        val cache = lastMount?.takeIf { it.type === type && it.pos == pos }
        val hit = (mc.hitResult as? BlockHitResult)?.takeUnless { it.type == HitResult.Type.MISS }
        if (hit == null && cache != null) return hide()
        val context = hit?.let { net.minecraft.world.item.context.BlockPlaceContext(
            player,net.minecraft.world.InteractionHand.MAIN_HAND,stack,it) }
        val landing = context?.clickedPos
        val target: Vec3
        val color: Color
        if (loaded) {
            val valid = AttachmentAccess.resolve(level,type,pos,landing)
            val site = valid ?: AttachmentAccess.resolve(level,type,pos) ?: return clear()
            val transform = SlideAttachmentRenderer.renderTransform(level,pos.curveA)
            val wall = site.context.position
            val local = if (type === ModSlideAttachments.PORTAL) site.center else wall
            target = transform?.point?.invoke(local) ?: local
            // A moving sublevel can invalidate the last world position at any time.
            lastMount = if (transform != null) null else cache?.takeIf {
                it.wall == wall && it.target == target
            } ?: Mount(type,pos,wall,target)
            color = if (valid != null && context?.canPlace() == true) VALID else INVALID
        } else {
            if (cache == null || landing == null) return clear()
            target = cache.target
            color = if (context.canPlace() && AttachmentAccess.withinRange(type,landing,cache.wall))
                OUT_OF_VIEW else INVALID
        }
        if (hit == null || landing == null) return hide()
        Outliner.getInstance()
            .chaseAABB(KEY, AABB(target, target))
            .colored(color)
            .lineWidth(1 / 16f)
            .disableLineNormals()
        shown = true
        Outliner.getInstance()
            .chaseAABB(FACE_KEY, faceOutline(hit))
            .colored(color)
            .lineWidth(1 / 16f)
            .disableLineNormals()
        faceShown = true
        PackagePortTargetSelectionHandler.animateConnection(mc, Vec3.atBottomCenterOf(landing), target, color)
    }

    private fun faceOutline(hit: BlockHitResult): AABB {
        val box = AABB(hit.blockPos)
        return when (hit.direction) {
            Direction.DOWN -> box.contract(0.0, 1.0, 0.0).deflate(0.125, 0.0, 0.125)
            Direction.UP -> box.contract(0.0, -1.0, 0.0).deflate(0.125, 0.0, 0.125)
            Direction.NORTH -> box.contract(0.0, 0.0, 1.0).deflate(0.125, 0.125, 0.0)
            Direction.SOUTH -> box.contract(0.0, 0.0, -1.0).deflate(0.125, 0.125, 0.0)
            Direction.WEST -> box.contract(1.0, 0.0, 0.0).deflate(0.0, 0.125, 0.125)
            Direction.EAST -> box.contract(-1.0, 0.0, 0.0).deflate(0.0, 0.125, 0.125)
        }
    }

    fun clear() {
        lastMount = null
        hide()
    }

    private fun hide() {
        if (!shown && !faceShown) return
        Outliner.getInstance().remove(KEY)
        Outliner.getInstance().remove(FACE_KEY)
        shown = false
        faceShown = false
    }
}
