package net.omori_sunny.create_waterparked.client.contraption

import com.simibubi.create.content.contraptions.behaviour.MovementContext
import com.simibubi.create.content.contraptions.render.ActorVisual
import com.simibubi.create.content.trains.track.BezierConnection
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld
import dev.engine_room.flywheel.api.visualization.VisualizationContext
import net.minecraft.client.renderer.LightTexture
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstance
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.physics.SlideSpace

/**
 * Create already instantiates WaterslideTubeVisual for each BE in its virtual
 * world. That visual knows both endpoint radii, profiles, supports and rims.
 * Drawing another copy from the upstream tag caused flicker and a second,
 * constant-radius wall across tapering connections. Only the water needs
 * this actor, since the simulation identifies moving fields by entity UUID.
 */
class WaterslideContraptionTubeVisual(
    visualizationContext: VisualizationContext,
    simulationWorld: VirtualRenderWorld,
    private val moveCtx: MovementContext
) : ActorVisual(visualizationContext, simulationWorld, moveCtx) {
    private val curves = (simulationWorld.getBlockEntity(moveCtx.localPos) as? WaterslideAnchorBlockEntity)
        ?.anchorPeerCurvesView?.values.orEmpty()
        .filter { it != null && it.isPrimary && WaterslideTrackMaterials.isWaterslide(it) }
        .map { MountedWater(it) }
    private var applied = -1
    private var resources = -1

    private fun packedLight(pos: Vec3): Int {
        val bp = BlockPos.containing(pos)
        return LightTexture.pack(
            simulationWorld.getBrightness(LightLayer.BLOCK, bp),
            simulationWorld.getBrightness(LightLayer.SKY, bp)
        )
    }

    override fun beginFrame() {
        val version = WaterFlowSimulation.version()
        val generation = LiquidMesh.generation
        if (applied == version && resources == generation) return
        val entity = moveCtx.contraption.entity ?: return
        val space = SlideSpace.Contraption(entity.id)
        for (curve in curves) {
            val next = WaterFlowSimulation.resultFor(entity.level(), space, curve.curve)
            curve.update(next, resources != generation)
        }
        applied = version
        resources = generation
    }

    override fun update(partialTicks: Float) = beginFrame()

    override fun _delete() {
        for (curve in curves) curve.delete()
    }

    private inner class MountedWater(val curve: BezierConnection) {
        private var field: WaterFlowSimulation.CurveWater? = null
        private var instances = emptyList<LiquidInstance>()

        fun update(next: WaterFlowSimulation.CurveWater?, reload: Boolean) {
            if (reload || field?.shape !== next?.shape) {
                val built = LiquidMesh.instantiate(next, Vec3.ZERO, instancerProvider, ::packedLight)
                delete()
                instances = built
            }
            field = next
        }

        fun delete() {
            for (instance in instances) instance.delete()
        }
    }
}
