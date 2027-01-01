package net.omori_sunny.create_waterparked.client.parkwork

import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.particle.parkParticleBudget
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.parkwork.Jet
import net.omori_sunny.create_waterparked.content.parkwork.NozzleMotion
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import java.util.IdentityHashMap
import kotlin.math.abs

/** Lazily sample what is actually drawn. Several game ticks may elapse between
 * frames. Repeated passes in a single tick must reuse hits, including misses. */
internal class FoamSources<T : Any> {
    private val cache = IdentityHashMap<T,Int>()
    private var tick = Long.MIN_VALUE

    fun clear() {
        cache.clear()
        tick = Long.MIN_VALUE
    }

    inline fun index(now: Long, key: T, begin: () -> Unit, sample: () -> Int): Int {
        if (tick != now) {
            cache.clear()
            tick = now
            begin()
        }
        return cache.getOrPut(key,sample)
    }
}

/** Only a descending, server-clipped stream can leave foam on an exposed pool.
 * Do the fluid and light lookups at most once per tick, in stable nozzle order.
 * Each patch is one quad on the same translucent pass as the stream. */
internal object JetFoam {
    private const val CAPACITY = 48
    private class Patch {
        var index = 0
        var stop = 0
        var location = Vec3.ZERO
        var light = 0
        var seed = 0
        var alpha = 0
        var next = -1
    }

    private val patches = Array(CAPACITY) { Patch() }
    private val sources = FoamSources<BlockEntity>()
    private val pos = BlockPos.MutableBlockPos()
    private var size = 0
    private var limit = 0
    private var perSource = 0
    private var checks = 0

    fun clear() = sources.clear()

    private fun begin() {
        size = 0
        limit = minOf(parkParticleBudget(CAPACITY),ModClientConfig.splashMaxPerTick(),
            ModClientConfig.splashMaxVisible(),ModClientConfig.splashMaxPerFrame(),ModClientConfig.splashPoolSize())
        perSource = if (limit == 0) 0 else minOf(12,ModClientConfig.splashMaxPerSource())
        checks = 3*limit
    }

    // A two-tick chord can undershoot the true parabola by 1/16 block.
    fun matches(height: Double, surface: Double, descent: Double): Boolean =
        descent > 0 && height - surface in -0.01..0.069

    private fun sample(be: BlockEntity, level: Level, face: Direction, jets: List<Jet>, ends: IntArray, eye: Vec3): Int {
        val bound = minOf(size + perSource,limit)
        if (size >= bound || checks <= 0 || jets.size != ends.size) return -1
        val start = size
        var head = -1
        val base = be.blockPos
        for (i in ends.indices) {
            val stop = ends[i]
            if (stop >= 0) continue
            val jet = jets[i]
            val t = -stop/ParkworkFlow.STEPS
            val descent = 2*t-jet.dy
            if (jet.straightUp || descent <= 0) continue
            val p = ParkworkFlow.point(jet,t,face)
            val x = base.x+p.x
            val y = base.y+p.y
            val z = base.z+p.z
            if (eye.distanceToSqr(x,y,z) > 24*24) continue
            if ((start until size).any { patches[it].location.distanceToSqr(p) < .16 }) continue
            if (checks-- <= 0) break
            pos.set(x,y-.08,z)
            if (!level.hasChunkAt(pos)) continue
            val state = level.getBlockState(pos)
            if (!state.`is`(Blocks.WATER) || !state.fluidState.isSource) continue
            val surface = pos.y + state.fluidState.ownHeight.toDouble()
            if (!matches(y,surface,descent)) continue
            pos.move(Direction.UP)
            if (!level.getBlockState(pos).isAir) continue
            val spot = patches[size]
            spot.index = i
            spot.stop = stop
            spot.location = Vec3(p.x,surface+.012-base.y,p.z)
            spot.light = LevelRenderer.getLightColor(level,pos)
            spot.seed = base.hashCode()+i*7
            spot.alpha = (80 + descent*7).toInt().coerceAtMost(238)
            spot.next = head
            head = size++
            if (size >= bound) break
        }
        return head
    }

    fun render(be: BlockEntity, level: Level, face: Direction, jets: List<Jet>,
               ends: IntArray, eye: Vec3, water: WaterRibbons, motion: NozzleMotion?, now: Double) {
        var index = sources.index(level.gameTime,be,::begin) { sample(be,level,face,jets,ends,eye) }
        while (index >= 0) {
            val spot = patches[index]
            if (spot.index < ends.size && ends[spot.index] == spot.stop) {
                // Keep the cached hit stable across passes, but light up the
                // patch only when the front actually reaches the pool.
                val amount = motion?.get(spot.index)?.at(now,jets[spot.index],-spot.stop/ParkworkFlow.STEPS) ?: 1.0
                val alpha = (spot.alpha*amount).toInt()
                if (alpha > 0) water.foam(spot.location,spot.light,spot.seed,alpha)
            }
            index = spot.next
        }
    }
}
