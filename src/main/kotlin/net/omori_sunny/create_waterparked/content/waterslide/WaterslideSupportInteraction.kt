package net.omori_sunny.create_waterparked.content.waterslide

import net.omori_sunny.create_waterparked.game.SlideEditFailure
import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.AxeItem
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.LevelEvent
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.flow.solver.SupportGeometry
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import java.util.WeakHashMap

object WaterslideSupportInteraction {
    private val attempts = WeakHashMap<ServerPlayer,Int>()
    // Retained only for old event registration. Hover must never cancel a vanilla action.
    @JvmStatic fun setHover(player: ServerPlayer, anchor: BlockPos, part: WaterslideSupportPart?, gameTime: Long) = Unit
    @JvmStatic fun onPlayerLoggedOut(event: PlayerEvent.PlayerLoggedOutEvent) { attempts.remove(event.entity) }
    @JvmStatic fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) = Unit
    @JvmStatic fun onRightClickItem(event: PlayerInteractEvent.RightClickItem) = Unit

    @JvmStatic @JvmOverloads fun applyFromPayload(player: ServerPlayer,anchor: BlockPos,part: WaterslideSupportPart,
        hand: InteractionHand,face: Direction,expectedRevision: Long? = null, sides: Int = TubePolygon.DEFAULT_SIDES): Boolean {
        if (sides !in TubePolygon.allowedSides) return false
        val level = player.serverLevel()
        if (!player.isAlive || player.isSpectator || !player.mayBuild() || !level.hasChunkAt(anchor)) return false
        val stack = player.getItemInHand(hand)
        val wrench = AllItems.WRENCH.isIn(stack)
        if (stack.isEmpty || !wrench && stack.item !is BlockItem && stack.item !is AxeItem) return false
        if (attempts.put(player,player.tickCount) == player.tickCount) return false
        val be = level.getBlockEntity(anchor) as? WaterslideAnchorBlockEntity ?: return false
        if (expectedRevision != null && be.supportRevision != expectedRevision) return false
        val eye = player.eyePosition
        val reach = player.blockInteractionRange()
        if (!reach.isFinite() || reach <= 0.0) return false
        val end = eye.add(player.lookAngle.scale(reach))
        val spaces = Water.accesses(level)
        val space = SlideSpace.ofLevelAndSub(level,anchor)
        val owner = spaces.firstOrNull { it.space == space } ?: return false
        val from = owner.worldToLocal(eye); val to = owner.worldToLocal(end)
        val hidden = !be.isSupportVisible(part)
        val hit = if (hidden) null else SupportGeometry.pick(SupportGeometry.build(level,be,sides),from,to) ?: return false
        if (hit != null && hit.face.part != part) return false
        if (hidden && (!wrench || part != WaterslideSupportPart.BEAM)) return false
        val target = hit?.point ?: AABB(anchor).clip(from,to).orElse(null) ?: return false
        val realFace = hit?.normal?.let { Direction.getNearest(it.x,it.y,it.z) } ?: be.mountingFace
        if (!level.mayInteract(player,anchor) || !player.mayUseItemAt(anchor,realFace,stack))
            return SlideEditFailure.DENIED.reject(player)
        val world = owner.toWorld(target)
        if (world.distanceToSqr(eye) > reach*reach+1e-6) return SlideEditFailure.REACH.reject(player)
        val before = eye.lerp(world,.99999)
        if (level.getEntities(player,AABB(eye,before).inflate(.1)) {
                it.isPickable && !it.isSpectator && it.boundingBox.inflate(it.pickRadius.toDouble()).clip(eye,before).isPresent
            }.isNotEmpty()) return false
        for (access in spaces) {
            val a = access.worldToLocal(eye); val b = access.worldToLocal(before)
            if (Water.wallBlocks(access,a,b,sides)) return false
            if (access is ContraptionSlideSpaceAccess) continue
            if (access is MainSlideSpaceAccess || access === owner) {
                val minPos = BlockPos.containing(minOf(a.x,b.x),minOf(a.y,b.y),minOf(a.z,b.z))
                val maxPos = BlockPos.containing(maxOf(a.x,b.x),maxOf(a.y,b.y),maxOf(a.z,b.z))
                if (!level.hasChunksAt(minPos,maxPos)) return false
                val block = level.clip(ClipContext(a,b,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
                if (block.type != HitResult.Type.MISS && !(hidden && block.blockPos == anchor)) return false
            }
            for (pos in SlideAnchorIndex.all(level,access.space)) {
                if (pos == anchor || !level.hasChunkAt(pos)) continue
                val other = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: continue
                if (!other.getRenderBoundingBox().intersects(AABB(a,b).inflate(.01))) continue
                if (SupportGeometry.pick(SupportGeometry.build(level,other,sides),a,b) != null) return false
            }
        }
        if (hidden) { be.setSupportVisible(part,true); return true }
        val filled = be.hasCustomSupportMaterial(part)
        if (stack.item is AxeItem) {
            if (filled) return false
            be.setSupportVisible(part,false)
            return true
        }
        if (wrench) {
            if (!filled) return false
            val returned = be.resetSupportMaterial(part)
            if (!returned.isEmpty && !player.isCreative) player.inventory.placeItemBackInInventory(returned)
            level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK,anchor,Block.getId(be.blockState))
            return true
        }
        val material = WaterslideSupportMaterials.acceptedBlockState(level,anchor,stack,realFace) ?: return false
        if (filled) {
            val receipt = be.supportConsumedItem(part)
            if (!be.supportMaterial(part).`is`(material.block) ||
                !receipt.isEmpty && !ItemStack.isSameItemSameComponents(stack,receipt) || !be.cycleSupportMaterial(part)) return false
            level.playSound(null,anchor,SoundEvents.ITEM_FRAME_ADD_ITEM,SoundSource.BLOCKS,.75f,.95f)
        } else {
            val receipt = if (player.isCreative) ItemStack.EMPTY else stack.split(1)
            be.setSupportMaterial(part,material,receipt)
            level.playSound(null,anchor,material.soundType.placeSound,SoundSource.BLOCKS,1f,.75f)
        }
        return true
    }
}
