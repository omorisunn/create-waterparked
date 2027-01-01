package net.omori_sunny.create_waterparked.game.cargo

import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.flow.api.*
import kotlin.math.*

/** Server-thread only. The service owns every stack between the two inventories. */
object SlideCargoServer : SlideCargoApi {
    private var installed: AutoCloseable? = null
    private class Ledger(val level: ServerLevel, val data: SlideCargoData)
    private class Tap(val spec: ExtractorTap, val receiver: CargoReceiver)
    private val dimensions = hashMapOf<FlowSpaceKey.Main, Ledger>()
    private val taps = hashMapOf<SlideEdgeKey, List<Tap>>()
    private var busy = false
    private var sequence = 0L
    private var epochFor: ((ServerLevel) -> Long)? = null

    fun start(server: MinecraftServer, epoch: (ServerLevel) -> Long, arcAt: (SlideEdgeKey, Float) -> Double?) {
        stop()
        epochFor = epoch
        SlideAttachmentManager.arcAt = arcAt
        for (level in server.allLevels) ledger(level)
        installed = SlideCargoApi.register(this)
    }

    internal fun unload(level: ServerLevel) {
        // SavedData owns the parcels. Only release routing and observer state.
        dimensions.entries.removeIf { (space, ledger) ->
            if (ledger.level !== level) return@removeIf false
            taps.keys.removeIf { it.space == space }
            CargoUpdates.unload(space)
            true
        }
    }

    fun stop() {
        installed?.close(); installed = null
        taps.clear(); dimensions.clear(); epochFor = null; SlideAttachmentManager.arcAt = null
        CargoUpdates.clear()
    }

    private fun ledger(level: ServerLevel): Pair<FlowSpaceKey.Main, Ledger> {
        val key = FlowSpaceKey.Main(epochFor!!(level), level.dimension().location())
        val value = dimensions[key]?.takeIf { it.level === level } ?: Ledger(level, SlideCargoData.get(level, key)).also { dimensions[key] = it }
        return key to value
    }

    private fun valid(port: CargoPort): Ledger? {
        val space = port.edge.space as? FlowSpaceKey.Main ?: return null
        val ledger = dimensions[space] ?: return null
        if (!ledger.level.server.isSameThread || !SlideAttachmentManager.livePort(ledger.level, port)) return null
        return ledger
    }

    private inline fun <T> locked(action: () -> T): T {
        check(!busy); busy = true
        return try { action() } finally { busy = false }
    }

    override fun inject(port: CargoPort, stack: ItemStack, simulate: Boolean): ItemStack {
        if (busy || stack.isEmpty || !ModConfig.slideCargo()) return stack.copy()
        val (level, data) = valid(port)?.let { it.level to it.data } ?: return stack.copy()
        val field = ServerFlowViews.field(port.edge) ?: return stack.copy()
        val sample = ServerFlowViews.surface(field, port.s, .5) ?: return stack.copy()
        if (field.geometryRev != port.geometryRev || sample.signedV == 0.0 || !level.isLoaded(BlockPos.containing(sample.surface)) ||
            data.parcels.size >= ModConfig.cargoMaxPerDimension() || data.nextId == Long.MAX_VALUE ||
            data.parcels.values.count { it.edge == port.edge } >= ModConfig.cargoMaxPerEdge() ||
            data.parcels.values.any { it.edge == port.edge && abs(it.s - port.s) < .22 }) return stack.copy()
        val accepted = CargoRules.accept(stack.count, min(stack.count, stack.maxStackSize), simulate) { amount ->
            locked {
                val p = Parcel(data.nextId, port, field.edge, port.s, sample.signedV.coerceIn(-48.0, 48.0), stack.copyWithCount(amount), point(sample))
                data.parcels[p.id] = p; data.nextId++; data.setDirty()
                fx(level, p, sample, SplashKind.INJECT)
            }
        }
        return stack.copyWithCount(stack.count - accepted)
    }

    override fun registerExtractor(tap: ExtractorTap, receiver: CargoReceiver): AutoCloseable {
        val key = tap.port.edge
        val current = Tap(tap, receiver)
        taps[key] = (taps[key].orEmpty().filterNot { it.spec.port.host == tap.port.host } + current)
            .sortedWith(compareBy({ it.spec.port.s }, { it.spec.port.host }))
        return AutoCloseable {
            val remaining = taps[key].orEmpty().filterNot { it === current }
            if (remaining.isEmpty()) taps.remove(key) else taps[key] = remaining
        }
    }

    override fun extract(tap: ExtractorTap, parcelId: Long, simulate: Boolean): Int {
        if (busy) return 0
        val ledger = valid(tap.port) ?: return 0
        val p = ledger.data.parcels[parcelId] ?: return 0
        if (p.orphan || p.edge != tap.port.edge || abs(p.s - tap.port.s) > 1e-6) return 0
        val target = taps[p.edge]?.firstOrNull { it.spec == tap } ?: return 0
        return offer(ledger, p, target.receiver, simulate, false).coerceAtLeast(0)
    }

