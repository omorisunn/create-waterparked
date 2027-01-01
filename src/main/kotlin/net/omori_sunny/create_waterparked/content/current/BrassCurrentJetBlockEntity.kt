package net.omori_sunny.create_waterparked.content.current

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.kinetics.BrakedCrossShaftBlock
import net.omori_sunny.create_waterparked.content.pool.PoolLane
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import kotlin.math.abs

internal class BrassCurrentJetBlockEntity(pos: BlockPos, state: BlockState) :
    KineticBlockEntity(ModBlockEntities.BRASS_CURRENT_JET_BE, pos, state) {
    private var beam: Beam? = null

    override fun initialize() {
        super.initialize()
        val world = level as? ServerLevel ?: return
        if (!isRemoved && !isChunkUnloaded) BrakedCrossShaftBlock.refreshBrake(world, blockPos)
    }

    override fun tick() {
        super.tick()
        val world = level ?: return
        if (isRemoved || isChunkUnloaded || blockState.getValue(POWERED)) return
        val rpm = getSpeed()
        if (rpm == 0f || world.gameTime % CurrentMotion.PERIOD != 0L) return
        val limit = CurrentMotion.range(rpm)
        if (limit == 0) return
        val facing = blockState.getValue(HORIZONTAL_FACING)
        // Only the geometry is cached. A newly placed obstacle must stop the very next pulse.
        val ray = beam?.takeIf { it.facing == facing && it.limit == limit && it.origin == blockPos }
            ?: Beam(blockPos, facing, limit).also { beam = it }
        ray.pulse(world, rpm)
    }

    private class Beam(val origin: BlockPos, val facing: Direction, val limit: Int) {
        private val first = origin.relative(facing)
        private val dx = facing.stepX
        private val dz = facing.stepZ
        private val x = first.x + .5
        private val z = first.z + .5
        private val area = AABB(first).expandTowards(dx * (limit - 1.0), .0, dz * (limit - 1.0))
        private val cursor = BlockPos.MutableBlockPos()
        private val reach = CurrentMotion.Reach()
        private val phase = origin.x + origin.y + 2 * origin.z

        private val firstChunk = ChunkPos.asLong(first)
        private var loadedChunk = firstChunk

        fun pulse(world: Level, rpm: Float) {
            if (!world.isClientSide) {
                val surface = height(world, first)
                if (surface == 0f) return
                val flow = CurrentFlow.of(world)
                begin()
                val speed = CurrentMotion.target(rpm)
                flow.forEachContact(world, area) { drive(world, flow, it, speed, surface) }
                return
            }

            val flow = CurrentFlow.of(world)
            val rider = flow.localMover(world)?.takeIf { area.intersects(it.boundingBox) }
            // Stagger outlets along a row. Distant jets need no client-side entity queries.
            val pulse = world.gameTime / CurrentMotion.PERIOD + phase
            val bubbles = pulse % 3L == 0L
            if (rider == null && !bubbles) return
            val surface = height(world, first)
            if (surface == 0f) return
            val speed = CurrentMotion.target(rpm)
            if (bubbles) {
                // Alternate between the two slots either side of the hub.
                val sign = if (pulse and 1L == 0L) -1 else 1
                val side = sign * (.125 + world.random.nextDouble() * .14)
                world.addParticle(ParticleTypes.BUBBLE, x - dx * .42 - dz * side, origin.y + .48,
                    z - dz * .42 + dx * side, dx * (speed + .15), .012, dz * (speed + .15))
            }
            if (rider != null) {
                begin()
                drive(world, flow, rider, speed, surface)
            }
        }

        /** The first source has just passed a loaded-chunk check. Never carry that verdict to another pulse. */
        private fun begin() {
            reach.reset()
            loadedChunk = firstChunk
        }

        private fun sample(world: Level): Float {
            val chunk = ChunkPos.asLong(cursor)
            if (chunk != loadedChunk) {
                if (!world.isLoaded(cursor)) return 0f
                loadedChunk = chunk
            }
            return loadedHeight(world, cursor)
        }

        private fun drive(world: Level, flow: CurrentFlow, entity: Entity, speed: Double, surface: Float) {
            val rx = entity.x - x
            val rz = entity.z - z
            val along = rx * dx + rz * dz
            val across = rz * dx - rx * dz
            if (!across.isFinite() || abs(across) >= 1.5) return
            val reached = reach.allows(along, limit) { step ->
                cursor.setWithOffset(origin, dx * step, 0, dz * step)
                sample(world) > 0f
            }
            if (!reached) return

            // Wide hulls can overlap the jet with their centre in a neighbouring block.
            cursor.set(entity.x, origin.y.toDouble(), entity.z)
            val rxBlock = cursor.x - origin.x
            val rzBlock = cursor.z - origin.z
            val onLane = rxBlock * dz == rzBlock * dx && reach.verified(rxBlock * dx + rzBlock * dz)
            val water = if (onLane) surface else sample(world)
            if (water == 0f || entity.boundingBox.minY > origin.y.toDouble() + water + .025) return
            flow.offer(entity, origin.asLong(), dx, dz, along, across, speed)
        }
    }

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        val world = level ?: return false
        // Create's stress formatter reads the local client's language and units.
        if (world.isClientSide) super.addToGoggleTooltip(tooltip, isPlayerSneaking)
        val limit = CurrentMotion.range(speed)
        val paused = blockState.getValue(POWERED)
        if (paused || limit == 0) {
            tooltip.add(label(if (paused) "paused" else "drive"))
            return true
        }

        // The reach scan already stops on the first gap. Reuse that position when the player sneaks.
        val facing = blockState.getValue(HORIZONTAL_FACING)
        val cursor = blockPos.mutable()
        var length = 0
        var unloaded = false
        while (length < limit) {
            cursor.move(facing)
            if (!world.isLoaded(cursor)) {
                unloaded = true
                break
            }
            if (loadedHeight(world, cursor) == 0f) break
            length++
        }
        if (length > 0) tooltip.add(label("reach", length, limit))
        if (length < limit && (length == 0 || isPlayerSneaking)) {
            val reason = when {
                unloaded -> "unloaded"
                length == 0 -> "water"
                else -> "gap"
            }
            tooltip.add(PoolLane.notice(PREFIX + reason, cursor.takeIf { isPlayerSneaking }))
        }
        return true
    }

    private fun label(key: String, vararg args: Any) = Component.translatable(PREFIX + key, *args)

    companion object {
        private const val PREFIX = "block.create_waterparked.brass_current_jet."

        private fun height(world: Level, cursor: BlockPos): Float =
            if (world.isLoaded(cursor)) loadedHeight(world, cursor) else 0f

        private fun loadedHeight(world: Level, cursor: BlockPos): Float {
            val state = world.getBlockState(cursor)
            if (!state.`is`(Blocks.WATER)) return 0f
            val fluid = state.fluidState
            return if (fluid.isSource) fluid.ownHeight else 0f
        }
    }
}
