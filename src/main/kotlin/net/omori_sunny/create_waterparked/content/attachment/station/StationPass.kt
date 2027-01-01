package net.omori_sunny.create_waterparked.content.attachment.station

import net.minecraft.world.entity.Entity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager as Manager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTriggerSpec
import net.omori_sunny.create_waterparked.content.attachment.SlideSweep
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

/** Walk the track in travel order, including short bends crossed entirely within a tick. */
internal object StationPass {
    fun commit(
        access: SlideSpaceAccess, rider: Entity, trajectory: SlideTrajectory, start: Double, end: Double,
        timeScale: Double, view: SlideFlowReadView = ServerFlowViews
    ) {
        val level = access.level
        if (access.space is SlideSpace.Contraption || !Manager.hasStations(level) ||
            rider.level() !== level || rider.isSpectator || !rider.isAlive || rider.isRemoved) return
        val space = ServerWaterSimulation.spaceKey(access)
        val seat = rider.vehicle
        SlideSweep.walk(trajectory, start, end) { a, b ->
            traverse(access, space, a, b, view, false) { host, station, from, to ->
                val fraction = (from / (from - to)).coerceIn(.0, 1.0)
                val speed = (a.speed + fraction * (b.speed - a.speed)) * timeScale
                station.pass(level, host, rider, speed)
                // A redstone consumer may replace a later host or even end this ride.
                rider.isRemoved || !rider.isAlive || rider.level() !== level || rider.vehicle !== seat
            }
        }
    }

    fun limit(access: SlideSpaceAccess, a: SlideSample, b: SlideSample,
              view: SlideFlowReadView = ServerFlowViews): Double {
        if (!a.inTube || access.space is SlideSpace.Contraption || !Manager.hasBrakes(access.level)) return 1.0
        var limit = 1.0
        traverse(access, ServerWaterSimulation.spaceKey(access), a, b, view, true) { host, station, from, to ->
            limit = minOf(limit, station.scale(access.level, host, from, to))
            false
        }
        return limit
    }

    private inline fun traverse(
        access: SlideSpaceAccess, space: FlowSpaceKey, a: SlideSample, b: SlideSample,
        view: SlideFlowReadView, braking: Boolean,
        act: (SlideAttachmentBlockEntity, RideStation, Double, Double) -> Boolean
    ): Boolean {
        val start = a.flowEdge ?: return false
        val end = b.flowEdge ?: return false
        if (start.space != space || end.space != space || start.branch != 0 || end.branch != 0) return false
        val level = access.level
        val first = view.field(start) ?: return false
        val second = if (start == end) first else view.field(end) ?: return false
        if (first.edge != start || second.edge != end ||
            first.primaryDirection != start.primaryDirection || second.primaryDirection != end.primaryDirection ||
            first.generation != a.flowGeneration || second.generation != b.flowGeneration) return false
        val lookup = Manager.arcAt ?: return false
        return SlideSweep.spans(start, a.arc, first.length, end, b.arc, second.length) { edge, from, to ->
            if (from == to) return@spans false
            val hosts = Manager.onEdge(level, edge)
            if (hosts.isEmpty()) return@spans false
            val forward = to > from
            for (i in hosts.indices) {
                val host = hosts[if (forward) i else hosts.lastIndex - i]
                val role = host.type()?.trigger as? SlideAttachmentTriggerSpec.Crossing ?: continue
                if (role.brakes != braking) continue
                val entry = host.entry ?: continue
                if (entry.curveA.asLong() != edge.primaryStart || entry.curveB.asLong() != edge.primaryEnd) continue
                val at = lookup(edge, entry.t) ?: continue
                if (!at.isFinite() || !braking && !StationRules.crosses(from, to, at)) continue
                if (host.entry !== entry || host.isRemoved || host.level !== level ||
                    access.getBlockEntity(host.blockPos) !== host || !Manager.connected(level, host) ||
                    SlideSpace.ofLevelAndSub(level, host.blockPos) != access.space ||
                    SlideSpace.ofLevelAndSub(level, entry.curveA) != access.space ||
                    SlideSpace.ofLevelAndSub(level, entry.curveB) != access.space) continue
                val station = host.attachment() as? RideStation ?: continue
                if (act(host, station, from - at, to - at)) return@spans true
            }
            false
        }
    }
}
