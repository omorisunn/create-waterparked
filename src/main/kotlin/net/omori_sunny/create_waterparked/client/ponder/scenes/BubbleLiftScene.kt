package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.abs

/** A one-block wide cutaway. The first lesson follows a diver with their
 * eyes below water. The second follows a floating ball through either exit. */
internal class BubbleLiftScene(private val root: BlockPos, private val micro: Boolean = false) {
    private val span = if (micro) 0 else 1
    private val depth = if (micro) 1 else 4
    private val floor = Vec3.atBottomCenterOf(root.above())
    private val surface = floor.add(.0,depth-1.0/9,.0)
    val charge = if (micro) 8 else 18

    fun lane(story: Story) = with(story) {
        val rim = if (micro) 2 else 3
        for (dx in -rim..rim) {
            val base = root.offset(dx,0,0)
            if (!micro && dx != 0) place(base,Blocks.SMOOTH_QUARTZ)
            if (micro && dx > 0) place(base,Blocks.SMOOTH_QUARTZ)
            for (h in 1..depth) world.setBlock(base.above(h),
                (if (abs(dx) == rim) Blocks.GLASS else Blocks.WATER).defaultBlockState(),false)
        }
        show(root.west(rim).above(),root.east(rim).above(depth))
        line(floor,surface,BLUE)
        val gear = root.south()
        world.setBlock(gear,AllBlocks.COGWHEEL.getDefaultState().setValue(AXIS,Direction.Axis.Y),false)
        show(gear)
        world.setKineticSpeed(util.select().position(gear),-32f)
        focus(gear.center(),GREEN,.9,60)
        scene.effects().emitParticles(floor.add(.0,.25,.0),
            scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE,Vec3(.0,.12,.0)),.6f,24)
    }

    fun ride(story: Story, reverse: Boolean) = with(story) {
        val heading = if (reverse) -1.0 else 1.0
        val start = if (micro) surface.add(.0,-BeachBallMotion.RADIUS,.0) else floor.add(.0,.08,.0)
        val actor = if (!micro) swimGuide(start) else world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(start)
                setNoGravity(true)
                isSilent = true
            }
        }
        val drag = if (micro) BeachBallMotion.drag(true) else .8
        val speed = BubbleRise.speed(span)
        var drift = .0
        var position = start
        val frames = Array(36) { i ->
            val gap = surface.y-position.y-if (micro) BeachBallMotion.RADIUS else .4
            if (i < charge && gap < 1.0 && i%CurrentMotion.PERIOD == 0)
                drift = CurrentMotion.approach(drift,heading*BubbleRise.EXIT_SPEED)
            position = position.add(drift,if (micro) .0 else minOf(gap,speed),.0)
            drift *= drag
            position
        }
        animate(frames.size) { scene,t ->
            scene.resolve(actor)?.ifPresent {
                if (!micro) it.faceCurrent(if (reverse) 90f else -90f)
                it.setPos(frames[t-1])
                it.deltaMovement = Vec3.ZERO
            }
        }
        for (y in 0 until depth)
            scene.effects().emitParticles(floor.add(.0,y+.3,.0),
                scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE,Vec3(.0,.12,.0)),.6f,charge)
        if (!micro) waitFor(charge-6)
        scene.effects().emitParticles(surface,
            scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE_POP,Vec3(.0,.03,.0)),.6f,10)
        line(surface,surface.add(heading,.0,.0),GREEN,25)
        remove(actor,if (micro) 38 else 32)
    }
}
