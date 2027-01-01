package net.omori_sunny.create_waterparked.content.river

import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.game.cancelBlockTicksAfter

/** No ticker or saved player data. Check once after load, then only during a run and its finish pulse. */
internal class RiverSprintBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(ModBlockEntities.BRASS_RIVER_SPRINT_TARGET_BE, pos, state) {
    private var run: RiverSprint? = null
    private var bank = Direction.NORTH
    private var winner: SprintPhase? = null
    private var until = 0L
    private var refreshOnLoad = false
    var lastTicks = 0
        private set

    private fun crew(player: Player) = player.isAlive && !player.isSpectator && player !is FakePlayer

    /** Read just the source below the hull centre. A nearby jet, waterlogged deck or slide is insufficient. */
    private fun position(world: ServerLevel, boat: InflatableBoat1x2Entity): RiverPoint? {
        if (boat.level() !== world || !boat.isAlive || boat.isPassenger || boat.slidePose != null ||
            boat.pose == Pose.SITTING || boat.noPhysics || boat.isNoGravity ||
            boat.passengers.none { it is Player && crew(it) }) return null
        val offset = RiverPoint.from(boat.x - worldPosition.x - .5, boat.z - worldPosition.z - .5,
            bank.stepX, bank.stepZ)
        if (!offset.inside) return null
        val bottom = boat.boundingBox.minY
        val cell = BlockPos.containing(boat.x, bottom - .025, boat.z)
        if (worldPosition.y - cell.y !in 1..2 || !world.isLoaded(cell) || !world.worldBorder.isWithinBounds(cell))
            return null
        val state = world.getBlockState(cell)
        if (!state.`is`(Blocks.WATER) || !state.fluidState.isSource ||
            cell.y.toDouble() + state.fluidState.ownHeight - bottom !in -.025..0.5) return null
        return offset
    }

    private fun publish(world: ServerLevel, phase: SprintPhase): Boolean {
        if (blockState.getValue(PHASE) == phase) return true
        if (!world.setBlockAndUpdate(worldPosition, blockState.setValue(PHASE, phase))) return false
        return !isRemoved && world.getBlockEntity(worldPosition) === this && blockState.getValue(PHASE) == phase
    }

    private fun display(world: ServerLevel, ticks: Int) {
        if (ticks == lastTicks && !refreshOnLoad) return
        refreshOnLoad = false
        lastTicks = ticks
        // Like Create's notifyGatherers, but never load a neighbouring chunk to find a link.
        for (side in Direction.entries) {
            val near = worldPosition.relative(side)
            if (!world.isLoaded(near)) continue
            val link = world.getBlockEntity(near) as? DisplayLinkBlockEntity ?: continue
            if (link.activeSource is RiverSprintDisplaySource && link.sourcePosition == worldPosition)
                link.tickSource()
        }
    }

    private fun reset(world: ServerLevel) {
        run = null
        winner = null
        until = 0L
        publish(world, SprintPhase.IDLE)
    }

    private fun follow(world: ServerLevel, race: RiverSprint): InflatableBoat1x2Entity? {
        val before = blockState.getValue(PHASE)
        val boat = world.getEntity(race.boat) as? InflatableBoat1x2Entity
        val point = boat?.let { position(world, it) }
        if (point == null || blockState.getValue(HORIZONTAL_FACING) != bank || before != race.phase ||
            !race.observe(world.gameTime, point)) {
            reset(world)
            return null
        }
        if (!publish(world, race.phase)) return null
        if (race.phase.ready && !before.ready)
            world.playSound(null, worldPosition, SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.BLOCKS, .55f, 1.6f)
        return boat
    }

    fun strike(world: ServerLevel, player: Player): Int {
        if (isRemoved || level !== world || winner != null || !crew(player) || player.level() !== world) return 0
        val now = world.gameTime
        val race = run
        if (race == null) {
            if (blockState.getValue(PHASE) != SprintPhase.IDLE) return 0
            bank = blockState.getValue(HORIZONTAL_FACING)
            val boat = player.vehicle as? InflatableBoat1x2Entity
            val launched = boat?.let { position(world, it) }?.let { RiverSprint.launch(boat.uuid, now, it) }
            if (launched == null) return 0
            run = launched
            if (!publish(world, launched.phase)) return 0
            world.scheduleTick(worldPosition, blockState.block, launched.nextCheck)
            display(world, 0)
            return 1
        }

        val boat = follow(world, race) ?: return 0
        if (player.vehicle !== boat) {
            if (player.isPassenger || !player.onGround() || player.abilities.flying || player.isInWater ||
                !worldPosition.closerToCenterThan(player.position(), 12.0) || !race.assist()) return 0
            return 1
        }

        val result = race.award() ?: return 0
        run = null
        winner = result
        until = now + RiverSprint.HOLD
        if (!publish(world, result)) return 0
        world.scheduleTick(worldPosition, blockState.block, RiverSprint.HOLD)
        display(world, race.elapsed)
        world.sendParticles(ParticleTypes.SPLASH, boat.x, boat.y + .25, boat.z, 14, .65, .1, .65, .08)
        world.playSound(null, boat.blockPosition(), SoundEvents.PLAYER_SPLASH, SoundSource.BLOCKS, .8f, 1.25f)
        return result.progress / 3 - 2
    }

    fun live(phase: SprintPhase, now: Long): Boolean =
        if (phase.won) winner == phase && until - now in 1..RiverSprint.HOLD
        else run?.phase == phase

    fun sample(world: ServerLevel) {
        if (refreshOnLoad) display(world, lastTicks)
        val race = run
        val delay = when {
            race != null -> {
                if (follow(world, race) == null) return
                race.nextCheck
            }
            live(blockState.getValue(PHASE), world.gameTime) -> (until - world.gameTime).toInt()
            else -> return reset(world)
        }
        world.scheduleTick(worldPosition, blockState.block, delay)
    }

    override fun onChunkUnloaded() {
        run = null
        winner = null
        until = 0L
        lastTicks = 0
        super.onChunkUnloaded()
    }

    override fun onLoad() {
        super.onLoad()
        val world = level as? ServerLevel ?: return
        // The chunk saves scheduled ticks even though the run and its time are transient.
        // Vanilla deduplicates by position and block, so a saved 40-tick finish would
        // otherwise win over our one-tick refresh. Only replace this marker's later tick.
        val here = worldPosition
        val block = blockState.block
        world.cancelBlockTicksAfter(here, block, world.gameTime + 1)
        refreshOnLoad = true
        world.scheduleTick(here, block, 1)
    }
}
