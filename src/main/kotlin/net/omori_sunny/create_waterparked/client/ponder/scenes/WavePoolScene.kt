package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.WaveFront
import net.omori_sunny.create_waterparked.content.parkwork.WaveMaker
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModParticles

/** Match the pressure bands and row timing of the two working exhibits.
 * Ponder levels don't run the server's water tick or ball buoyancy. */
internal class WavePoolScene(private val wall: BlockPos, private val micro: Boolean = false) {
    private val paddle = WaveMaker(if (micro) 0 else 1)
    private val face = if (micro) Direction.EAST else Direction.SOUTH
    private val dx = face.stepX
    private val dz = face.stepZ
    private val length = paddle.reach(1000)
    private val radius = paddle.radius(1000)
    private val first = Vec3.atBottomCenterOf(wall.relative(face)).add(.0,8.0/9,.0)
    private fun point(row: Int, lane: Int) = first.add((row*dx-lane*dz).toDouble(),.0,(row*dz+lane*dx).toDouble())
    val barrier = wall.relative(face,3)

    fun fill(story: Story) = with(story) {
        for (row in 0 until length) for (lane in -radius..radius) {
            val p = BlockPos.containing(point(row,lane))
            world.setBlock(p,Blocks.WATER.defaultBlockState(),false)
            if (micro) show(p)
        }
    }

    fun send(story: Story, mb: Int, blocked: Boolean = false) = with(story) {
        val band = mb/paddle.unit
        val width = 2*paddle.radius(mb)+1
        val delay = if (micro) 1 else 0
        animate(paddle.reach(mb)*2,delay) { s,t ->
            if (t%2 == 1) {
                val row = t/2
                fun crest(lane: Int, size: Int) {
                    val p = point(row,lane)
                    s.world.addParticle(ModParticles.WAVE_CREST,p.x,p.y,p.z,
                        dx*size.toDouble(),band.toDouble(),dz*size.toDouble())
                }
                if (blocked && row >= 2) {
                    crest(-1,1)
                    crest(1,1)
                } else crest(0,width)
            }
        }
        val row = if (blocked) 3 else 1
        val ball = point(row,0).add(.0,-BeachBallMotion.RADIUS,.0)
        val actor = world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(ball)
                setNoGravity(true)
                isSilent = true
            }
        }
        if (!blocked) {
            var pos = ball
            var velocity = Vec3(WaveFront.speed(band)*dx,WaveFront.ballRise(band),WaveFront.speed(band)*dz)
            val positions = Array(38) {
                val depth = first.y-pos.y
                velocity = BeachBallMotion.step(velocity,depth > BeachBallMotion.SAMPLE,depth)
                pos = pos.add(velocity)
                if (micro && pos.x > 6.6) {
                    pos = Vec3(6.6,pos.y,pos.z)
                    velocity = Vec3(.0,velocity.y,.0)
                }
                pos
            }
            animate(positions.size,2*row+delay) { s,t -> s.resolve(actor)?.ifPresent {
                it.setPos(positions[t-1])
                it.deltaMovement = Vec3.ZERO
            } }
        }
        remove(actor,72)
        if (width > 1) {
            val start = point(row,1).add(.0,-.82,.0)
            val swimmer = swimGuide(start,ring = true)
            move(swimmer,start,start.add(.0,.0,WaveFront.speed(band)*5),16,2*row,.24)
            remove(swimmer,72)
        }
    }
}
