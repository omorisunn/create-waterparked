package net.omori_sunny.create_waterparked.ponder

import net.createmod.ponder.foundation.PonderScene
import net.createmod.ponder.foundation.instruction.TickingInstruction
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity

internal class PonderSlideEaseInstruction(
    private val a: BlockPos, private val b: BlockPos, private val turn: Float = 0f, private val raise: Float = 0f
) : TickingInstruction(false,36) {
    private var axis = Vec3.ZERO
    private var lift = 0f
    override fun firstTick(scene: PonderScene) {
        val be = scene.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return
        axis = be.anchorPeerCurvesView[b]?.axes?.first ?: Vec3.ZERO
        lift = be.storedLiftBlocks
    }
    override fun tick(scene: PonderScene) {
        super.tick(scene)
        if (axis == Vec3.ZERO) return
        val t = 1f-remainingTicks.toFloat()/totalTicks
        val ease = t*t*(3f-2f*t)
        val be = scene.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return
        if (raise != 0f) be.setLiftBlocks(lift+raise*ease)
        PonderSlideHelper.update(scene.world,a,b) { curve ->
            val start = if (raise == 0f) curve.starts.first else be.resolvedSlideCenter(lift+raise*ease)
            PonderSlideHelper.revise(curve,start,axis.yRot(turn*ease))
        }
    }
}
