package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Rotations
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.parkwork.DiveArc

internal fun Story.divePool(root: BlockPos, face: Direction, rows: Int) {
    val near = root.relative(face).relative(face.counterClockWise).below()
    val far = root.relative(face,rows).relative(face.clockWise)
    for (pos in BlockPos.betweenClosed(near,far))
        world.setBlock(pos.immutable(),Blocks.WATER.defaultBlockState(),false)
    show(near,far)
    overlay.chaseBoundingBoxOutline(PonderPalette.BLUE,Any(),AABB.encapsulatingFullBlocks(near,far),48)
}

/** Show the sneak key on its own. Neither board uses the mouse to jump. */
internal fun Story.chargeJump(actor: Actor, foot: Vec3, ticks: Int) {
    overlay.showControls(foot.add(.0,1.85,.0),Pointing.DOWN,8).whileSneaking()
    waitFor(9)
    fun pose(held: Boolean) = world.modifyEntity(actor) {
        if (it is ArmorStand) {
            it.isShiftKeyDown = held
            it.setBodyPose(Rotations(if (held) 24f else 0f,0f,0f))
            it.setLeftArmPose(Rotations(if (held) -46f else -10f,0f,-8f))
            it.setRightArmPose(Rotations(if (held) -46f else -10f,0f,8f))
            it.setLeftLegPose(Rotations(if (held) -32f else 0f,0f,-3f))
            it.setRightLegPose(Rotations(if (held) -32f else 0f,0f,3f))
        }
    }
    pose(true)
    waitFor(ticks)
    pose(false)
}

/** Integrate the same impulse, grounded drag and airborne gravity used by the player. */
internal fun Story.dive(actor: Actor, foot: Vec3, face: Direction, arc: DiveArc) {
    var forward = arc.forward
    var lift = arc.lift
    var point = foot
    val path = buildList {
        do {
            point = point.add(face.stepX*forward,lift,face.stepZ*forward)
            forward *= if (isEmpty()) .91*.6 else .91
            lift = (lift-.08)*.98
            add(point)
        } while (point.y > foot.y-.125)
    }
    animate(path.size) { scene, tick ->
        scene.resolve(actor)?.ifPresent { it.setPos(path[tick-1]); it.deltaMovement = Vec3.ZERO }
    }
    remove(actor,path.size+17)
    waitFor(path.size)
    scene.effects().emitParticles(point.with(Direction.Axis.Y,foot.y-.1),
        scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH,Vec3(.0,.12,.0)),1.0f,12)
}
