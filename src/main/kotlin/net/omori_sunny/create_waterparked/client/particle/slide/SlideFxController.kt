package net.omori_sunny.create_waterparked.client.particle.slide

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.omori_sunny.create_waterparked.client.WaterSlideSoundManager
import net.omori_sunny.create_waterparked.config.ModClientConfig as Config
import net.omori_sunny.create_waterparked.game.flow.api.*

/** Client thread only. Packet handlers enqueue after validation. Only Post tick may emit. */
object SlideFxController : SlideFxSink {
    private var input: SlideFxInputs? = null
    private var sink: AutoCloseable? = null
    val installed get() = input != null
    private var world: ClientLevel? = null
    private var player: LocalPlayer? = null
    private var epoch = Long.MIN_VALUE
    private val clock = FxClock()
    private var grid = FxContactGrid()
    private var spare = FxContactGrid()
    private var fx = FxEmitter()
    private var sources = FxSources(fx)
    private var batch: SlideFxBatch? = null
    private var incoming = arrayOfNulls<SlideFxEvent>(256)
    private var reading = arrayOfNulls<SlideFxEvent>(256)
    private var queued = 0
    private val seen = arrayOfNulls<SlideFxEvent>(512)
    private var cursor = 0
    private val commands = Array(64) { DoubleArray(7) }
    private var commandCount = 0
    private var entrySpeed = .0
    private var entryTick = Long.MIN_VALUE
    private var frameTime = 0L
    private var averageMs = 16.0
    private var pressure = 0
    private var steps = 0
    val budget get() = fx.budget
    val live get() = fx.pool.count
    internal val continuousBirths get() = fx.continuousBirths
    internal val fusionPairs get() = fx.fusion.pairs

    fun captureFrustum(event: RenderLevelStageEvent) {
        if (world != null && event.stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && event.camera === fx.camera)
            fx.capture(event.projectionMatrix,event.modelViewMatrix)
    }

    fun install(inputs: SlideFxInputs): AutoCloseable {
        sink?.close(); clear()
        input = inputs
        val handle = ClientFxEvents.register(this)
        sink = handle
        return AutoCloseable {
            if (sink === handle) { handle.close(); sink = null; input = null; clear() }
        }
    }

    fun clear() {
        batch?.remove(); batch = null
        if (world != null) {
            WaterSlideSoundManager.stopAll()
            // Drop all references to world, camera, field, player and adapter on unload.
            fx = FxEmitter(); sources = FxSources(fx)
        }
        world = null; player = null; epoch = Long.MIN_VALUE; clock.clear()
        grid.clear(); spare.clear(); clearPending()
        steps = 0; pressure = 0; averageMs = 16.0; frameTime = 0
    }

    private fun clearPending() {
        incoming.fill(null); reading.fill(null); seen.fill(null)
        queued = 0; cursor = 0; commandCount = 0
        entryTick = Long.MIN_VALUE; entrySpeed = .0
    }

    internal fun hintEntry(mc: Minecraft, speed: Double) {
        if (!mc.isSameThread || mc.isPaused || mc.level !== world || mc.player !== player) return
        entryTick = world?.gameTime ?: return
        entrySpeed = speed.coerceAtMost(64.0)
    }

    private fun bind(mc: Minecraft, inputs: SlideFxInputs): Boolean {
        val level = mc.level ?: return false
        val local = mc.player ?: return false
        val generation = inputs.epoch()
        if (level !== world || local !== player || epoch != generation) {
            clear(); world = level; player = local; epoch = generation
            fx.input = inputs; fx.level = level; fx.camera = mc.gameRenderer.mainCamera
            budget.frame(Config.splashMaxVisible(), Config.splashMaxQuads())
        } else if (clock.resync(level.gameTime)) {
            // A slow frame can span a server clock correction. Expire contacts
            // and queued bursts without rebuilding the pools or restarting sound.
            // The same frame still owns its birth limit, frustum and detail level.
            fx.reset(); sources.clear(); clearPending()
        }
        return !mc.isPaused
    }

