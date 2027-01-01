package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld

/** Use vanilla's inside-block callbacks on resolved ball motion. An empty
 * court does no entity search, even when its goals are fully charged. */
internal object PoloGoal {
    fun touch(level: Level, pos: BlockPos, state: BlockState, entity: Entity) {
        if (entity !is BeachBallEntity || level !is ServerLevel) return
        val shot = entity.poloShot ?: return
        val from = shot.from ?: return
        if (shot.rebound != null || !entity.isAlive || !entity.isAddedToLevel ||
            entity.noPhysics || entity.isPassenger || entity.isVehicle) return
        // The last resolved substep can clear the line and then touch a
        // recessed rear support. Let an existing passage finish against the
        // actual endpoint. A collision can never begin a new passage.
        if (entity.horizontalCollision && shot.passage == null) return

        val block = state.block
        if (block is MicroWaterparkBlock) {
            val host = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: return
            if (host.readOnly || host.isRemoved) return
            val root = host.blockPos
            // Only the top row leaves a ball's full height clear. Each
            // whistle guards one narrow lane directly under the cell.
            host.grid.each { slot, cell ->
                if (slot < 18 || cell.part != MicroPartDef.POLO_GOAL || cell.flow != 0 ||
                    cell.phase != BucketPhase.FILL || cell.water != cell.part.capacity) return@each
                val face = cell.face.direction
                val mouth = PoloMouth.MICRO
                val x = root.x+(slot%3+.5)/3
                val z = root.z+(slot/3%3+.5)/3
                val hit = mouth.crossing(face,x,root.y,z,shot,from,entity.position()) ?: return@each
                val kick = mouth.rebound(face,x,z,entity.position())
                if (!clear(level,root,face,entity,hit,kick) || host.grid[slot] !== cell || !cell.scoreGoal()) return@each
                shot.rebound = kick
                host.setChanged()
                MicroWaterWorld.wake(level,root)
                signal(level,root,entity)
                return
            }
            return
        }

        // The mutable position supplied by Entity can refer to a frame.
        // Resolve the loaded owner before using its facing or hot state.
        val root = when (block) {
            is FixtureBlock -> if (block.spec.kind == WorkKind.POLO_GOAL) pos.immutable() else return
            is FixtureFrame -> block.owner(level,pos,state) ?: return
            else -> return
        }
        val goal = level.getBlockState(root).block as? FixtureBlock ?: return
        if (goal.spec.kind != WorkKind.POLO_GOAL) return
        val machine = level.machine(root) ?: return
        val cycle = machine.cycle
        if (machine.signal != 0 || cycle.phase != Phase.FILL || cycle.water != cycle.capacity) return
        val face = machine.facing
        val mouth = PoloMouth.entries[goal.spec.size.span]
        val hit = mouth.crossing(face,root.x+.5,root.y,root.z+.5,shot,from,entity.position()) ?: return
        val kick = mouth.rebound(face,root.x+.5,root.z+.5,entity.position())
        if (!clear(level,root,face,entity,hit,kick) || !goal.intact(level,root) || !cycle.scoreGoal()) return
        shot.rebound = kick
        machine.changed()
        signal(level,root,entity)
    }

    /** Require connected open pool sources under the whole ball and just
     * in front of it. Check only after a legal crossing, not on approach. */
    private fun clear(level: ServerLevel, root: BlockPos, face: Direction,
                      ball: BeachBallEntity, hit: Vec3, kick: Vec3): Boolean {
        val water = root.below()
        // Four blocks can cross at most one chunk boundary. Check the far
        // end explicitly, including on northbound and westbound returns.
        if (level.isOutsideBuildHeight(water) || !FixtureFlow.inputsLoaded(level,root,0) ||
            !level.isLoaded(root.relative(face,4))) return false

        val r = BeachBallMotion.RADIUS
        val p = BlockPos.MutableBlockPos()
        val x2 = hit.x+face.stepX*2*r
        val z2 = hit.z+face.stepZ*2*r
        for (x in Mth.floor(minOf(hit.x,x2)-r)..Mth.floor(maxOf(hit.x,x2)+r))
            for (z in Mth.floor(minOf(hit.z,z2)-r)..Mth.floor(maxOf(hit.z,z2)+r)) {
                p.set(x,water.y,z)
                if (!level.worldBorder.isWithinBounds(p) || !level.isLoaded(p)) return false
                val source = level.getBlockState(p)
                if (!source.`is`(Blocks.WATER) || !source.fluidState.isSource) return false
                p.move(Direction.UP)
                if (p == root) continue
                val roof = level.getBlockState(p)
                if (roof.isAir) continue
                val frame = roof.block as? FixtureFrame ?: return false
                if (frame.anchor(p,roof) != root) return false
            }
        return level.noCollision(ball,ball.boundingBox.expandTowards(kick))
    }

    private fun signal(level: ServerLevel, root: BlockPos, ball: BeachBallEntity) {
        level.playSound(null,root,SoundEvents.NOTE_BLOCK_BELL.value(),SoundSource.BLOCKS,.8f,1.5f)
        level.gameEvent(ball,GameEvent.ENTITY_ACTION,root)
    }
}
