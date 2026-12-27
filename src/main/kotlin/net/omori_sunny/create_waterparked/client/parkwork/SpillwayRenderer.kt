package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.renderer.BiomeColors
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.content.parkwork.*
import kotlin.math.abs

/** Draw only this physical cell. The root may be outside the player's tracked chunks. */
internal class SpillwayRenderer : BlockEntityRenderer<SpillwayCellEntity> {
    override fun getViewDistance() = 128
    // Section membership is decided when the chunk is built, often before the first flow packet.
    override fun shouldRenderOffScreen(be: SpillwayCellEntity) = (be.blockState.block as? SpillwayCell)?.kind==WorkKind.FLUME_SPILLWAY
    override fun shouldRender(be: SpillwayCellEntity, camera: Vec3) =
        shouldRenderOffScreen(be) && (be.level is PonderLevel || bounds(be).distanceToSqr(camera) <= viewDistance * viewDistance)
    override fun getRenderBoundingBox(be: SpillwayCellEntity) = bounds(be)
    override fun render(be: SpillwayCellEntity,partial: Float,poses: PoseStack,buffers: MultiBufferSource,light: Int,overlay: Int) {
        val level = be.level ?: return
        if (ParkworkClient.shouldDeferWorldWater(level)) {
            ParkworkClient.deferSpillway(be,light,overlay)
        } else {
            draw(be,partial,poses,buffers,light,overlay)
        }
    }
    companion object {
        fun bounds(be: BlockEntity): AABB {
            val data = be.spill
            val shell = data?.shell ?: return AABB(be.blockPos)
            val stop = data.frame?.stops?.maxOfOrNull { abs(it) } ?: return AABB(be.blockPos)
            val jet = SpillwayLayout.Strip(0,8).jet(shell.z0)
            return ParkworkFlow.curtainBounds(be.blockPos, shell.face, jet, stop)
        }
        fun draw(be: BlockEntity,partial: Float,poses: PoseStack,buffers: MultiBufferSource,light: Int,overlay: Int,
                 renderType: RenderType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS)) {
            val data=be.spill ?: return
            val shell=data.shell ?: return
            val frame=data.frame ?: return
            if (frame.edges!=shell.edges || frame.start!=shell.start || frame.end!=shell.end) return
            // Do not discard a clipped sheet solely because the stored volume and rate rounded to zero.
            if (frame.strength==0 && frame.fill==0 && frame.stops.none { it!=0 }) return
            val level=be.level ?: return
            val pos=be.blockPos
            val right=shell.face.clockWise
            // Sample both sides at the same world lattice nodes, even on a biome/light boundary.
            fun sample(x: Int,z: Int): Pair<Int,Int> {
                val p=pos.local(x/16,z/16,shell.face)
                val at=if (level.isLoaded(p)) p else pos
                return BiomeColors.getAverageWaterColor(level,at) to if (at==pos) light else LevelRenderer.getLightColor(level,at)
            }
            val base=pos.x*right.stepX+pos.z*right.stepZ+minOf(0,right.stepX+right.stepZ)
            val time = if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble() else level.gameTime+partial.toDouble()
            WaterRibbons(poses.last(),ponderBuffers(level,buffers),light,overlay,0,time,renderType).spillway(shell,frame,base,::sample)
        }
    }
}
