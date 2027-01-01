package net.omori_sunny.create_waterparked.game.water

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlock
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkFlow
import net.omori_sunny.create_waterparked.content.parkwork.WorkPart
import net.omori_sunny.create_waterparked.content.parkwork.portion
import net.omori_sunny.create_waterparked.game.flow.api.*

/** Server-only routing for one paid slide run. A transfer across a mouth
 * carries the same run id. Only terminal jets divide the source debit. */
internal class SlideRunoff {
    private var origin: FlowSpaceKey.World? = null
    private var ambiguous = false
    private val outlets = ArrayList<Flight?>()
    private val incoming = ArrayList<SlideEdgeKey>()
    private val links = HashMap<SlideEdgeKey, Flight>()
    private var cursor = 0

    fun source(space: FlowSpaceKey.World) {
        // Refuse conflicting packed ids instead of billing either tank twice.
        if (origin != null) ambiguous = true
        origin = space
    }

    fun arrival(target: SlideEdgeKey) { incoming.add(target) }

    fun exit(jet: JetExitInfo) {
        val target = jet.target
        if (target != null) {
            links.putIfAbsent(target, Flight(jet.flight, false))
        } else {
            // Keep a share for every miss, pool and blocked or unloaded branch.
            outlets.add(if (jet.impact == JetImpact.WALL) Flight(jet.flight, true) else null)
        }
    }

    fun deliver(level: ServerLevel, space: FlowSpaceKey.World, amount: Int): Int {
        if (amount <= 0 || origin != space || ambiguous || outlets.isEmpty()) return 0
        var verified = incoming.isEmpty()
        val count = outlets.size
        var accepted = 0
        for (i in 0 until minOf(amount, count)) {
            val hit = outlets[(cursor + i) % count]?.hit(level) ?: continue
            if (!verified) {
                // A donor may have disappeared while its receiver is solving.
                // Check the chain once, and only for a viable landing.
                for (j in incoming.indices) if (links[incoming[j]]?.clear(level) != true) return 0
                verified = true
            }
            accepted += ParkworkFlow.deliver(level, hit, portion(amount, i, count))
        }
        // Tiny payments must eventually reach every branch. Rejected water
        // spills here, never at the next outlet or a neighbouring microcell.
        cursor = (cursor + amount % count) % count
        return accepted
    }

    /** A published trajectory can live for 40 ticks. Keep only geometry and
     * clip it against current chunks and shapes before accepting a payment. */
    private class Flight(private val path: List<JetPoint>, private val terminal: Boolean) {
        private val end = if (!terminal) null else path.lastOrNull()?.let { point ->
            point.normal?.let { BlockPos.containing(point.position.add(it.scale(-1e-5))) }
        }
        private var segments: Array<WaterRay>? = null
        private fun rays(): Array<WaterRay> = segments ?: Array(path.size - 1) { i ->
            val a = path[i].position
            val b = path[i + 1].position
            // VoxelShape.clip excludes a hit exactly at the end of the ray.
            val to = if (terminal && i == path.size - 2) b.add(b.subtract(a).normalize().scale(.001)) else b
            WaterRay(a, to)
        }.also { segments = it }

        fun clear(level: ServerLevel): Boolean {
            if (path.size < 2) return false
            for (ray in rays()) {
                if (!ray.loaded(level) || level.clip(ray).type != HitResult.Type.MISS) return false
            }
            return true
        }

        fun hit(level: ServerLevel): BlockHitResult? {
            val pos = end ?: return null
            if (path.size < 2 || !level.isLoaded(pos)) return null
            val block = level.getBlockState(pos).block
            if (block !is WorkPart && block !is MicroWaterparkBlock) return null
            val rays = rays()
            for (i in rays.indices) {
                val ray = rays[i]
                if (!ray.loaded(level)) return null
                val hit = level.clip(ray)
                if (hit.type == HitResult.Type.MISS) continue
                return hit.takeIf { i == rays.lastIndex && it.blockPos == pos &&
                    it.location.distanceToSqr(path.last().position) < 1e-8 }
            }
            return null
        }
    }
}
