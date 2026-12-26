package net.omori_sunny.create_waterparked.client.micro

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.createmod.catnip.ghostblock.GhostBlockParams
import net.createmod.catnip.ghostblock.GhostBlockRenderer
import net.createmod.catnip.ghostblock.GhostBlocks
import net.createmod.catnip.placement.IPlacementHelper
import net.createmod.catnip.placement.PlacementClient
import net.createmod.catnip.placement.PlacementOffset
import net.createmod.catnip.render.SuperRenderTypeBuffer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.FLUME_SPILLWAY
import java.util.function.Predicate

/** Catnip owns crosshair timing. Only the ghost mesh uses sub-block coordinates. */
internal object MicroSpillwayPlacementHelper : IPlacementHelper {
    private var preview: Pair<PlacementOffset,Ghost>? = null
    override fun getItemPredicate() = Predicate<ItemStack> { (it.item as? MicroPartItem)?.part == FLUME_SPILLWAY }
    override fun getStatePredicate() = Predicate<BlockState> { it.block is MicroWaterparkBlock }
    override fun getOffset(player: Player, level: Level, state: BlockState, pos: BlockPos, ray: BlockHitResult) =
        getOffset(player,level,state,pos,ray,if (matchesItem(player.mainHandItem)) player.mainHandItem else player.offhandItem)

    override fun getOffset(player: Player, level: Level, state: BlockState, pos: BlockPos, ray: BlockHitResult,
                           stack: ItemStack): PlacementOffset {
        preview = null
        if (!matchesItem(stack) || !matchesState(state) || ray.blockPos != pos || player.level() !== level) return PlacementOffset.fail()
        val hand = if (stack === player.mainHandItem) InteractionHand.MAIN_HAND else InteractionHand.OFF_HAND
        val placement = MicroEdit.resolve(UseOnContext(player,hand,ray),player,stack.item as MicroPartItem) ?: return PlacementOffset.fail()
        val f = placement.inherited ?: return PlacementOffset.fail()
        val cell = placement.cell
        val links = MicroCell(FLUME_SPILLWAY.word(f)).connectionMask(cell) { next ->
            val p = BlockPos.of(next.host)
            if (!level.isLoaded(p)) null else (level.getBlockEntity(p) as? MicroWaterparkBlockEntity)?.grid?.get(next.index)
        }
        val offset = PlacementOffset.success(BlockPos.of(cell.host))
        preview = offset to Ghost(cell,f,links)
        return offset
    }
    override fun renderAt(pos: BlockPos, state: BlockState, ray: BlockHitResult, offset: PlacementOffset) = displayGhost(offset)
    override fun displayGhost(offset: PlacementOffset) {
        val ghost = preview?.takeIf { it.first === offset }?.second ?: return
        GhostBlocks.getInstance().showGhost(ghost.cell,ghost,
            GhostBlockParams.of(MicroRegistry.block.get().defaultBlockState()).at(offset.blockPos).breathingAlpha(),1)
    }

    private class Ghost(val cell: MicroCoord, val face: MicroFace, val links: Int): GhostBlockRenderer() {
        override fun render(stack: PoseStack, buffer: SuperRenderTypeBuffer, camera: Vec3, params: GhostBlockParams) {
            val mc = Minecraft.getInstance()
            val world = mc.level ?: return
            val pos = BlockPos.of(cell.host)
            if (!world.isLoaded(pos)) return
            val alpha = GhostBlocks.getBreathingAlpha().toFloat()*.75f*PlacementClient.getCurrentAlpha()
            val out = object : VertexConsumerWrapper(buffer.getEarlyBuffer(RenderType.translucent())) {
                override fun setColor(r: Int,g: Int,b: Int,a: Int): VertexConsumer = super.setColor(r,g,b,(a*alpha).toInt())
            }
            val light = LevelRenderer.getLightColor(world,pos)
            val center = cell.center()
            stack.pushPose()
            stack.translate(center.x/3-camera.x,center.y/3-camera.y,center.z/3-camera.z)
            stack.scale(1f/3,1f/3,1f/3)
            FLUME_SPILLWAY.forEachShell(face,links) { model, f ->
                stack.pushPose(); stack.mulPose(MicroPartialModels.rotation(f)); stack.translate(-.5,-.5,-.5)
                mc.blockRenderer.modelRenderer.renderModel(stack.last(),out,MicroRegistry.block.get().defaultBlockState(),
                    MicroPartialModels[model],1f,1f,1f,light,OverlayTexture.NO_OVERLAY)
                stack.popPose()
            }
            stack.popPose()
        }
    }
}
