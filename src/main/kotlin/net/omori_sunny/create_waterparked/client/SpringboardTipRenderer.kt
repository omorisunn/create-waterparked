package net.omori_sunny.create_waterparked.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.pool.BoardHinge
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock.Flex
import net.omori_sunny.create_waterparked.content.pool.SpringboardTip
import java.util.WeakHashMap

/** Only the head in a moving state switches from the chunk mesh to this
 * renderer. The iron pin and the back half of the board stay fixed. */
internal object SpringboardTipRenderer : BlockEntityRenderer<SpringboardTip> {
    private fun part(name: String) = PartialModel.of(ResourceLocation.fromNamespaceAndPath(
        CreateWaterparked.ID,"block/springboard/$name"))
    private val frame = part("tip_frame")
    private val flap = part("tip_flap")
    private val springs = WeakHashMap<SpringboardTip,BoardHinge>()

    fun init() = Unit

    override fun render(be: SpringboardTip, partial: Float, poses: PoseStack, buffers: MultiBufferSource,
                        light: Int, overlay: Int) {
        val state = be.blockState
        val phase = state.getValue(BrassSpringboardBlock.FLEX)
        if (phase == Flex.REST) {
            springs.remove(be)
            return
        }
        val level = be.level ?: return
        val direction = state.getValue(HORIZONTAL_FACING)
        val now = if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble()
            else level.gameTime+partial.toDouble()
        val press = if (phase != Flex.LOADED) null else if (level is PonderLevel) 1.0
            else SpringboardPoses.pressure(level,be.blockPos,partial).toDouble()
        val angle = springs.getOrPut(be) { BoardHinge() }.angle(now,press,phase == Flex.REBOUND,22.5,27.0)
        val renderer = Minecraft.getInstance().blockRenderer.modelRenderer
        val buffer = buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS))
        fun draw(partialModel: PartialModel) {
            val model = partialModel.get() ?: return
            renderer.renderModel(poses.last(),buffer,state,model,1f,1f,1f,light,overlay,ModelData.EMPTY,RenderType.solid())
        }

        poses.pushPose()
        poses.translate(.5,0.0,.5)
        poses.mulPose(Axis.YP.rotationDegrees(180f-direction.toYRot()))
        poses.translate(-.5,0.0,-.5)
        draw(frame)
        poses.translate(0.0,6.5/16.0,.5)
        poses.mulPose(Axis.XP.rotationDegrees(angle.toFloat()))
        poses.translate(0.0,-6.5/16.0,-.5)
        draw(flap)
        poses.popPose()
    }
}
