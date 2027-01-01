package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.isRayLoaded
import net.omori_sunny.create_waterparked.game.physics.PoolSurfaceClip
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import kotlin.math.*

internal object JetSweep {
    /** Edge lookup accepts either endpoint order. A flight snapshot must also carry
     * the current receiver direction, even when a rebuilt lip is in the same place. */
    fun sameFlight(a: JetExitInfo, b: JetExitInfo) = a.target == b.target &&
        a.target?.primaryDirection == b.target?.primaryDirection && a.impact == b.impact && a.flight == b.flight

    private class Mouth(val edge: FrozenEdge, first: Boolean) {
        val frame = if (first) edge.frames.first() else edge.frames.last()
        val inward = if (first) frame.tangent else frame.tangent.reverse()
        // The profile interpolates between float samples. Leave room for rounding at either end.
        val radius = SlideAnchorLiftContract.innerRadius(frame.radius.toDouble(),frame.maxMultiplier.toDouble()) + 1e-5
    }
    class Crossing(val edge: SlideEdgeKey, val fraction: Double, val inward: Vec3)

    /** The grid lives with the immutable local geometry. A moving carrier only changes the
     * endpoints passed to crossing(). A bucket keeps the original edge order for exact ties. */
    class MouthIndex(edges: Collection<FrozenEdge>) {
        private val mouths = buildList {
            for (edge in edges) {
                if (edge.openStart) add(Mouth(edge,true))
                if (edge.openEnd) add(Mouth(edge,false))
            }
        }
        val empty get() = mouths.isEmpty()
        private val padding = 2.0
        // Bound the number of buckets per opening even for very large custom profiles.
        private val cellSize = max(8.0,2*((mouths.maxOfOrNull { it.radius } ?: 0.0)+padding))
        private fun cell(x: Double) = floor(x/cellSize).toInt()
        private val cells = HashMap<Long,MutableList<Mouth>>()
        init {
            if (mouths.size > 8) for (mouth in mouths) {
                val c = mouth.frame.center
                val r = mouth.radius+padding
                for (x in cell(c.x-r)..cell(c.x+r)) for (y in cell(c.y-r)..cell(c.y+r))
                    for (z in cell(c.z-r)..cell(c.z+r))
                        cells.getOrPut(BlockPos.asLong(x,y,z)) { ArrayList() }.add(mouth)
            }
        }

        fun crossing(a: Vec3,b: Vec3,source: SlideEdgeKey,limit: Double): Crossing? {
            // For a step shorter than the padding, every possible hit is indexed at its start.
            // A scaled receiver can make a world step much longer in local space.
            val candidates = if (cells.isEmpty() || abs(a.x-b.x)>padding || abs(a.y-b.y)>padding ||
                abs(a.z-b.z)>padding) mouths else cells[BlockPos.asLong(cell(a.x),cell(a.y),cell(a.z))] ?: return null
            var fraction = limit
            var nearest: Mouth? = null
            for (i in candidates.indices) {
                val mouth = candidates[i]
                if (mouth.edge.key == source) continue
                val f = mouth.frame
                val before = a.subtract(f.center)
                val u = before.dot(mouth.inward)
                if (u >= 0) continue
                val after = b.subtract(f.center)
                val w = after.dot(mouth.inward)
                if (w < 0) continue
                val t = -u/(w-u)
                if (t >= fraction) continue
                val r = before.lerp(after,t)
                if (r.lengthSqr() > mouth.radius*mouth.radius) continue
                val angle = atan2(r.dot(f.up),r.dot(f.lateral))
                if (r.length() > f.wall(angle) || mouth.edge.interval(angle) == null) continue
                fraction = t
                nearest = mouth
            }
            return nearest?.let { Crossing(it.edge.key,fraction,it.inward) }
        }
    }

    /** Access objects are valid only for this main-thread sweep, never retained by the index. */
    class Receiver(val index: MouthIndex, val access: SlideSpaceAccess)
    fun flight(level: ServerLevel,access: SlideSpaceAccess,exit: JetExitInfo,receivers: List<Receiver>): JetExitInfo =
        sweep(level,exit,access.toWorld(exit.origin),
            access.worldVector(exit.origin,exit.velocity).add(access.worldVelocityAt(exit.origin)),receivers,level.minBuildHeight)

    /** The schematic has no carriers, tracked chunks or server. Its base plate is at y=0. */
    fun sceneFlight(level: Level, exit: JetExitInfo): JetExitInfo {
        require(exit.edge.space is FlowSpaceKey.Ponder)
        return sweep(level,exit,exit.origin,exit.velocity,emptyList(),0)
    }

    private fun sweep(level: Level, exit: JetExitInfo, origin: Vec3, launch: Vec3, receivers: List<Receiver>, floor: Int): JetExitInfo {
        var p = origin
        var v = launch
        val points = arrayListOf(JetPoint(.0,.0,p,v))
        val g = Vec3(.0,-32.0,.0)
        var target: SlideEdgeKey? = null
        var impact = JetImpact.NONE
        for (step in 0 until 160) {
            val dt = min(.05, .9/max(v.length(),.1))
            val end = p.add(v.scale(dt)).add(g.scale(.5*dt*dt))
            if (end.y < floor || !level.isRayLoaded(p,end)) { impact = JetImpact.UNKNOWN; break }
            var normal: Vec3? = null
            var fraction = 1.0
            val hit = level.clip(PoolSurfaceClip(p,end))
            if (hit.type != HitResult.Type.MISS) {
                val state = level.getFluidState(hit.blockPos)
                val h = hit.location
                val pool = !state.isEmpty && abs(h.y-hit.blockPos.y-state.getHeight(level,hit.blockPos)) < .002 && v.y < 0
                impact = if (pool) JetImpact.POOL else JetImpact.WALL
                fraction = (p.distanceTo(h)/max(1e-9,p.distanceTo(end))).coerceIn(0.0,1.0)
                normal = Vec3.atLowerCornerOf(hit.direction.normal)
            }
            for (receiver in receivers) {
                val other = receiver.access
                // An unobstructed step owns its endpoint. The next step starts on the
                // mouth plane, so it cannot cross that plane again. Existing hits win ties.
                val limit = if (impact == JetImpact.NONE) Double.POSITIVE_INFINITY else fraction
                val crossing = receiver.index.crossing(other.worldToLocal(p),other.worldToLocal(end),exit.edge,limit) ?: continue
                fraction = crossing.fraction
                target = crossing.edge
                impact = JetImpact.SLIDE
                normal = other.toWorldNormal(crossing.inward).scale(-1.0)
            }
            val duration = dt*fraction
            val q = p.lerp(end,fraction)
            v = v.add(g.scale(duration))
            if (duration > 1e-7) points.add(JetPoint(points.last().time+duration,points.last().distance+p.distanceTo(q),q,v,normal))
            if (impact != JetImpact.NONE) break
            p = q
        }
        return JetExitInfo(exit.edge,exit.s,exit.origin,exit.velocity,exit.frame,exit.fluid,exit.fluxQ,exit.runId,target,points,impact)
    }
}
