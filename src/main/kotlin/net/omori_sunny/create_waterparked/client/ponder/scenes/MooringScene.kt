package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.Mooring
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

/** Precompute the pressure pulses and the coast between them. A chapter
 * replay does not rely on a previously spawned actor or the world clock. */
internal class MooringScene(private val root: BlockPos, private val micro: Boolean = false) {
    private val face = if (micro) Direction.EAST else Direction.SOUTH
    private val span = if (micro) 0 else 1
    private val lane = root.relative(face,Mooring.distance(span,0))
    private val contact = Vec3.atBottomCenterOf(lane).add(.0,Mooring.WATERLINE,.0)

    fun pool(story: Story) = with(story) {
        if (micro) for (offset in -2..2) {
            val tile = lane.below().south(offset)
            world.setBlock(tile,Blocks.WATER.defaultBlockState(),false)
            show(tile)
        }
        line(Vec3.atBottomCenterOf(root).add(.0,.4,.0),contact)
        focus(contact,PonderPalette.BLUE,.82)
    }

    fun cross(story: Story, early: Boolean = false, bypass: Boolean = false) = with(story) {
        val along = if (micro) Direction.SOUTH else Direction.EAST
        val sign = if (early) -1 else 1
        val dwell = if (bypass) 0 else if (early) 20 else Mooring.dwell(span)
        val paid = if (bypass) 0 else dwell+Mooring.RELEASE
        val approach = if (micro) 6 else 12
        val drag = if (micro) BeachBallMotion.drag(true) else .9
        var speed = (if (micro) .153 else .19)*sign
        var offset = -.99*sign-approach*speed
        val base = contact.add(.0,if (micro) -BeachBallMotion.RADIUS else -1.0/16,.0)
        val start = base.relative(along,offset)
        val actor = if (!micro) boat(start) else world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(start)
                setNoGravity(true)
                isSilent = true
            }
        }
        val tail = if (micro) 11 else 19
        val length = if (bypass) 2*approach+10 else approach+dwell+tail
        val path = Array(length) { frame ->
            val tick = frame-approach
            if (tick in 0 until paid && tick % CurrentMotion.PERIOD == 0) {
                val target = Mooring.target(-offset,tick >= dwell,sign)
                speed = CurrentMotion.approach(speed,target)
            }
            offset += speed
            if (tick >= 0 && !bypass) speed *= drag
            base.relative(along,offset)
        }
        animate(length) { scene,t ->
            scene.resolve(actor)?.ifPresent {
                it.setPos(path[t-1])
                if (!micro && early) it.yRot = 90f
                it.deltaMovement = Vec3.ZERO
            }
        }
        remove(actor,length+1)
        waitFor(approach)
        if (!bypass) focus(contact,PonderPalette.GREEN,if (micro) .79 else 1.13,dwell)
    }
}
