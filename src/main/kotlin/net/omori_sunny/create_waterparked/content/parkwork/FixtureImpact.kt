package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.WaterImpact
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import kotlin.math.abs

/** Only a direct hit trips a valve or hatch. It never fills the reservoir. */
internal object FixtureImpact : WaterImpact {
    override fun splash(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player) {
        if (hit.isInside || hit.type != HitResult.Type.BLOCK || !hit.direction.axis.isHorizontal) return
        val pos = hit.blockPos
        val point = hit.location
        val f = hit.direction

        // Check the enamel panel in local model pixels. Blasters pick the
        // cell outline, whereas thrown balloons strike the collision face.
        fun onPanel(x: Double, y: Double, z: Double, depth: Double): Boolean =
            abs(f.stepX*x+f.stepZ*z-depth) < .01 && abs(f.stepX*z-f.stepZ*x) <= 4.25 && y in 5.0..13.5

        if (state.block is MicroWaterparkBlock) {
            val be = MicroWaterWorld.loaded(level,pos) ?: return
            val outlined = MicroEdit.selected(hit,be)
            val slot = outlined ?: MicroEdit.cellAt(hit,false).index
            val cell = be.grid[slot] ?: return
            if (cell.part == MicroPartDef.BALL_SPOUT) return BallSpout.hit(level,be,slot,hit,player)
            if (cell.part != MicroPartDef.DRENCH_TANK || cell.face.direction != f || cell.phase != BucketPhase.FILL) return
            val c = MicroCoord(pos.asLong(),slot)
            val plane = if (outlined == null) MicroFixtureCollision.frontPlane(6.5) else 8.0
            if (!onPanel((3*point.x-c.x-.5)*16,(3*point.y-c.y)*16,(3*point.z-c.z-.5)*16,plane)) return
            if (!cell.openHatch()) return
            be.setChanged()
            MicroWaterWorld.wake(level,pos)
        } else {
            val root = when (val block = state.block) {
                is FixtureBlock -> pos
                is FixtureFrame -> block.owner(level,pos,state) ?: return
                else -> return
            }
            if (!level.isLoaded(root) || !level.worldBorder.isWithinBounds(root) || !level.mayInteract(player,root)) return
            val machine = level.machine(root) ?: return
            if (machine.spec.kind == WorkKind.BALL_SPOUT) return BallSpout.hit(level,root,machine,hit,player)
            if (machine.spec.kind != WorkKind.DRENCH_TANK || f != machine.facing || machine.cycle.phase != Phase.FILL) return
            if (!onPanel((point.x-root.x-.5)*16,(point.y-root.y)*16,(point.z-root.z-.5)*16,
                    5.0*machine.spec.size.span+1.5)) return
            val tank = machine.cycle
            if (!tank.openHatch()) return
            machine.changed()
        }
        level.playSound(null,pos,SoundEvents.IRON_TRAPDOOR_OPEN,SoundSource.BLOCKS,.55f,1.2f)
    }
}