    override fun recover(source: CargoPort, parcelId: Long, receiver: CargoReceiver, simulate: Boolean): Int {
        if (busy) return 0
        val ledger = valid(source) ?: return 0
        val p = ledger.data.parcels[parcelId] ?: return 0
        if (!p.orphan || p.source.host != source.host || p.source.edge != source.edge || p.source.bindingRev != source.bindingRev) return 0
        return offer(ledger, p, receiver, simulate, true).coerceAtLeast(0)
    }

    // Negative means a filter mismatch; zero means backpressure. An uncertain external commit is never retried.
    private fun offer(ledger: Ledger, p: Parcel, receiver: CargoReceiver, simulate: Boolean, recovery: Boolean): Int = locked {
        if (p.isolated) return@locked 0
        try {
            val rest = receiver.accept(p.stack.copy(), simulate) ?: return@locked -1
            require(rest.isEmpty || ItemStack.isSameItemSameComponents(p.stack, rest))
            CargoRules.accept(p.stack.count, p.stack.count - rest.count, simulate) { n ->
                p.stack.shrink(n)
                if (p.stack.isEmpty) ledger.data.parcels.remove(p.id)
                ledger.data.setDirty()
                if (!recovery) ServerFlowViews.field(p.edge)?.let { ServerFlowViews.surface(it, p.s, .5) }
                    ?.let { fx(ledger.level, p, it, SplashKind.EXTRACT) }
            }
        } catch (e: Exception) {
            if (!simulate) { p.isolated = true; ledger.data.setDirty() }
            CreateWaterparked.LOGGER.error("Invalid receiver response for cargo {}", p.id, e)
            0
        }
    }

    fun tick(level: ServerLevel) {
        if (installed == null || busy) return
        val (key, ledger) = ledger(level)
        SlideAttachmentManager.updatePorts(level, key)
        val data = ledger.data
        data.parcels.values.forEach { it.moving = false }
        if (ModConfig.slideCargo()) {
            for (p in data.parcels.values.toList()) {
                if (p.isolated || !level.isLoaded(BlockPos.containing(p.lastSafe))) continue
                val a = BlockPos.of(p.edge.primaryStart); val b = BlockPos.of(p.edge.primaryEnd)
                if (!level.isLoaded(a) || !level.isLoaded(b)) continue
                val first = level.getBlockEntity(a) as? WaterslideAnchorBlockEntity
                val second = level.getBlockEntity(b) as? WaterslideAnchorBlockEntity
                if (p.orphan || first == null || second == null ||
                    (b !in first.anchorPeerCurvesView && a !in second.anchorPeerCurvesView)) {
                    p.orphan = true
                    val pos = BlockPos.of(p.source.host)
                    val be = if (level.isLoaded(pos)) level.getBlockEntity(pos) as? SlideAttachmentBlockEntity else null
                    if (be != null && be.bindingRev == p.source.bindingRev && be.entry?.curveA?.asLong() == p.source.edge.primaryStart &&
                        be.entry?.curveB?.asLong() == p.source.edge.primaryEnd) {
                        val receiver = be.getBehaviour(PortInventory.TYPE)
                        if (receiver != null && receiver.input && offer(ledger,p,receiver::receive,true,true) > 0)
                            offer(ledger,p,receiver::receive,false,true)
                    }
                    if (!p.stack.isEmpty && !p.isolated) eject(ledger, p, null)
                    data.setDirty(); continue
                }
                if (b !in first.anchorPeerCurvesView || a !in second.anchorPeerCurvesView) continue
                val field = ServerFlowViews.field(p.edge) ?: continue
                if (field.primaryDirection != p.edge.primaryDirection) {
                    p.s = field.length - p.s; p.v = -p.v; p.edge = field.edge; data.setDirty()
                }
                p.s = p.s.coerceIn(0.0, field.length)
                val u = field.signedSpeedAt(p.s) ?: 0.0
                if (p.v == 0.0 && u == 0.0) continue
                p.v = CargoRules.speed(p.v, u)
                data.setDirty()
                if (u != 0.0 && p.v != 0.0) {
                    val before = p.s
                    move(ledger, p, field)
                    p.moving = p.v != 0.0 && (before != p.s || field.edge != p.edge)
                }
            }
        }
        CargoUpdates.send(level, key, data.parcels.values)
    }