    override fun offer(event: SlideFxEvent) {
        val src = event.source; val space = src.space as? FlowSpaceKey.World ?: return
        val mc = Minecraft.getInstance()
        if (!mc.isSameThread || !bind(mc,input ?: return)) return
        val level = mc.level ?: return
        if (space.dimension != level.dimension().location() || space.epoch != epoch ||
            level.gameTime-src.serverTick !in FxClock.EVENT_WINDOW || queued == incoming.size || src.strength <= .0) return
        if (event is SlideFxEvent.Splash && event.kind == SplashKind.POOL_IMPACT) {
            val v = src.velocity; val n = src.normal
            if (!FxImpactGate.downward(v.x,v.y,v.z,n?.x ?: .0,n?.y ?: 1.0,n?.z ?: .0)) return
        }
        for (e in seen) {
            val old = e?.source ?: continue
            if (old.sourceId != src.sourceId || old.sequence != src.sequence || old.space != space) continue
            if (e is SlideFxEvent.Sound && event is SlideFxEvent.Sound && event.sound == e.sound ||
                e is SlideFxEvent.Splash && event is SlideFxEvent.Splash && event.kind == e.kind) return
        }
        seen[cursor] = event; cursor = (cursor + 1) % seen.size
        incoming[queued++] = event
    }

    internal fun compatibility(level: ClientLevel, x: Double, y: Double, z: Double, vx: Double, vy: Double, vz: Double, sprite: Int) {
        if (level !== world || commandCount >= commands.size || Minecraft.getInstance().isPaused) return
        val a = commands[commandCount++]
        a[0] = x; a[1] = y; a[2] = z; a[3] = vx; a[4] = vy; a[5] = vz; a[6] = sprite.toDouble()
    }

    /** Invoke once per actual frame, not per level pass, eye, draw or camera. */
    fun frame() {
        steps = 0
        if (world == null) return
        budget.frame(Config.splashMaxVisible(),Config.splashMaxQuads())
        val now = System.nanoTime()
        if (frameTime != 0L && !Minecraft.getInstance().isPaused) {
            averageMs += (((now-frameTime)/1e6).coerceIn(1.0,100.0) - averageMs) * .06
            pressure = when { averageMs > 38 -> pressure+1; averageMs < 30 -> pressure-1; else -> 0 }
            if (pressure >= 15) { fx.detail = minOf(2,fx.detail+1); pressure = 0 }
            if (pressure <= -100) { fx.detail = maxOf(0,fx.detail-1); pressure = 0 }
        }
        frameTime = now
    }

    fun tick(mc: Minecraft) {
        val inputs = input ?: return
        if (mc.level == null || mc.player == null) { if (world != null) clear(); return }
        if (!bind(mc,inputs)) { incoming.fill(null); queued = 0; commandCount = 0; return }
        val level = world ?: return
        val now = level.gameTime
        if (!clock.advance(now)) return
        fx.tick = clock.tick
        if (spare.update(inputs,level.dimension().location(),grid)) {
            val old = grid; grid = spare; spare = old
        }
        WaterSlideSoundManager.begin(mc); grid.sound(fx.camera.position)
        val pending = queued; queued = 0
        val swap = reading; reading = incoming; incoming = swap
        fx.density = Config.splashDensity(); fx.rate = Config.splashMaxRate()
        val perTick = Config.splashMaxPerTick(); val frame = Config.splashMaxPerFrame(); val single = Config.splashMaxPerSource()
        val size = Config.splashPoolSize()
        val active = Config.splashEnabled() && fx.density > 0 && fx.rate > 0 && perTick > 0 && frame > 0 && single > 0 &&
            size > 0 && Config.splashMaxVisible() > 0 && Config.splashMaxQuads() > 0
        if (!active) { if (fx.enabled) { fx.reset(); sources.clear() } }
        else {
            fx.enabled = true; fx.pool.limit(size)
            fx.start(mc.options.particles().get(),perTick,frame,single)
        }
        val emit = active && steps++ < 2
        for (i in 0 until pending) {
            val e = reading[i] ?: continue; reading[i] = null
            if (now-e.source.serverTick !in FxClock.EVENT_WINDOW) continue
            WaterSlideSoundManager.event(e)
            if (active && e is SlideFxEvent.Splash) sources.event(e,emit)
        }
        if (emit) {
            sources.collect(mc,grid,if (now-entryTick in 0L..2L) entrySpeed else .0)
            for (i in 0 until commandCount) {
                val a = commands[i]; fx.legacy(a[0],a[1],a[2],a[3],a[4],a[5],a[6].toInt())
            }
            sources.rims(grid)
        }
        if (active) fx.finish() // even a skipped catch-up tick must retire stale fusion links
        commandCount = 0
        WaterSlideSoundManager.tick()
        // Vanilla can discard its queue on atlas reload or eviction without notifying the particle.
        val old = batch
        if (live == 0) { old?.remove(); batch = null }
        else if (old == null || !old.isAlive || fx.tick-old.heartbeat > 3) {
            old?.remove()
            val next = SlideFxBatch(level,fx); batch = next; mc.particleEngine.add(next)
        }
    }
}
