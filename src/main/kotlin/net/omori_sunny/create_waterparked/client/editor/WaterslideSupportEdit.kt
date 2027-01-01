package net.omori_sunny.create_waterparked.client.editor

import com.simibubi.create.AllItems
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.AxeItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeVisual.SupportPick
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.*
import net.omori_sunny.create_waterparked.game.flow.solver.SupportFace
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.network.WaterslideSupportApplyPayload

object WaterslideSupportEdit {
    @JvmField val HOVER_COLOR = 0xFFC46A
    private var hovered: Target? = null
    private var outline = emptyList<SupportFace>()

    private class Target(val be: WaterslideAnchorBlockEntity, val part: WaterslideSupportPart, val face: Direction,
                         val depth: Double, val support: WaterparkedToolRay.Support?) {
        fun pick(): SupportPick? {
            val hit = support?.hit ?: return null
            val face = hit.face.world(support.sub)
            val points = listOf(face.a,face.b,face.c,face.d)
            val box = AABB(face.a,face.c).minmax(AABB(face.b,face.d))
            return SupportPick(be.blockPos,part.ordinal,depth,box,points,depth)
        }
    }

    private fun SupportFace.world(sub: ClientSubLevel?): SupportFace {
        if (sub == null) return this
        fun point(p: Vec3) = SableClientEdit.toWorld(sub,p)
        return SupportFace(part,point(a),point(b),point(c),point(d))
    }

    private fun target(ray: WaterparkedToolRay, hand: InteractionHand): Target? {
        val player = Minecraft.getInstance().player ?: return null
        val stack = player.getItemInHand(hand)
        val wrench = AllItems.WRENCH.isIn(stack)
        if (wrench) {
            val block = ray.block
            if (block != null && ray.visible(ray.vanilla ?: ray.length)) {
                val be = ray.level.getBlockEntity(block.blockPos) as? WaterslideAnchorBlockEntity
                if (be != null && !be.isSupportVisible(WaterslideSupportPart.BEAM))
                    return Target(be,WaterslideSupportPart.BEAM,block.direction,ray.vanilla ?: ray.length,null)
            }
        }
        val support = ray.support ?: return null
        if (!ray.visible(support.depth)) return null
        val be = support.be
        val part = support.hit.face.part
        val filled = be.hasCustomSupportMaterial(part)
        val n = support.hit.normal
        val face = Direction.getNearest(n.x,n.y,n.z)
        when {
            wrench -> if (!filled) return null
            stack.item is AxeItem -> if (filled || player.isShiftKeyDown) return null
            else -> {
                if (!WaterparkedToolArbiter.material(stack)) return null
                val state = WaterslideSupportMaterials.acceptedBlockState(ray.level,be.blockPos,stack,face) ?: return null
                if (filled) {
                    val receipt = be.supportConsumedItem(part)
                    val existing = be.supportMaterial(part)
                    if (!existing.`is`(state.block) || WaterslideSupportMaterials.cycleMaterial(existing) == null ||
                        !receipt.isEmpty && !ItemStack.isSameItemSameComponents(stack,receipt)) return null
                }
            }
        }
        return Target(be,part,face,support.depth,support)
    }

    internal fun candidate(ray: WaterparkedToolRay, g: Gesture): Candidate? {
        val t = target(ray,g.eventHand) ?: return null
        return Candidate("support",Priority.BUILDING_MATERIAL,t.depth,Decision.Claim(if (t.support == null) "restore" else "apply"))
    }

    internal fun commit(ray: WaterparkedToolRay, g: Gesture): Boolean {
        val t = target(ray,g.eventHand) ?: return false
        val stack = Minecraft.getInstance().player?.getItemInHand(g.eventHand) ?: return false
        val pos = t.be.blockPos
        val sub = SlideSpace.ofLevelAndSub(ray.level,pos) as? SlideSpace.SubLevel
        PacketDistributor.sendToServer(WaterslideSupportApplyPayload(pos,t.part,g.eventHand,t.face,t.be.supportRevision,
            ray.level.dimension().location(),sub?.id,g.seq,g.slot,WaterslideSupportApplyPayload.fingerprint(ray.level,stack),
            WaterslideTubeMesh.crossSections()))
        return true
    }

    @JvmStatic fun hoveredPick(): SupportPick? = hovered?.pick()
    @JvmStatic fun freshPick(): SupportPick? = WaterparkedToolArbiter.supportPreview(true)?.let { target(it.first,it.second)?.pick() }
    @JvmStatic fun outlineFaces(): List<SupportFace> = outline
    @JvmStatic fun onClientTick() {
        clear()
        val (ray,hand) = WaterparkedToolArbiter.supportPreview(false) ?: return
        val t = target(ray,hand) ?: return
        val s = t.support ?: return
        hovered = t
        outline = s.faces.filter { it.part == t.part }.map { it.world(s.sub) }
    }
    @JvmStatic fun clear() { hovered = null; outline = emptyList() }
}
