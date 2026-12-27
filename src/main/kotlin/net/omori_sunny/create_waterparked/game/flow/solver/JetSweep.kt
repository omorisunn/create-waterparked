package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import kotlin.math.*

internal object JetSweep {
    private data class Mouth(val edge: FrozenEdge,val access: SlideSpaceAccess,val first: Boolean)
    fun flight(level: ServerLevel,access: SlideSpaceAccess,exit: JetExitInfo,
               all: Map<FlowSpaceKey.World, Pair<Collection<FrozenEdge>,SlideSpaceAccess>>): JetExitInfo {
        val mouths = buildList {
            for ((edges,space) in all.values) for (edge in edges) {
                if (edge.key == exit.edge) continue
                if (edge.openStart) add(Mouth(edge,space,true))
                if (edge.openEnd) add(Mouth(edge,space,false))
            }
        }
        return sweep(level,exit,access.toWorld(exit.origin),
            access.worldVector(exit.origin,exit.velocity).add(access.worldVelocityAt(exit.origin)),mouths,level.minBuildHeight)
    }

    /** The schematic has no carriers, tracked chunks or server. Its base plate is at y=0. */
    fun sceneFlight(level: Level, exit: JetExitInfo): JetExitInfo {
        require(exit.edge.space is FlowSpaceKey.Ponder)
        return sweep(level,exit,exit.origin,exit.velocity,emptyList(),0)
    }

    private fun sweep(level: Level, exit: JetExitInfo, origin: Vec3, launch: Vec3, mouths: List<Mouth>, floor: Int): JetExitInfo {
        var p = origin
        var v = launch
        val points = arrayListOf(JetPoint(.0,.0,p,v))
        val g = Vec3(.0,-32.0,.0)
        var target: SlideEdgeKey? = null
        var impact = JetImpact.NONE
        for (step in 0 until 160) {
            val dt = min(.05, .9/max(v.length(),.1))
            val end = p.add(v.scale(dt)).add(g.scale(.5*dt*dt))
            val a = BlockPos.containing(p); val b = BlockPos.containing(end)
            if (!level.hasChunksAt(a,b) || b.y < floor) { impact = JetImpact.UNKNOWN; break }
            var normal: Vec3? = null
            var fraction = 1.0
            val hit = level.clip(ClipContext(p,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,CollisionContext.empty()))
            if (hit.type != HitResult.Type.MISS) {
                val state = level.getFluidState(hit.blockPos)
                val h = hit.location
                val pool = !state.isEmpty && abs(h.y-hit.blockPos.y-state.getHeight(level,hit.blockPos)) < .002 && v.y < 0
                impact = if (pool) JetImpact.POOL else JetImpact.WALL
                fraction = (p.distanceTo(h)/max(1e-9,p.distanceTo(end))).coerceIn(0.0,1.0)
                normal = Vec3.atLowerCornerOf(hit.direction.normal)
            }
            for ((edge,other,first) in mouths) {
                val f = if (first) edge.frames.first() else edge.frames.last()
                val inward = f.tangent.scale(if (first) 1.0 else -1.0)
                val before = other.worldToLocal(p).subtract(f.center)
                val after = other.worldToLocal(end).subtract(f.center)
                val u = before.dot(inward); val w = after.dot(inward)
                if (u >= 0 || w < 0) continue
                val t = -u/(w-u)
                if (t >= fraction) continue
                val r = before.lerp(after,t)
                val angle = atan2(r.dot(f.up),r.dot(f.lateral))
                if (r.length() > f.wall(angle) || edge.interval(angle) == null) continue
                fraction = t; target = edge.key; impact = JetImpact.SLIDE; normal = other.toWorldNormal(inward).scale(-1.0)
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