    private fun move(ledger: Ledger, p: Parcel, initial: SlideSurfaceField) {
        var field = initial
        var distance = abs(p.v) * .05 + p.carry
        p.carry = 0.0
        repeat(16) {
            val forward = p.v > 0
            val sign = if (forward) 1.0 else -1.0
            val from = p.s
            val span = field.sample(if (!forward && from > 0) Math.nextDown(from) else from) ?: return
            if (span.flowSign == 0) return
            val limit = if (forward) span.s1 else span.s0
            var to = if (forward) min(from + distance, limit) else max(from - distance, limit)
            val gate = SlideAttachmentManager.cargoStop(ledger.level, field, from, to)
            if (gate != null) to = gate
            // Check all intermediate chunks, including a short corner cut at high speed.
            val steps = ceil(abs(to - from) * 4).toInt().coerceAtLeast(1)
            for (i in 1..steps) {
                val s = from + (to - from) * i / steps
                val sample = ServerFlowViews.surface(field, s, .5) ?: return
                if (!ledger.level.isLoaded(BlockPos.containing(sample.surface))) return
            }
            val ordered = taps[field.edge].orEmpty()
            for (tap in if (forward) ordered else ordered.asReversed()) {
                val port = tap.spec.port
                if (!CargoRules.crosses(from, to, port.s) || port.geometryRev != field.geometryRev || valid(port) !== ledger) continue
                val atPort = ServerFlowViews.surface(field, port.s, .5) ?: return
                p.s = port.s; p.lastSafe = point(atPort)
                val probe = offer(ledger, p, tap.receiver, true, false)
                val result = if (probe > 0) offer(ledger, p, tap.receiver, false, false) else probe
                if (p.stack.isEmpty || p.isolated) return
                if (result >= 0 && !tap.spec.bypassWhenFull) {
                    p.s = port.s - sign * min(1e-5, abs(port.s - from)); p.v = 0.0; return
                }
            }
            val sample = ServerFlowViews.surface(field, to, .5) ?: return
            p.s = to; p.lastSafe = point(sample); p.spin = (p.spin + (to - from) / .15) % (2 * PI)
            distance -= abs(to - from)
            if (gate != null) { p.v = 0.0; return }
            if (to != (if (forward) field.length else 0.0)) {
                if (distance < 1e-7 || to != limit) return
                return@repeat
            }
            val end = if (forward) field.edge.primaryEnd else field.edge.primaryStart
            val anchor = ledger.level.getBlockEntity(BlockPos.of(end)) as? WaterslideAnchorBlockEntity ?: return
            val peers = anchor.anchorPeerCurvesView.keys.filter { it.asLong() != field.edge.primaryStart && it.asLong() != field.edge.primaryEnd }
            if (peers.isEmpty()) { eject(ledger, p, sample); return }
            val next = peers.mapNotNull { peer ->
                val target = ServerFlowViews.field(SlideEdgeKey(field.edge.space, end, peer.asLong())) ?: return@mapNotNull null
                val dir = if (target.edge.primaryStart == end) 1 else -1
                val wet = target.sample(if (dir == 1) 0.0 else target.length) ?: return@mapNotNull null
                if (wet.flowSign != dir || wet.fluidKey != span.fluidKey) null else Triple(target, wet, dir)
            }.sortedWith(compareByDescending<Triple<SlideSurfaceField, WetSpan, Int>> { it.second.runId == span.runId }
                .thenByDescending { it.second.fluxQ }.thenBy { it.first.edge.minPacked }.thenBy { it.first.edge.maxPacked }).firstOrNull() ?: return
            if (ledger.data.parcels.values.count { it.edge == next.first.edge } >= ModConfig.cargoMaxPerEdge()) return
            field = next.first
            val start = if (next.third == 1) 0.0 else field.length
            val entry = ServerFlowViews.surface(field, start, .5) ?: return
            if (!ledger.level.isLoaded(BlockPos.containing(entry.surface))) return
            p.edge = field.edge; p.s = start; p.v = abs(p.v) * next.third; p.lastSafe = point(entry)
            fx(ledger.level, p, entry, SplashKind.TRANSFER)
            if (distance < 1e-7) return
        }
        p.carry = distance.coerceIn(0.0, 2.4)
    }

    private fun point(sample: SurfaceSample) = sample.surface.add(sample.normal.scale(.15))

    private fun eject(ledger: Ledger, p: Parcel, sample: SurfaceSample?) = locked {
        val level = ledger.level
        val pos = p.lastSafe
        if (!level.isLoaded(BlockPos.containing(pos))) return@locked
        val item = ItemEntity(level, pos.x, pos.y, pos.z, p.stack.copy())
        item.deltaMovement = sample?.tangent?.scale(p.v / 20) ?: Vec3.ZERO
        item.setDefaultPickUpDelay()
        if (item.spawnCargo()) {
            ledger.data.parcels.remove(p.id); ledger.data.setDirty()
            if (sample != null) fx(level, p, sample, SplashKind.EJECT)
        }
    }

    private fun fx(level: ServerLevel, p: Parcel, sample: SurfaceSample, kind: SplashKind) {
        try {
            val velocity = when (kind) {
                SplashKind.INJECT -> sample.normal.scale(-3.0).add(sample.tangent.scale(.2 * p.v))
                SplashKind.EXTRACT -> sample.normal.scale(3.0).add(sample.tangent.scale(.2 * p.v))
                else -> sample.tangent.scale(p.v)
            }
            ServerFxEvents.offer(SlideFxEvent.Splash(SlideFxSource(p.edge.space, p.id, ++sequence,
                level.gameTime, sample.surface, velocity, sample.fluid, 1.0, sample.normal, sample.tangent), kind))
        } catch (e: Exception) {
            CreateWaterparked.LOGGER.warn("Cargo FX sink failed after commit", e)
        }
    }
}
