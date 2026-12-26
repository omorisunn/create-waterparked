package net.omori_sunny.create_waterparked.ponder

import net.createmod.ponder.foundation.PonderScene
import net.createmod.ponder.foundation.instruction.TickingInstruction
import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity

internal class PonderSlideRadiusInstruction(private val a: BlockPos,private val b: BlockPos,private val target: Float) :
    TickingInstruction(false,36) {
    private var start = 0f
    override fun firstTick(scene: PonderScene) {
        start = (scene.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.radius ?: 0f
    }
    override fun tick(scene: PonderScene) {
        super.tick(scene)
        if (start <= 0f) return
        val be = scene.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return
        val t = 1f-remainingTicks.toFloat()/totalTicks
        val old = be.radius
        be.setRadius(start+(target-start)*t*t*(3f-2f*t))
        PonderSlideHelper.update(scene.world,a,b) { curve ->
            val p = if (be.legacySlideGeometry) curve.starts.first.add(0.0,(be.radius-old).toDouble(),0.0)
                else be.resolvedSlideCenter(be.rawSlideLift())
            PonderSlideHelper.revise(curve,p)
        }
    }
}
