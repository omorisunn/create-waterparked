package net.omori_sunny.create_waterparked.game.cargo

import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.core.component.DataComponents
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.network.SlideCargoPayloads
import java.util.WeakHashMap

internal object CargoUpdates {
    private class Known(val edge: SlideEdgeKey, val rev: Long, val count: Int, val projection: CargoProjection)
    private val observers = WeakHashMap<ServerPlayer, MutableMap<Long, Known>>()
    fun clear() = observers.clear()
    fun unload(space: FlowSpaceKey.Main) {
        observers.entries.removeIf { (_, known) ->
            known.values.removeIf { it.edge.space == space }
            known.isEmpty()
        }
    }

    fun send(level: ServerLevel, space: FlowSpaceKey.Main, parcels: Collection<Parcel>) {
        for (player in level.players()) {
            val known = observers.getOrPut(player) { hashMapOf() }
            val gone = known.keys.toMutableSet()
            val changes = arrayListOf<SlideCargoPayloads.Change>()
            for (p in parcels) {
                if (player.distanceToSqr(p.lastSafe) > 96 * 96 || p.orphan) continue
                gone.remove(p.id)
                val old = known[p.id]
                val rev = ServerFlowViews.field(p.edge)?.geometryRev ?: -1L
                val tick = level.gameTime
                if (old != null && old.count == p.stack.count && old.projection.moving == p.moving &&
                    old.edge == p.edge && old.edge.primaryDirection == p.edge.primaryDirection && old.rev == rev &&
                    (tick + p.id) % 10 != 0L && (!p.moving || !old.projection.diverges(tick, p.lastSafe))) continue
                val full = old == null || old.count != p.stack.count || old.edge.space != space || (tick + p.id) % 100 == 0L
                known[p.id] = Known(p.edge, rev, p.stack.count, CargoProjection(tick, p.lastSafe, p.moving, old?.projection))
                changes += SlideCargoPayloads.Change(p.id, SlideCargoPayloads.State(p.edge,
                    rev, p.s, if (p.moving) p.v else 0.0, p.spin, p.lastSafe,
                    if (full) ItemStack(p.stack.item, p.stack.count).also { icon ->
                        p.stack.get(DataComponents.CUSTOM_MODEL_DATA)?.let { icon.set(DataComponents.CUSTOM_MODEL_DATA, it) }
                        p.stack.get(DataComponents.DYED_COLOR)?.let { icon.set(DataComponents.DYED_COLOR, it) }
                    } else ItemStack.EMPTY))
            }
            for (id in gone) { known.remove(id); changes += SlideCargoPayloads.Change(id, null) }
            for (batch in changes.chunked(32)) PacketDistributor.sendToPlayer(player, SlideCargoPayloads(space, level.gameTime, batch))
        }
    }
}
