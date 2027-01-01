package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import kotlin.math.hypot

/** A west stepping stone two blocks from the pivot. The leading edge
 * touches the guest on tick 22. Clearing it takes an ordinary jump. */
internal fun Story.stepOverJet(foot: Vec3, jump: Boolean) {
    val visitor = swimGuide(foot,standing = true)
    val jet = SweeperJet.jets(1,22)[0]
    var speed = SweeperJet.PLAYER_SPEED/hypot(jet.dx,jet.dz)
    var lift = if (jump) .42 else .0
    var point = foot
    val path = Array(18) {
        if (jump) {
            point = point.withY(maxOf(foot.y,point.y+lift))
            lift = (lift-.08)*.98
        } else {
            val onStone = point.x >= foot.x-.8
            val floating = point.y <= foot.y-.78
            point = point.add(-jet.dx*speed,.0,-jet.dz*speed)
                .withY(maxOf(foot.y-.78,point.y+lift))
            if (!onStone) lift = (lift-.08)*.98
            speed *= if (onStone) .546 else if (floating) .8 else .91
        }
        point
    }
    animate(path.size,if (jump) 18 else 21) { scene,t ->
        scene.resolve(visitor)?.ifPresent { it.setPos(path[t-1]); it.deltaMovement = Vec3.ZERO }
    }
    remove(visitor,90)
}

/** The pump and inlet delay the first shot. Sample the bearing actually
 * reached by the micro solver, including when scrubbing the lesson. */
internal fun Story.sweepBall(root: BlockPos, bench: MicroFixtureBench) {
    val start = Vec3.atBottomCenterOf(root).add(.0,-1.0/9-BeachBallMotion.RADIUS,1.0)
    val actor = world.createEntity { level ->
        BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
            setPos(start)
            setNoGravity(true)
            isSilent = true
        }
    }
    val hit = 18
    val jet = SweeperJet.jets(0,SweeperJet.world(hit,1))[0]
    var velocity = Vec3(jet.dx,.0,jet.dz).normalize().scale(SweeperJet.BALL_SPEED)
    var point = start
    val edge = root.z+3-BeachBallMotion.RADIUS
    val path = Array(SweeperJet.TURN) { t ->
        if (t >= hit) {
            velocity = velocity.scale(BeachBallMotion.drag(true))
            point = point.add(velocity)
            if (point.z >= edge) {
                point = Vec3(point.x,point.y,edge)
                velocity = velocity.multiply(1.0,1.0,-.72)
            }
        }
        point
    }
    animate(92) { scene,t ->
        val angle = bench.cells.getValue(bench.nozzle).control
        scene.resolve(actor)?.ifPresent {
            it.setPos(path[angle + t%2])
            it.deltaMovement = Vec3.ZERO
        }
    }
    remove(actor,93)
}

private fun Vec3.withY(y: Double) = Vec3(x,y,z)
