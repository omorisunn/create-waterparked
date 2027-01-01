package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import kotlin.math.abs

/** A direct hit on one of two valves serves a floating ball. No entity
 * searches on idle ticks and no queued entity reference across chunk loads. */
internal object BallSpout {
    private val balls: EntityTypeTest<Entity, BeachBallEntity> = EntityTypeTest.forClass(BeachBallEntity::class.java)

    /** Positive is to the right as seen from the bank, facing the pool. */
    internal fun valve(face: Direction, span: Int, x: Double, y: Double, z: Double): BallServe? {
        val across = face.stepX*z-face.stepZ*x
        val depth = -face.stepX*x-face.stepZ*z
        val half = BallServe.panelWidth(span)
        val plane = if (span == 0) MicroFixtureCollision.frontPlane(7.0) else 8*span-1.0
        // The micro outline is one cell. Its projectile collision grid also
        // rounds this rear plate to the cell boundary.
        if (abs(depth-plane) > .01 || abs(across) !in .5..half || y !in 5.0..14.0) return null
        return BallServe.of(span,across > 0.0)
    }

    fun source(root: BlockPos, face: Direction, span: Int) =
        root.relative(face,if (span < 2) 1 else 2).below()

    fun hit(level: ServerLevel, root: BlockPos, machine: ParkworkMachine, hit: BlockHitResult, player: Player) {
        val face = machine.facing
        val cycle = machine.cycle
        if (hit.direction != face.opposite || cycle.phase != Phase.FILL) return
        val span = machine.spec.size.span
        val p = hit.location
        val serve = valve(face,span,(p.x-root.x-.5)*16,(p.y-root.y)*16,(p.z-root.z-.5)*16) ?: return
        val source = source(root,face,span)
        val block = level.getBlockState(root).block as? FixtureBlock ?: return
        serve(level,root,source,face,player,serve,cycle.water,cycle.capacity,
            clear = {
                block.intact(level,root) &&
                    ParkworkFlow.trace(level,root,face,machine.spec.jets.single()).hit?.blockPos == source
            },
            release = {
                if (level.machine(root) !== machine || machine.facing != face || !cycle.serveBall()) false
                else { machine.changed(); true }
            })
    }

    fun hit(level: ServerLevel, host: MicroWaterparkBlockEntity, slot: Int, hit: BlockHitResult, player: Player) {
        if (host.isRemoved || host.readOnly) return
        val cell = host.grid[slot] ?: return
        val face = cell.face.direction
        if (hit.direction != face.opposite || cell.phase != BucketPhase.FILL) return
        val root = host.blockPos
        val origin = MicroCoord(root.asLong(),slot)
        val p = hit.location
        val serve = valve(face,0,(p.x*3-origin.x-.5)*16,(p.y*3-origin.y)*16,(p.z*3-origin.z-.5)*16) ?: return
        val source = source(root,face,0)
        serve(level,root,source,face,player,serve,cell.water,cell.part.capacity,
            clear = { clearStream(level,host,BallStream(origin,cell.face),source) },
            release = {
                if (host.isRemoved || host.readOnly || host.grid[slot] !== cell || cell.face.direction != face ||
                    !cell.serveBall()) false
                else {
                    host.setChanged()
                    MicroWaterWorld.wake(level,root)
                    true
                }
            })
    }

    fun clearStream(level: ServerLevel, host: MicroWaterparkBlockEntity, stream: BallStream, source: BlockPos): Boolean {
        val end = source.asLong()
        var previous = stream.origin
        for (i in 1..BallStream.STEPS) {
            val c = stream.point(i).cell()
            if (c == previous) continue
            if (c.host == stream.origin.host) {
                if (host.grid[c.index] != null) return false
            } else if (c.host != end && !level.isEmptyBlock(BlockPos.of(c.host))) return false
            previous = c
        }
        return true
    }

    private fun serve(level: ServerLevel, root: BlockPos, source: BlockPos, face: Direction, player: Player,
                      serve: BallServe, water: Int, capacity: Int, clear: () -> Boolean, release: () -> Boolean) {
        if (water != capacity) return

        val last = source.relative(face,serve.blocks)
        val lane = AABB.encapsulatingFullBlocks(root, last).inflate(1.0,0.0,1.0)
        if (!level.worldBorder.isWithinBounds(lane) || level.isOutsideBuildHeight(source) ||
            level.isOutsideBuildHeight(last.above(5)) ||
            !level.hasChunksAt(BlockPos.containing(lane.minX,lane.minY,lane.minZ),
                BlockPos.containing(lane.maxX,lane.maxY,lane.maxZ))) return ParkFeedback.error(player)

        if (!level.mayInteract(player,source) || !level.mayInteract(player,source.above())) return
        val state = level.getBlockState(source)
        if (!state.`is`(Blocks.WATER) || !state.fluidState.isSource) return ParkFeedback.error(player)
        if (!level.isEmptyBlock(source.above())) return ParkFeedback.error(player)
        val mark = Vec3.atBottomCenterOf(source).add(.0,state.fluidState.getHeight(level,source).toDouble(),.0)
        val candidates = ArrayList<BeachBallEntity>(2)
        level.getEntities(balls,AABB.ofSize(mark,1.0,.36,1.0),{
            it.isAlive && !it.isPassenger && !it.isVehicle && abs(it.x-mark.x) <= .5 && abs(it.z-mark.z) <= .5
        },candidates,2)
        if (candidates.size > 1) return ParkFeedback.error(player)
        val ball = candidates.firstOrNull() ?: return ParkFeedback.error(player)
        if (abs(ball.y+BeachBallMotion.RADIUS-mark.y) > .16 || abs(ball.deltaMovement.y) > .16)
            return ParkFeedback.error(player)

        val velocity = serve.impulse(mark,face,ball.position()) ?: return ParkFeedback.error(player)
        // Check the initial stroke only. Later bounces off nets and score targets
        // belong to the ordinary ball simulation, including in multiplayer.
        if (!level.noCollision(ball,ball.boundingBox.expandTowards(velocity)) || !clear()) return ParkFeedback.error(player)
        if (!ball.isAlive || !release()) return

        // A thrown balloon also tries an area push after hitting the valve.
        // Count this as its hit so that the same throw cannot add a second kick.
        ball.allowHit(player)
        ball.deltaMovement = velocity
        ball.hasImpulse = true
        ball.hurtMarked = true
        level.playSound(null,root,SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,.65f,1.7f-serve.lift.toFloat())
        level.gameEvent(player,GameEvent.ENTITY_ACTION,root)
    }
}
