package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.atan2

/** Bake each ride into the storyboard. Every replay, including a jump to the
 * reversal, follows the same two-tick pulse and preserves incoming momentum. */
internal class WhirlpoolScene(private val housing: BlockPos, span: Int) {
    private val lane = CurrentMotion.Orbit.entries[span]
    private val centre = Vec3.atBottomCenterOf(housing).add(.0,-1.0/9,.0)
    private val visitors = ArrayList<Ride>()

    fun fill(story: Story) = with(story) {
        val radius = if (lane == CurrentMotion.Orbit.MICRO) 2 else 5
        val feed = housing.below()
        for (x in -radius..radius) for (z in -radius..radius) {
            if (x == 0 && z == 0) continue
            val pos = feed.offset(x,0,z)
            world.setBlock(pos,Blocks.WATER.defaultBlockState(),false)
            if (radius == 2) show(pos)
        }
    }

    fun launch(story: Story) = with(story) {
        val ball = centre.add(lane.radius,-BeachBallMotion.RADIUS,.0)
        val swimmer = centre.add(-lane.radius,-.82,.0)
        if (lane == CurrentMotion.Orbit.JUMBO) {
            val deck = centre.add(lane.radius,-1.0/16,.0)
            visitors.add(Ride(boat(deck,true),deck,.90))
            return@with
        }
        val actor = world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(ball)
                setNoGravity(true)
                isSilent = true
            }
        }
        visitors.add(Ride(actor,ball,BeachBallMotion.drag(true)))
        if (lane == CurrentMotion.Orbit.MEDIUM) visitors.add(Ride(swimGuide(swimmer,ring = true),swimmer,.80))
    }

    fun clear(story: Story) = visitors.forEach { story.remove(it.actor) }

    fun ride(story: Story, ticks: Int, reverse: Boolean = false) {
        for (guest in visitors) guest.animate(story,ticks,reverse)
    }

    private inner class Ride(val actor: Actor, private var pos: Vec3, val drag: Double) {
        private var velocity = Vec3.ZERO
        private val pulse = CurrentMotion.Pulse()

        fun animate(story: Story, ticks: Int, reverse: Boolean) {
            val positions = Array(ticks) { i ->
                if (i % CurrentMotion.PERIOD == 0) {
                    pulse.clear()
                    pulse.orbit(0,lane,pos.x-centre.x,pos.z-centre.z,reverse)
                    velocity = Vec3(CurrentMotion.approach(velocity.x,pulse.x),.0,
                        CurrentMotion.approach(velocity.z,pulse.z))
                }
                if (drag == BeachBallMotion.drag(true)) velocity = velocity.scale(drag)
                pos = pos.add(velocity)
                if (drag != BeachBallMotion.drag(true)) velocity = velocity.scale(drag)
                pos
            }
            story.animate(ticks) { scene,t ->
                scene.resolve(actor)?.ifPresent { entity ->
                    val point = positions[t-1]
                    entity.setPos(point)
                    entity.deltaMovement = Vec3.ZERO
                    if (t > 1 && entity !is BeachBallEntity) {
                        val move = point.subtract(positions[t-2])
                        entity.faceCurrent(Math.toDegrees(atan2(-move.x,move.z)).toFloat())
                    }
                }
            }
        }
    }
}
