package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.PoloMouth
import net.omori_sunny.create_waterparked.content.parkwork.PoloShot
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.ceil

/** Bake an actual strike, resolved line crossing and return for every
 * storyboard. Keep the same ball in view for both attempts. */
internal class PoloGoalScene(private val goal: BlockPos, private val micro: Boolean) {
    val mouth = if (micro) PoloMouth.MICRO else PoloMouth.LARGE
    private val face = if (micro) Direction.EAST else Direction.SOUTH
    private val water = Vec3.atBottomCenterOf(goal).add(.0,-1.0/9,.0)
    // The side post relays the scoring pulse. Keep the counter next to it,
    // outside the 3 x 3 frame and clear of the view down the lane.
    val counter = goal.relative(face.counterClockWise,2)
    private var centre = water.relative(face,3.0)
    private lateinit var actor: Actor

    fun pool(story: Story) = with(story) {
        if (micro) {
            val a = goal.below().relative(face.clockWise)
            val b = goal.below().relative(face,4).relative(face.counterClockWise)
            for (pos in BlockPos.betweenClosed(a,b)) world.setBlock(pos.immutable(),Blocks.WATER.defaultBlockState(),false)
            show(a,b)
        } else {
            score(this,0)
            show(counter)
        }
    }

    private fun score(story: Story, points: Int) {
        val state = BuiltInRegistries.BLOCK.get(id("brass_rally_counter")).defaultBlockState()
            .setValue(HORIZONTAL_FACING,face).setValue(BrassRallyCounterBlock.POINTS,points)
        story.world.setBlock(counter,state,false)
    }

    fun aim(story: Story) = with(story) {
        click(centre,item("beach_ball"))
        val p = centre.add(.0,-BeachBallMotion.RADIUS,.0)
        actor = world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(p)
                setNoGravity(true)
                isSilent = true
            }
        }
        waitFor(18)
        line(centre,water.relative(face,mouth.line))
        focus(water.add(.0,.25,.0),PonderPalette.GREEN,.9,42)
        click(centre,item("brass_water_blaster"))
    }

    internal class Flight(val incoming: List<Vec3>, val outgoing: List<Vec3>)

    /** The first shot uses a fully charged water blaster. Once the large
     * goal has sent the ball seven blocks back, the next shot needs the
     * stronger left-click from a pool noodle. */
    fun flight(noodle: Boolean): Flight {
        val start = centre.add(.0,-BeachBallMotion.RADIUS,.0)
        val shot = PoloShot(start,80)
        var pos = start
        val force = if (noodle) .63 else .42
        var speed = Vec3(-force*face.stepX,if (noodle) .13 else .08,-force*face.stepZ)
        val incoming = ArrayList<Vec3>()
        val outgoing = ArrayList<Vec3>()
        var crossed = false
        loop@for (tick in 0 until 40) {
            speed = BeachBallMotion.step(speed,true,water.y-pos.y)
            val steps = ceil(speed.length()/.2).toInt()
            val substep = speed.scale(1.0/steps)
            for (i in 0 until steps) {
                val before = pos
                pos = pos.add(substep)
                if (mouth.crossing(face,water.x,goal.y,water.z,shot,before,pos) != null) {
                    crossed = true
                    incoming.add(pos)
                    break@loop
                }
            }
            incoming.add(pos)
        }
        if (!crossed) return Flight(incoming,emptyList())
        speed = mouth.rebound(face,water.x,water.z,pos)
        repeat(68) {
            speed = BeachBallMotion.step(speed,true,water.y-pos.y)
            pos = pos.add(speed)
            outgoing.add(pos)
        }
        centre = pos.add(.0,BeachBallMotion.RADIUS,.0)
        return Flight(incoming,outgoing)
    }

    fun shoot(story: Story, points: Int, release: () -> Unit) = with(story) {
        fun fly(path: List<Vec3>) = animate(path.size) { scene,tick ->
            scene.resolve(actor)?.ifPresent { it.setPos(path[tick-1]); it.deltaMovement = Vec3.ZERO }
        }

        if (points > 1) {
            overlay.showControls(centre,Pointing.DOWN,22).leftClick().withItem(ItemStack(item("foam_noodle")))
            waitFor(22)
        }
        line(centre.relative(face,1.0).add(.0,.65,.0),centre,PonderPalette.BLUE,6)
        val flight = flight(points > 1)
        fly(flight.incoming)
        waitFor(flight.incoming.size)
        if (flight.outgoing.isEmpty()) return@with
        release()
        fly(flight.outgoing)
        scene.effects().emitParticles(water,
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH,Vec3(.0,.09,.0)),.7f,9)
        if (!micro) {
            score(this,points)
            scene.effects().indicateRedstone(counter)
            focus(Vec3.atCenterOf(counter),PonderPalette.GREEN,1.04)
        }
    }
}
