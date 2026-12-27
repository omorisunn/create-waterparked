package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.createmod.catnip.ghostblock.GhostBlockParams
import net.createmod.catnip.ghostblock.GhostBlockRenderer
import net.createmod.catnip.ghostblock.GhostBlocks
import net.createmod.catnip.placement.*
import net.createmod.catnip.render.SuperRenderTypeBuffer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.parkwork.*
import java.util.WeakHashMap
import java.util.function.Predicate

/** PlacementClient owns the crosshair, transition and lifetime; we supply the exact added volume only. */
internal object SpillwayPlacementHelper : IPlacementHelper {
    private val registered by lazy { PlacementHelpers.register(this) }
    fun register() = registered
    private val plans=WeakHashMap<PlacementOffset,SpillwayTransaction.Preview>()
    override fun getItemPredicate() = Predicate<ItemStack> { ((it.item as? BlockItem)?.block as? ParkworkBlock)?.spec?.expandable==true }
    override fun getStatePredicate() = Predicate<BlockState> { (it.block as? WorkPart)?.expandable==true }
    override fun getOffset(player: Player,level: Level,state: BlockState,pos: BlockPos,ray: BlockHitResult) =
        getOffset(player,level,state,pos,ray,if (matchesItem(player.mainHandItem)) player.mainHandItem else player.offhandItem)
    override fun getOffset(player: Player,level: Level,state: BlockState,pos: BlockPos,ray: BlockHitResult,stack: ItemStack): PlacementOffset {
        val plan=SpillwayTransaction.preview(level,player,ray,stack) ?: return PlacementOffset.fail()
        return PlacementOffset.success(plan.target).withGhostState(plan.state).withTransform { plan.state }.also { plans[it]=plan }
    }
    override fun renderAt(pos: BlockPos,state: BlockState,ray: BlockHitResult,offset: PlacementOffset) {
        displayGhost(offset)
    }
    override fun displayGhost(offset: PlacementOffset) {
        val plan=plans[offset] ?: return
        for ((pos,shell) in plan.pieces) {
            val ghost=Slice(pos,shell)
            GhostBlocks.getInstance().showGhost(ghost,ghost,GhostBlockParams.of(plan.state).at(pos).breathingAlpha(),1)
        }
    }
    private data class Slice(val pos: BlockPos,val shell: SpillwayShell) : GhostBlockRenderer() {
        override fun render(poses: PoseStack,buffer: SuperRenderTypeBuffer,camera: Vec3,params: GhostBlockParams) {
            val alpha=GhostBlocks.getBreathingAlpha().toFloat()*.75f*PlacementClient.getCurrentAlpha()
            if (alpha<=0) return
            val out=Faded(buffer.getEarlyBuffer(RenderType.translucent()),alpha)
            poses.pushPose()
            poses.translate(pos.x-camera.x,pos.y-camera.y,pos.z-camera.z)
            val quads=if (shell.kind==WorkKind.FLUME_SPILLWAY) SpillwayModel.preview(shell) else BasinModel.preview(shell)
            for (quad in quads) out.putBulkData(poses.last(),quad,1f,1f,1f,1f,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY)
            poses.popPose()
        }
    }
    private class Faded(val out: VertexConsumer,val opacity: Float) : VertexConsumer {
        override fun addVertex(x: Float,y: Float,z: Float) = apply { out.addVertex(x,y,z) }
        override fun setColor(r: Int,g: Int,b: Int,a: Int) = apply { out.setColor(r,g,b,(a*opacity).toInt()) }
        override fun setUv(u: Float,v: Float) = apply { out.setUv(u,v) }
        override fun setUv1(u: Int,v: Int) = apply { out.setUv1(u,v) }
        override fun setUv2(u: Int,v: Int) = apply { out.setUv2(u,v) }
        override fun setNormal(x: Float,y: Float,z: Float) = apply { out.setNormal(x,y,z) }
    }
}
