package net.omori_sunny.create_waterparked.ponder

import net.createmod.ponder.foundation.PonderScene
import net.createmod.ponder.foundation.instruction.TickingInstruction
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.scenes.Actor
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import kotlin.math.atan2
import kotlin.math.hypot

/** Rebuild the arc table once per playback. Resolve the entity link in the active scene only. */
internal class PonderSlideRideInstruction(
    private val actor: Actor, private val a: BlockPos, private val b: BlockPos,
    private val start: Double, private val end: Double, private val ticks: Int,
    delay: Int, private val depth: Double, private val snapStart: Boolean = false
) : TickingInstruction(false,ticks+delay) {
    private var points = emptyList<Vec3>()
    private val arc = DoubleArray(97)
    override fun tick(scene: PonderScene) {
        super.tick(scene)
        val frame = ticks-remainingTicks
        if (frame <= 0) return
        if (frame == 1) {
            points = emptyList()
            val be = scene.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity ?: return
            val raw = be.anchorPeerCurvesView[b] ?: return
            val curve = if (raw.isPrimary) raw else raw.secondary()
            points = arc.indices.map { curve.getPosition(it.toDouble()/arc.lastIndex) }
            for (i in 1..arc.lastIndex) arc[i] = arc[i-1] + points[i-1].distanceTo(points[i])
        }
        if (points.isEmpty() || !arc.last().isFinite() || arc.last() < 1e-6) return
        val distance = arc.last()*(start+(end-start)*frame/ticks).coerceIn(0.0,1.0)
        val i = arc.binarySearch(distance).let { if (it < 0) -it-1 else it }.coerceIn(1,arc.lastIndex)
        val p = points[i-1].lerp(points[i],(distance-arc[i-1])/(arc[i]-arc[i-1]).coerceAtLeast(1e-8))
        val d = if (end >= start) points[i]-points[i-1] else points[i-1]-points[i]
        scene.resolve(actor)?.ifPresent { entity ->
            entity.setPos(p.add(0.0,-depth,0.0)); entity.deltaMovement = Vec3.ZERO
            entity.yRot = Math.toDegrees(atan2(-d.x,d.z)).toFloat()
            entity.xRot = -Math.toDegrees(atan2(d.y,hypot(d.x,d.z))).toFloat()
            if (snapStart && frame == 1) entity.setOldPosAndRot()
        }
    }
    private operator fun Vec3.minus(p: Vec3) = subtract(p)
}
