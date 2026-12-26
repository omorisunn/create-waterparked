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
    private data class Known(val edge: SlideEdgeKey, val count: Int, val moving: Boolean)
    private val observers = WeakHashMap<ServerPlayer, MutableMap<Long, Known>>()
    fun clear() = observers.clear()

    fun send(level: ServerLevel, space: FlowSpaceKey.Main, parcels: Collection<Parcel>) {
        for (player in level.players()) {
            val known = observers.getOrPut(player) { hashMapOf() }
            val gone = known.keys.toMutableSet()
            val changes = arrayListOf<SlideCargoPayloads.Change>()
            for (p in parcels) {
                if (player.distanceToSqr(p.lastSafe) > 96 * 96 || p.orphan) continue
                gone.remove(p.id)
                val old = known[p.id]
                val state = Known(p.edge, p.stack.count, p.moving)
                if (state == old && (level.gameTime + p.id) % 10 != 0L) continue
                val full = old == null || old.count != state.count || old.edge.space != space || (level.gameTime + p.id) % 100 == 0L
                known[p.id] = state
                changes += SlideCargoPayloads.Change(p.id, SlideCargoPayloads.State(p.edge,
                    ServerFlowViews.field(p.edge)?.geometryRev ?: -1L, p.s, if (p.moving) p.v else 0.0, p.spin, p.lastSafe,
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
