package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.FixtureMotion
import net.omori_sunny.create_waterparked.content.parkwork.CannonJet
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkSize
import kotlin.math.cos
import kotlin.math.sin

/** The baked shell stays in the chunk. Only the working part draws in the
 * solid pass, at the same pivot as its stationary inventory model. */
internal object FixtureVisuals {
    private fun models(model: String, suffix: String) = Array(4) { span ->
        val name = if (span == 0) "micro/$model" else "parkwork/${model}_${WorkSize.entries[span-1].name.lowercase()}"
        PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/${name}_$suffix"))
    }
    private val parts = Array(WaterFixture.entries.size) { models(WaterFixture.entries[it].model,"moving") }
    private val lowerSleeves = models(LIFT_PLATFORM.model,"lower")
    private val upperSleeves = models(LIFT_PLATFORM.model,"upper")

    private val bubbleShaft = PartialModel.of(ResourceLocation.fromNamespaceAndPath("create","block/shaft_half"))

    private val gauges = arrayOf("micro","parkwork").map { scope ->
        PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,
            "block/$scope/diving_platform_marker"))
    }

    fun init() = Unit

    fun draw(state: BlockState, fixture: WaterFixture, span: Int, motion: FixtureMotion?, time: Double,
             poses: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val part = parts[fixture.ordinal][span].get() ?: return
        val value = motion?.position(time) ?: 0.0
        // The impeller and the cog between the plates share the Y-axis.
        // Only a large housing needs half-shafts across its outer frame.
        if (fixture == BUBBLE_LIFT && span == 2) bubbleShaft.get()?.let { shaft ->
            val renderer = Minecraft.getInstance().blockRenderer.modelRenderer
            val buffer = buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS))
            for (side in 0..3) {
                poses.pushPose()
                poses.translate(.5,.5,.5)
                poses.mulPose(Axis.YP.rotationDegrees(-90f*side))
                poses.translate(.0,.0,-1.5)
                poses.mulPose(Axis.ZP.rotationDegrees(if (side < 2) value.toFloat() else -value.toFloat()))
                poses.translate(-.5,-.5,-.5)
                renderer.renderModel(poses.last(),buffer,state,shaft,1f,1f,1f,light,overlay,
                    ModelData.EMPTY,RenderType.solid())
                poses.popPose()
            }
        }
        poses.pushPose()
        when (fixture) {
            BRIDGE_SPOUT -> {
                val y = (if (span == 0) 11.95 else 12.65)/16
                val z = .5+3.72*maxOf(1,span)/16
                poses.translate(0.0,y,z)
                poses.mulPose(Axis.XP.rotationDegrees(value.toFloat()))
                poses.translate(0.0,-y,-z)
            }
            SWITCH_SPOUT -> {
                poses.translate(.5,7.25/16,0.0)
                poses.mulPose(Axis.ZP.rotationDegrees(value.toFloat()))
                poses.translate(-.5,-7.25/16,0.0)
            }
            INDEX_SPRINKLER, SPRAY_RING, WHIRLPOOL_JET, SWEEPER_JET, BUBBLE_LIFT -> {
                poses.translate(.5,0.0,.5)
                poses.mulPose(Axis.YP.rotationDegrees(value.toFloat()))
                poses.translate(-.5,0.0,-.5)
            }
            TIMED_CURTAIN -> {
                poses.translate(.5,9.25/16,0.0)
                poses.mulPose(Axis.ZP.rotationDegrees(if (motion == null) -62f else value.toFloat()))
                poses.translate(-.5,-9.25/16,0.0)
            }
            ROCKING_TROUGH -> {
                // Preserve the same clearance over the two fixed chutes at every span.
                poses.translate(.5,10.25/16,0.0)
                poses.mulPose(Axis.ZP.rotationDegrees((18*value/maxOf(span,1)).toFloat()))
                poses.translate(-.5,-10.25/16,0.0)
            }
            DRENCH_TANK -> {
                poses.translate(.0,3.025/16,.5+1.25/16)
                poses.mulPose(Axis.XP.rotationDegrees(-82f*value.toFloat()))
                poses.translate(.0,-3.025/16,-.5-1.25/16)
            }
            RAFT_ARCH -> poses.translate(0.0,value*3/16,0.0)
            LIFT_PLATFORM -> {
                // Reveal the two nested sleeves in sequence. Never stretch the
                // copper pixels or submit a retracted face flush with the sill.
                fun sleeve(partial: PartialModel, lift: Double) {
                    if (lift <= 0.0) return
                    val sleeve = partial.get() ?: return
                    poses.pushPose()
                    poses.translate(0.0,lift/16,0.0)
                    Minecraft.getInstance().blockRenderer.modelRenderer.renderModel(poses.last(),
                        buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS)),
                        state,sleeve,1f,1f,1f,light,overlay,ModelData.EMPTY,RenderType.solid())
                    poses.popPose()
                }
                sleeve(lowerSleeves[span],value-6)
                sleeve(upperSleeves[span],value-2)
                poses.translate(0.0,value/16,0.0)
            }
            WATER_CANNON -> {
                val y = CannonJet.PIVOT_Y/16
                val z = .5+CannonJet.pivotZ(span)/16
                poses.translate(.0,y,z)
                poses.mulPose(Axis.XP.rotationDegrees(value.toFloat()))
                poses.translate(.0,-y,-z)
            }
            MOORING_JET -> poses.translate(.0,value*3/16,.0)
            POLO_GOAL -> poses.translate(.0,-value*3/16,.0)
            WAVE_MAKER -> poses.translate(.0,.0,-value*2/16)
            BALL_SPOUT -> poses.translate(0.0,0.0,-value*1.5/16)
            DIVING_PLATFORM -> {
                val scale = maxOf(1,span)
                val z = .5+(8*scale-2)/16.0
                poses.translate(0.0,14.5/16,z)
                poses.mulPose(Axis.XP.rotationDegrees((motion?.boardAngle(time,span) ?: .0).toFloat()))
                poses.translate(0.0,-14.5/16,-z)
                val marker = motion?.marker(time)
                if (marker != null) {
                    val gauge = gauges[if (span == 0) 0 else 1].get()
                    if (gauge != null) {
                        poses.pushPose()
                        poses.translate((marker-.5)*9*scale/16,1.0,(-8*scale+5.5)/16)
                        Minecraft.getInstance().blockRenderer.modelRenderer.renderModel(poses.last(),
                            buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS)),
                            state,gauge,1f,1f,1f,light,overlay,ModelData.EMPTY,RenderType.solid())
                        poses.popPose()
                    }
                }
            }
            SURF_PAD -> poses.translate(0.0,-value*1.15/16,0.0)
            PULSE_GEYSER -> poses.translate(0.0,value*(if (span == 0) 1.55 else 2.1)/16,0.0)
        }
        Minecraft.getInstance().blockRenderer.modelRenderer.renderModel(poses.last(),
            buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS)),state,part,1f,1f,1f,light,overlay,ModelData.EMPTY,RenderType.solid())
        poses.popPose()
    }

    /** One ring per actual pressure release. Both callers debit their normal
     * visible-particle budgets, including when several geysers fire together. */
    fun burst(level: Level, at: Vec3, span: Int, motion: FixtureMotion?, budget: Int): Int {
        if (budget <= 0 || motion?.takePulse(level.gameTime) != true) return 0
        val count = minOf(budget,4+3*span)
        val radius = if (span == 0) .075 else (4.2+span)/16
        val phase = level.random.nextDouble()*Math.PI
        for (i in 0 until count) {
            val angle = phase+i*2*Math.PI/count
            val x = cos(angle)*radius
            val z = sin(angle)*radius
            level.addParticle(if (i%3 == 0) ParticleTypes.BUBBLE_POP else ParticleTypes.SPLASH,
                at.x+x,at.y+.015,at.z+z,x*.34,.04+.03*span,z*.34)
        }
        return count
    }
}
