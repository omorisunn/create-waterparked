package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.BallServe
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

/** Replays only the unobstructed opening pass. The ball actor follows the
 * same wet ticks and airborne drag as its counterpart in the pool. */
internal class BallSpoutScene(private val station: BlockPos, private val face: Direction, private val micro: Boolean) {
    private val water = station.relative(face).below()
    private val mark = Vec3.atBottomCenterOf(water).add(.0,8.0/9,.0)
    private val start = mark.add(.0,-BeachBallMotion.RADIUS,.0)

    fun pool(story: Story) = with(story) {
        val a = water.relative(face.counterClockWise)
        val b = water.relative(face,if (micro) 3 else 8).relative(face.clockWise)
        for (pos in BlockPos.betweenClosed(a,b)) world.setBlock(pos.immutable(),Blocks.WATER.defaultBlockState(),false)
        if (micro) show(a,b)
    }

    fun net(story: Story) = with(story) {
        val middle = water.south(3).above()
        val net = BuiltInRegistries.BLOCK.get(id("beach_net")).defaultBlockState()
        for (x in -1..1) {
            val p = middle.east(x)
            world.setBlock(p,net.setValue(PipeBlock.WEST,x > -1).setValue(PipeBlock.EAST,x < 1),false)
            show(p)
        }
    }

    fun ball(story: Story): Actor = with(story) {
        val panel = station.center().relative(face.opposite,if (micro) 1.0/6 else 7.0/16)
        click(panel.add(.0,if (micro) 1.0/3 else .0,.0),item("beach_ball"))
        waitFor(15)
        focus(mark,PonderPalette.BLUE,.8,26)
        return world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(start)
                setNoGravity(true)
                isSilent = true
            }
        }
    }

    fun aim(story: Story, high: Boolean) = with(story) {
        val span = if (micro) 0 else 1
        val centre = if (micro) station.center().add(.0,1.0/3,.0) else station.center()
        val scale = if (micro) 1.0/48 else 1.0/16
        val across = BallServe.panelWidth(span) * if (high) .5 else -.5
        val hit = centre.add((face.clockWise.stepX*across-face.stepX*7)*scale,scale,
            (face.clockWise.stepZ*across-face.stepZ*7)*scale)
        focus(hit,if (high) PonderPalette.RED else PonderPalette.BLUE,5.5*scale,25)
        click(hit,item("brass_water_blaster"))
        waitFor(19)
        line(hit.relative(face.opposite,1.25).add(.0,.24,.0),hit,PonderPalette.BLUE,6)
    }

    fun pass(story: Story, actor: Actor, high: Boolean) = with(story) {
        val serve = BallServe.of(if (micro) 0 else 1,high)
        var speed = checkNotNull(serve.impulse(mark,face,start))
        var pos = start
        val flight = buildList {
            do {
                speed = BeachBallMotion.step(speed,pos.y+BeachBallMotion.SAMPLE < station.y,mark.y-pos.y)
                pos = pos.add(speed)
                add(pos)
            } while (pos.y > mark.y || speed.y > 0.0)
        }
        animate(flight.size) { current,tick ->
            current.resolve(actor)?.ifPresent { it.setPos(flight[tick-1]); it.deltaMovement = Vec3.ZERO }
        }
        waitFor(flight.size)
        val splash = Vec3(pos.x,mark.y,pos.z)
        scene.effects().emitParticles(splash,
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH,Vec3(.0,.09,.0)),.7f,9)
        val next = if (micro) start.relative(face,3.0) else start.relative(face,serve.blocks+.9)
        move(actor,pos,next,10,arc=.035)
        remove(actor,22)
    }
}
