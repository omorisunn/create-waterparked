package net.omori_sunny.create_waterparked.client.water.sync

import net.minecraft.client.Minecraft
import net.minecraft.network.Connection
import net.minecraft.world.level.Level
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation as Store
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.network.WaterslideWaterSyncPayload
import net.omori_sunny.create_waterparked.network.flow.*

/** All mutations on the game thread; render workers see only complete immutable snapshots. */
object FlowReceiver {
    private class Pending(val revision: Long, count: Int, val started: Long) {
        val pages = FlowPages.Assembly(count)
    }
    private val pending = LinkedHashMap<FlowSpaceKey.World, Pending>()
    private val applied = HashMap<FlowSpaceKey.World, Long>()
    private class Retry(var after: Long, var attempts: Int = 0)
    private val retry = LinkedHashMap<FlowSpaceKey.World,Retry>()
    private var connection: Connection? = null
    private var active: Level? = null
    private var ticks = 0L
    private var nextRequest = 0L
    fun clear() {
        pending.clear(); applied.clear(); retry.clear(); active = null; connection = null; nextRequest = 0
    }
    private fun attached(c: Connection): Boolean {
        if (Minecraft.getInstance().connection?.connection !== c) return false
        if (connection !== c) { clear(); Store.clearWorld(); connection = c }
        return true
    }
    fun receive(p: WaterslideWaterSyncPayload, c: Connection) {
        if (!attached(c) || p.revision <= (applied[p.space] ?: 0L)) return
        val prev = pending[p.space]
        if (prev != null && prev.revision > p.revision) return
        if (prev == null && pending.size >= 128) { defer(p.space); return }
        val slot = if (prev?.revision == p.revision) prev else Pending(p.revision, p.count, ticks).also { pending[p.space] = it }
        if (slot.pages.complete) return
        try {
            require(slot.pages.count == p.count)
            val remaining = FlowPages.MAX_TOTAL * 2 - pending.values.sumOf { it.pages.bytes }
            slot.pages.offer(p.index, p.bytes, remaining)
        } catch (bad: IllegalArgumentException) {
            pending.remove(p.space); defer(p.space)
        }
    }
    fun fx(e: SlideFxEvent, c: Connection) {
        val k = e.source.space as? FlowSpaceKey.World ?: return
        if (attached(c) && k.dimension == Minecraft.getInstance().level?.dimension()?.location() && k.epoch == Store.currentEpoch()) ClientFxEvents.offer(e)
    }
    private fun defer(k: FlowSpaceKey.World) {
        if (retry.size < 1024 && !SlideClientSession.isReplayView()) retry.putIfAbsent(k,Retry(ticks+1))
    }
    private fun replay(level: Level) {
        // A recording can supply later pages, but cannot answer a resend request.
        if (SlideClientSession.isReplayView()) return retry.clear()
        if (ticks < nextRequest || pending.size >= 128) return
        val now = level.dimension().location()
        val it = retry.entries.iterator()
        while (it.hasNext()) {
            val (k,ticket) = it.next()
            if (k.dimension != now) { if (ticks-ticket.after > 200) it.remove(); continue }
            if (k in pending || ticks < ticket.after) continue
            it.remove()
            if (ticket.attempts >= 3 || Store.hasEpoch() && k.epoch != Store.currentEpoch()) continue
            PacketDistributor.sendToServer(FlowRequest(k))
            nextRequest = ticks+40
            // A dimension switch or server-side throttle can discard the request.
            retry[k] = Retry(ticks+80,ticket.attempts+1)
            return
        }
    }
    fun tick() {
        ticks++
        val mc = Minecraft.getInstance()
        val level = mc.level
        if (active !== level) {
            for (k in applied.keys) defer(k)
            applied.clear()
            Store.clearWorld(); active = level
        }
        if (level != null && connection != null && mc.connection?.connection === connection && retry.isNotEmpty()) replay(level)
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val (k, slot) = it.next()
            val age = ticks - slot.started
            if (level == null || level.dimension().location() != k.dimension || mc.connection?.connection !== connection) {
                if (age > 200) it.remove()
                continue
            }
            if (!slot.pages.complete) {
                if (age > 80) { it.remove(); defer(k) }
                continue
            }
            it.remove()
            if (Store.hasEpoch() && k.epoch != Store.currentEpoch()) continue
            try {
                Store.publish(k, FlowWire.decodePages(level.registryAccess(), k, slot.pages))
                applied[k] = slot.revision
                retry.remove(k)
            } catch (bad: RuntimeException) {
                CreateWaterparked.LOGGER.warn("Rejected flow revision {} in {}", slot.revision, k, bad)
                defer(k)
            }
        }
    }
}
