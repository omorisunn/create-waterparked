package net.omori_sunny.create_waterparked.game.water.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.parkwork.Mooring
import net.omori_sunny.create_waterparked.content.parkwork.BucketMotion
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform
import net.omori_sunny.create_waterparked.content.parkwork.SprayRing
import net.omori_sunny.create_waterparked.content.parkwork.portion
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val MICRO_STEP_TICKS = 2

// A deferred fall leaves DUMP's clock frozen. Only the first paid step advances it from zero.
internal fun BucketPhase.startsDraining(paid: Boolean, elapsedTicks: Long) =
    this == BucketPhase.DUMP && paid && elapsedTicks == MICRO_STEP_TICKS.toLong()

internal val MicroCell.firstBucketDrain get() =
    part == TIPPING_BUCKET && phase.startsDraining(flow > 0,(phase.duration-remaining).toLong())

/** A single, non-recursive hydraulic step. Topology is rebuilt only on a layout or drive change. */
class MicroNetworkSolver(
    private val nodes: Map<MicroCoord, MicroCell>,
    private val routeBudget: Int = 4096,
    probe: MicroFallTracer.Probe = MicroFallTracer.Probe { _, b -> b }
) {
    /** Ponder and headless fluid tests have no riders. Live world probes also
     * have to clear the swept deck before a pressure step can be committed. */
    internal interface LiftSafety {
        fun raise(pos: MicroCoord, from: Int, to: Int): Boolean
    }
    private val liftSafety = probe as? LiftSafety
    internal interface BubbleProbe {
        fun reserveRise(pos: MicroCoord, cell: MicroCell): Boolean
    }
    private val bubbleProbe = probe as? BubbleProbe
    data class Result(val loss: Int, val pumped: Int, val sprayed: Int, val recycled: Int, val deferred: Boolean,
                      val generatedByFluid: Map<FluidKey,Int>, val lostByFluid: Map<FluidKey,Int>) {
        val generated get() = generatedByFluid.values.sum()
    }
    private class Node(val pos: MicroCoord, val c: MicroCell) {
        val neighbours = arrayOfNulls<Node>(6)
        val outgoing = mutableListOf<Edge>()
        var pressure = 0
        var distance = Int.MAX_VALUE
        var incoming = 0
        var incomingKey: FluidKey? = null
        var sheetFlow = 0
        var previousPath = emptyList<MicroPoint>()
        var row: List<Node>? = null
        var upstream: Node? = null
        var routeHosts: Set<Long>? = null
        var outgoingMb = 0
        var impact = 0
        var key = -1L
        val creative get() = c.part == CREATIVE_PUMP
        val available get() = (if (creative) c.rate else c.water) - outgoingMb
        val liquid get() = if (creative) c.selected else c.content
        fun accepts(key: FluidKey) = c.accepts(key) && (incomingKey == null || incomingKey == key)
        val room get() = if (c.phase != BucketPhase.FILL) 0 else c.part.capacity - c.water - incoming
        fun key() = c.word.toLong() or (if (c.open) 1L shl 22 else 0L) or
            (if (c.part == BRASS_PUMP || creative) (c.rate.toLong() shl 23) or (c.head.toLong() shl 29) else 0L)
    }
    private data class Edge(val a: Node, val b: Node, val d: MicroFace, val pump: Node, val pressure: Int)
    private data class Visit(val n: Node, val cost: Int, val depth: Int, val order: Int, val parent: Visit?, val d: MicroFace?)
    private data class Suction(val pump: Node, val ports: List<Node>, val sources: List<Node>)
    private val graph = nodes.toSortedMap().mapValues { Node(it.key,it.value) }
    private val ordered = graph.values.toList()
    private val suction = mutableListOf<Suction>()
    private val spillwayPorts = ArrayList<Node>()
    private val creativePumps = ordered.filter { it.creative }
    private val fluidPorts = ordered.filter { it.c.part == FLUID_PORT }
    // A part's type is immutable. Keep the sorted order of possible emitters,
    // then recheck mode, pressure, bucket phase and liquid each step.
    private val emitters = ordered.filter {
        when (it.c.part) {
            FLUME, FLUME_SPILLWAY, SHOWERHEAD, FOUNTAIN_NOZZLE, TIPPING_BUCKET, SPLASH_WHEEL -> true
            else -> it.c.part.fixture != null
        }
    }

    // Per-solver scratch. A step is synchronous and never enters another step.
    private val portPass = ArrayList<Node>()
    private val outlets = Array(4) { MicroFace.entries[it] }
    private val poweredQueue = ArrayDeque<Node>()
    private val tracer = MicroFallTracer(nodes,probe)
    private var fallCursor = 0
    private var canSpray = false
    private val winners = mutableMapOf<Pair<Node,Node>,Edge>()
    private var routeCursor = Int.MAX_VALUE
    private var budgetStep = Long.MIN_VALUE
    private var visits = 0
    private var pumpVisits = 0

    init {
        for (a in ordered) for (d in MicroFace.entries) a.neighbours[d.ordinal] = graph[a.pos.next(d)]
    }

    private fun search(pump: Node, reverse: Boolean): List<Edge> {
        // An unselected creative pump can only drain finite pipe contents, never generate.
        val headLimit = if (pump.creative) 96 else pump.c.head
        val queue = PriorityQueue(compareBy<Visit>({it.cost},{it.order}))
        val seen = mutableSetOf<Node>()
        val ends = mutableListOf<Visit>()
        var seq = 0
        queue.add(Visit(pump,0,0,seq++,null,null))
        while (queue.isNotEmpty() && pumpVisits < 256) {
            val v = queue.remove()
            val a = v.n
            if (!seen.add(a)) continue
            pumpVisits++
            if (a !== pump && !a.c.part.relay) {
                ends.add(v)
                if (!reverse) a.pressure = maxOf(a.pressure,headLimit-v.cost)
                continue
            }
            if (v.depth >= if (reverse) 16 else 32) continue
            for (d in MicroFace.entries) {
                val b = a.neighbours[d.ordinal] ?: continue
                if (b in seen || !(if (reverse) b.c.feeds(d.back,a.c) else a.c.feeds(d,b.c))) continue
                if (b.c.part == BRASS_PUMP && b.c.rate == 0) continue
                if (reverse && b.creative) continue
                val cost = v.cost + 1 + maxOf(0,if (reverse) -d.dy else d.dy) + if (b.c.part == COPPER_VALVE) 1 else 0
                if (cost < headLimit) queue.add(Visit(b,cost,v.depth+1,seq++,v,d))
            }
        }
        val edges = mutableListOf<Edge>()
        val marked = mutableSetOf<Node>()
        for (end in ends) {
            var v = end
            while (marked.add(v.n)) {
                val p = v.parent ?: break
                val head = if (pump.c.rate == 0) 0 else headLimit-v.cost
                edges += if (reverse) Edge(v.n,p.n,v.d!!.back,pump,head) else Edge(p.n,v.n,v.d!!,pump,head)
                v = p
            }
        }
        if (reverse) {
            val ports = ends.mapNotNull { it.n.takeIf { n -> n.c.part == FLUID_PORT } }
            if (ports.isNotEmpty()) suction += Suction(pump,ports,marked.filter { it !== pump && it.c.part != FLUID_PORT })
        }
        return edges
    }

    private fun beginRoutes() {
        // A pump changing speed must not restart a deferred waterfall.
        // Within this fixed graph its origin, facing and length identify
        // exactly the same columns. All world hits are still checked live.
        val waiting = if (staged.isEmpty() && wideSheet == null) null else emitters[fallCursor]
        val previousSize = waiting?.row?.size ?: 0
        val previousKey = waiting?.key ?: 0L
        suction.clear(); spillwayPorts.clear(); winners.clear(); routeCursor = 0
        // A closed flume grid can redistribute liquid without producing any spray.
        canSpray = emitters.any { it.c.part != FLUME || it.c.mode }
        val queue = ArrayDeque<Node>()
        for (n in ordered) {
            n.key = n.key(); n.outgoing.clear(); n.pressure = 0; n.distance = Int.MAX_VALUE; n.row = null; n.routeHosts = null
            if (n.c.part == FLUME_SPILLWAY || n.c.part == RETURN_DRAIN || (n.c.part == FLUME && n.c.mode)) {
                n.distance = 0; queue.add(n)
            }
        }
        for (n in ordered) {
            if (n.c.part != FLUME_SPILLWAY) continue
            val right = MicroSpillway.right(n.c.face)
            fun neighbour(a: Node, d: MicroFace) = a.neighbours[d.ordinal]?.takeIf {
                it.c.part == FLUME_SPILLWAY && it.c.face == n.c.face
            }
            if (neighbour(n,right.back) == null) n.row = generateSequence(n) { neighbour(it,right) }.toList()
        }
        if (waiting != null && (waiting.key != previousKey || waiting.row?.size != previousSize)) clearSheet()
        while (queue.isNotEmpty()) {
            val a = queue.removeFirst()
            for (d in MicroFace.entries) {
                val b = a.neighbours[d.ordinal] ?: continue
                if (b.c.part == FLUME && b.distance == Int.MAX_VALUE && b.c.feeds(d.back,a.c)) {
                    b.distance = a.distance + 1; queue.add(b)
                }
            }
        }
    }

    /** Never expose a partial winner list; one pump's two searches share a 256-node budget. */
    private fun rebuild(step: Long): Boolean {
        if (budgetStep != step) { visits = 0; budgetStep = step }
        if (ordered.any { it.key != it.key() }) beginRoutes()
        if (routeCursor == Int.MAX_VALUE) return true
        while (routeCursor < ordered.size) {
            val pump = ordered[routeCursor]
            if (!pump.creative && (pump.c.part != BRASS_PUMP || pump.c.rate == 0)) { routeCursor++; continue }
            if (visits + 256 > routeBudget) return false
            pumpVisits = 0
            val intake = if (pump.creative) emptyList() else search(pump,true)
            val output = search(pump,false)
            visits += pumpVisits; routeCursor++
            val overlap = intake.map { it.a }.intersect(output.map { it.b }.toSet())
            for (e in intake + output) {
                if (e.a in overlap || e.b in overlap) continue
                val key = if (e.a.pos < e.b.pos) e.a to e.b else e.b to e.a
                val prev = winners[key]
                if (prev == null || prev.pressure < e.pressure) winners[key] = e
            }
        }
        for (e in winners.values) e.a.outgoing.add(e)
        for (port in fluidPorts) if (!port.c.mode) {
            val d = port.c.face.back
            val next = port.neighbours[d.ordinal] ?: continue
            if (next.c.part == FLUME_SPILLWAY && port.c.feeds(d,next.c))
                port.outgoing.add(Edge(port,next,d,port,0))
        }
        for (n in fluidPorts) if (n.outgoing.any { it.b.c.part == FLUME_SPILLWAY })
            spillwayPorts.add(n)
        winners.clear(); routeCursor = Int.MAX_VALUE
        return true
    }

    /** Fill requests only, before making a water snapshot. Stored return water always has priority. */
    fun intakeRequests(step: Long): Map<MicroCoord,Int> {
        if (!rebuild(step) || spillwayPorts.isEmpty() && suction.isEmpty()) return emptyMap()
        val requests = mutableMapOf<MicroCoord,Int>()
        for (n in spillwayPorts) requests[n.pos] = minOf(50,n.c.part.capacity-n.c.water)
        for ((p,ports,sources) in suction) {
            var need = minOf(p.c.rate,p.c.part.capacity-p.c.water) - sources.sumOf { minOf(it.c.water,50) } - ports.sumOf { it.c.water }
            for (i in ports.indices) {
                if (need <= 0) break
                val port = ports[(step+i).mod(ports.size)]
                val q = minOf(need,port.c.part.capacity-port.c.water)
                requests.merge(port.pos,q,::maxOf); need -= q
            }
        }
        return requests
    }

    private fun reserve(a: Node, b: Node, amount: Int, d: MicroFace): Int {
        val liquid = a.liquid ?: return 0
        if (!b.accepts(liquid)) return 0
        val cap = if (b.c.part == BRASS_PUMP) minOf(50,b.c.rate-b.incoming) else 50
        val q = minOf(minOf(amount,a.available),b.room,cap)
        if (q <= 0) return 0
        a.outgoingMb += q; b.incoming += q; b.incomingKey = liquid
        a.c.flowMask = a.c.flowMask or d.bit
        return q
    }

    private fun pipes(a: Node, step: Long) {
        val edges = a.outgoing
        if (edges.isEmpty() || a.available <= 0) return
        var budget = minOf(a.available, if (a.c.part == BRASS_PUMP) a.c.rate else 50)
        if (edges.size == 1) {
            val edge = edges[0]
            reserve(a,edge.b,budget,edge.d)
            return
        }
        // Rotate both the first and the remainder branch; never spend a blocked share twice.
        for (i in edges.indices) {
            val edge = edges[(step+i).mod(edges.size)]
            val share = (budget+edges.size-i-1)/(edges.size-i)
            budget -= reserve(a,edge.b,share,edge.d)
        }
    }

    private fun flume(a: Node, step: Long) {
        if (a.distance == 0 || a.available <= 0) return
        var count = 0
        for (i in outlets.indices) {
            val d = MicroFace.entries[i]
            val b = a.neighbours[i] ?: continue
            if (!a.c.feeds(d,b.c)) continue
            if (if (a.distance == Int.MAX_VALUE) a.c.water-b.c.water >= 2 else b.distance < a.distance)
                outlets[count++] = d
        }
        var budget = minOf(50,a.available)
        for (i in 0 until count) {
            val d = outlets[(step+i).mod(count)]
            val b = a.neighbours[d.ordinal]!!
            val share = (budget+count-i-1)/(count-i)
            budget -= reserve(a,b,if (a.distance == Int.MAX_VALUE) minOf(share,(a.c.water-b.c.water)/2) else share,d)
        }
    }

    /** Keep the common one- or two-fluid step unboxed. A third distinct key
     * moves all entries into a map without disturbing arrival order. */
    private class FluidTally {
        private var first: FluidKey? = null
        private var second: FluidKey? = null
        private var amount = 0
        private var other = 0
        private var mixed: MutableMap<FluidKey,Int>? = null

        fun add(key: FluidKey, delta: Int) {
            val table = mixed
            val a = first
            val b = second
            when {
                table != null -> table.merge(key,delta,Int::plus)
                a == null -> { first = key; amount = delta }
                key === a || key == a -> amount += delta
                b == null -> { second = key; other = delta }
                key === b || key == b -> other += delta
                else -> mixed = LinkedHashMap<FluidKey,Int>().apply {
                    put(a,amount)
                    put(b,other)
                    put(key,delta)
                }
            }
        }

        fun totals(): Map<FluidKey,Int> {
            mixed?.let { return it }
            val a = first ?: return emptyMap()
            val b = second ?: return java.util.Collections.singletonMap(a,amount)
            return LinkedHashMap<FluidKey,Int>(4).apply {
                put(a,amount)
                put(b,other)
            }
        }
    }

    fun step(step: Long, maxFalls: Int = 256): Result {
        val ready = rebuild(step)
        val generated = FluidTally()
        var pumped = 0; var recycled = 0
        for (a in ordered) {
            a.incoming = 0; a.outgoingMb = 0; a.impact = 0; a.incomingKey = null; a.sheetFlow = 0
            a.c.feedHosts = emptySet()
            // Advance the timer before tracing so both solvers release on the same tick.
            if (a.c.part == TIMED_CURTAIN) a.c.phaseChanged = a.c.advanceCurtain(MICRO_STEP_TICKS)
            if (a.c.part == LIFT_PLATFORM) {
                val was = a.c.lift
                val moved = a.c.advanceLift(MICRO_STEP_TICKS) { from,to -> liftSafety?.raise(a.pos,from,to) != false }
                a.c.phaseChanged = moved && (a.c.lift != was || a.c.phase == BucketPhase.DUMP)
            }
            a.previousPath = a.c.path; a.c.pathFluid = null; a.c.creativeFeed = false
            a.c.flowMask = 0; a.c.path = emptyList()
        }
        // First offer recirculated water; only then spend the IN reserve.
        portPass.clear()
        var cursor = if (ordered.isEmpty()) 0 else step.mod(ordered.size)
        for (i in ordered.indices) {
            val a = ordered[cursor]
            if (++cursor == ordered.size) cursor = 0
            if (a.c.part == FLUME) flume(a,step)
            else if (ready && a.outgoing.isNotEmpty()) {
                if (a.c.part == FLUID_PORT) portPass.add(a) else pipes(a,step)
            }
        }
        for (a in portPass) pipes(a,step)
        val spray = emitFalls(step,maxFalls,ready)
        for (a in ordered) {
            val c = a.c
            val phase = c.phase
            val speed = c.speed
            val remaining = c.remaining
            val nextFlow = if (c.part == FLUME_SPILLWAY) a.sheetFlow else a.outgoingMb
            val previousEnd = a.previousPath.lastOrNull()
            // A free jet reuses its immutable path only after every live probe
            // succeeds. Account for its meters without mistaking a start, stop,
            // changed flight, or storage change for steady flow.
            c.meterOnly = (a.creative || c.part == FOUNTAIN_NOZZLE) && c.manual == 0 &&
                nextFlow > 0 && c.flow == nextFlow && (a.creative || a.incoming == a.outgoingMb) &&
                a.previousPath === c.path
            a.previousPath = emptyList()
            // A one-step resumption between two deferred falls is shorter than the normal sync interval.
            c.urgentFlowChange = (c.flow > 0 && nextFlow == 0) || (previousEnd != null && c.path.isEmpty()) ||
                ((c.part.fixture != null || c.straightUp) && previousEnd != c.path.lastOrNull()) ||
                (c.part == TIPPING_BUCKET && c.flow == 0 && nextFlow > 0)
            val timerChanged = (c.part == TIMED_CURTAIN || c.part == LIFT_PLATFORM) && c.phaseChanged
            c.persistedChange = timerChanged || a.incoming != a.outgoingMb || c.manual > 0 ||
                c.part == LIFT_PLATFORM && c.phase == BucketPhase.FILL && c.control >= LiftPlatform.TRAVEL
            c.flow = nextFlow
            if (!c.part.relay && c.part != FLUME) {
                c.throughput += c.flow
                if (c.flow != 0) c.persistedChange = true
            }
            if (a.creative) {
                if (c.flow > 0) generated.add(requireNotNull(c.selected),c.flow)
            } else {
                if (a.incoming > 0) c.content = a.incomingKey
                c.water += a.incoming-a.outgoingMb
            }
            when (c.part) {
                BRASS_PUMP -> { pumped += c.flow; c.manual = maxOf(0,c.manual-2) }
                RETURN_DRAIN -> recycled += c.flow
                SPLASH_WHEEL -> {
                    c.speed = (.75*c.speed-.25*minOf(36000,a.impact*360)).roundToInt()
                    if (abs(c.speed) < 50) c.speed = 0
                }
                PULSE_GEYSER, DRENCH_TANK, ROCKING_TROUGH, TIMED_CURTAIN, SURF_PAD, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM, POLO_GOAL, WATER_CANNON -> {
                    // Keep the inlet closed for the entire burst, even if the
                    // next outlet has to wait for its chunk or the fall budget.
                    if ((c.part == PULSE_GEYSER || c.part == ROCKING_TROUGH) &&
                        c.phase == BucketPhase.FILL && c.water == c.part.capacity) {
                        c.phase = BucketPhase.DUMP
                        c.remaining = c.phase.duration
                    } else if (c.phase == BucketPhase.DUMP && c.flow > 0) {
                        c.remaining = maxOf(0,c.remaining-MICRO_STEP_TICKS)
                        if (c.water == 0) {
                            if (c.part == ROCKING_TROUGH) c.tipRight = !c.tipRight
                            if (c.part == WATER_CANNON) c.control = 0
                            c.phase = BucketPhase.FILL
                            c.remaining = 0
                        }
                    }
                }
                TIPPING_BUCKET -> {
                    // The last paid sheet may last only two ticks before its path clears.
                    if (c.flow > 0 && c.water == 0) c.urgentFlowChange = true
                    advance(c)
                }
                else -> Unit
            }
            c.phaseChanged = timerChanged || phase != c.phase
            if (c.part == LIFT_PLATFORM && c.flow > 0) {
                c.control = c.remaining
                c.phaseChanged = true
            }
            if (c.phaseChanged || speed != c.speed || remaining != c.remaining) c.persistedChange = true
        }
        tracer.finishStep(spray.left <= 0)
        if (ready && fluidPorts.isNotEmpty()) markPoweredPorts()
        return Result(spray.loss,pumped,spray.sprayed,recycled,!ready || spray.deferred,generated.totals(),spray.lost)
    }

    /** Per-step accounting shared by individual streams and complete spillways.
     * A receiver consumes only its free capacity. The rest stays at the source,
     * except for buckets and metered fixtures that must finish a burst. */
    private class FallPass(var left: Int) {
        var deferred = false
        var loss = 0
        var sprayed = 0
        private val losses = FluidTally()
        val lost: Map<FluidKey,Int> get() = losses.totals()

        fun pay(c: MicroCell, key: FluidKey, amount: Int, caught: Int) {
            sprayed += amount
            val escaped = amount-caught
            if (escaped == 0) return
            c.spilled += escaped
            loss += escaped
            losses.add(key,escaped)
        }
    }

    private fun emitFalls(step: Long, maxFalls: Int, ready: Boolean): FallPass {
        val pass = FallPass(maxFalls)
        if (!canSpray) return pass
        var next = fallCursor
        for (i in emitters.indices) {
            val index = next
            if (++next == emitters.size) next = 0
            val a = emitters[index]
            val c = a.c
            if (c.part == FLUME_SPILLWAY) {
                if (!emitSheet(a,step,pass,maxFalls)) { fallCursor = index; break }
                continue
            }
            if (c.part == SPRAY_RING) {
                if (!emitRing(a,step,pass)) { fallCursor = index; break }
                continue
            }
            val limit = when (c.part) {
                FLUME -> if (c.mode) 50 else 0
                SHOWERHEAD -> 10
                FOUNTAIN_NOZZLE -> if (ready && a.pressure > 0) 10 else 0
                BRIDGE_SPOUT, INDEX_SPRINKLER -> 20
                SWITCH_SPOUT -> if (c.power >= 0) 20 else 0
                WHIRLPOOL_JET -> if (c.power >= 0) 1 else 0
                MOORING_JET -> if (a.pos.index >= 18 && c.power > 0 && a.available >= Mooring.MICRO_RATE &&
                    a.liquid == PlainWater) Mooring.MICRO_RATE else 0
                BUBBLE_LIFT -> if (a.pos.index >= 18 && c.power >= 0 && c.shaft != 0 && a.available >= BubbleRise.MICRO_RATE &&
                    a.liquid == PlainWater) BubbleRise.MICRO_RATE else 0
                SWEEPER_JET -> if (c.power >= 0 && a.available >= MICRO_STEP_TICKS && a.liquid == PlainWater)
                    MICRO_STEP_TICKS else 0
                WAVE_MAKER -> requireNotNull(c.wave).pending
                RAFT_ARCH -> if (c.power > 0) 20 else 0
                PULSE_GEYSER, DRENCH_TANK, ROCKING_TROUGH, TIMED_CURTAIN, SURF_PAD, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM, POLO_GOAL, WATER_CANNON -> if (c.phase == BucketPhase.DUMP) {
                    val steps = maxOf(1,(c.remaining+MICRO_STEP_TICKS-1)/MICRO_STEP_TICKS)
                    (c.water+steps-1)/steps
                } else 0
                TIPPING_BUCKET -> if (c.phase == BucketPhase.DUMP) 100 else 0
                SPLASH_WHEEL -> 100
                else -> 0
            }
            if (c.wave != null && a.available < limit) continue
            val requested = minOf(limit,a.available)
            if (requested <= 0) continue
            if (pass.left-- <= 0) { fallCursor = index; pass.deferred = true; break }
            val trace = if (c.part == BUBBLE_LIFT) {
                if (bubbleProbe?.reserveRise(a.pos,c) != true) continue
                MicroFallTracer.Trace(BubbleRise.plume(a.pos,c.face,BubbleRise.reverse(c.shaft/100f,c.power)),null,true)
            } else tracer.traceFall(a.pos,c,a.pressure,step*MICRO_STEP_TICKS)
            if (trace == null) { pass.deferred = true; continue }
            // A fitting sharing the micro host can block the berth.
            // Do not debit the guest's boarding window for that obstruction.
            if (c.part == MOORING_JET && (trace.receiver != null || trace.path.isEmpty() ||
                abs(trace.path.last().y-3*(a.pos.by+Mooring.WATERLINE)) > .003)) continue
            val target = if (c.part == WATER_CANNON || c.part == MOORING_JET) null else graph[trace.receiver]
            val key = a.liquid ?: continue
            val caught = if (target == null) 0 else receiveFall(target,key,requested)
            val amount = c.wave?.debit(a.available) ?: if (target == null || c.phase == BucketPhase.DUMP || c.sweep != null) requested else caught
            if (amount == 0) continue
            if (c.sweep != null) c.control = SweeperJet.advance(c.control,c.power>0,MICRO_STEP_TICKS)
            // Nozzles have no pipe outputs. Reuse the visual UP bit for a paid jet's impact.
            if (trace.upwardImpact) c.flowMask = c.flowMask or MicroFace.U.bit
            c.pathFluid = key
            c.path = trace.path; a.outgoingMb += amount
            pass.pay(c,key,amount,caught)
        }
        return pass
    }

    private val rowScratch = ArrayList<MicroFallTracer.Trace>()
    // A tight fall budget may split preparation across several solver steps.
    // A moving gap selects the current taps on every retry. No previously
    // observed receiver or fluid capacity is trusted across steps.
    private val taps = arrayOfNulls<MicroFallTracer.Path>(SprayRing.PORTS)
    private var stagedWord = 0

    private fun emitRing(a: Node, step: Long, pass: FallPass): Boolean {
        val c = a.c
        val count = minOf(a.available,SprayRing.open(c.power))
        if (stagedWord != 0 && (count <= 0 || stagedWord != c.word)) taps.fill(null)
        stagedWord = 0
        if (count <= 0) return true
        val key = checkNotNull(a.liquid)
        val total = minOf(a.available,count*SprayRing.PER_MICRO_STEP)
        // At full pressure all eight streams have equal shares. Keep their
        // packet order steady while the client turns the spindle locally.
        val first = if (total == SprayRing.PORTS*SprayRing.PER_MICRO_STEP) 0 else SprayRing.first(step*MICRO_STEP_TICKS)
        for (i in 0 until count) {
            val slot = SprayRing.port(first,i)
            if (taps[slot] != null) continue
            if (pass.left <= 0) {
                stagedWord = c.word
                pass.deferred = true
                return false
            }
            pass.left--
            taps[slot] = tracer.stageTap(a.pos,c,slot)
        }
        val traces = rowScratch
        for (i in 0 until count) {
            val trace = tracer.traceColumn(checkNotNull(taps[SprayRing.port(first,i)]))
            if (trace == null) {
                pass.deferred = true
                traces.clear()
                taps.fill(null)
                return true
            }
            traces.add(trace)
        }
        taps.fill(null)
        val previous = a.previousPath
        var length = 0
        var points: ArrayList<MicroPoint>? = null
        for (i in traces.indices) {
            val trace = traces[i]
            val requested = portion(total,i,count)
            val target = graph[trace.receiver]
            val caught = if (target == null) 0 else receiveFall(target,key,requested)
            val amount = if (target == null) requested else caught
            if (amount == 0) continue
            // Most traces land in the same tray. Clone the paid prefix only
            // on the first change so a steady ring needs no new point list.
            for (j in trace.path.indices) {
                val point = trace.path[j]
                if (points == null && (length == previous.size || previous[length] != point)) {
                    points = ArrayList(6*count)
                    for (k in 0 until length) points.add(previous[k])
                }
                points?.add(point)
                length++
            }
            a.outgoingMb += amount
            pass.pay(c,key,amount,caught)
        }
        traces.clear()
        if (length > 0) {
            c.pathFluid = key
            c.path = points ?: if (length == previous.size) previous else previous.take(length)
        }
        return true
    }

    // The fall cursor can stop on only one sheet. Stage geometry up to that
    // turn's budget, never a decision about a previous tick's world.
    private val staged = ArrayList<MicroFallTracer.Path>()
    private var wideSheet: MicroFallTracer.WideSheet? = null

    private fun clearSheet() {
        staged.clear()
        wideSheet = null
    }

    /** Return false only when the fall budget requires resuming at this row. */
    private fun emitSheet(a: Node, step: Long, pass: FallPass, budget: Int): Boolean {
        val row = a.row ?: return true
        if (row.none { it.available > 0 }) {
            clearSheet()
            return true
        }
        val ready = wideSheet?.size ?: staged.size
        if (pass.left < row.size-ready) {
            // Only rows longer than two budgets can outlive the ordinary
            // two-turn path cache. Such a row keeps one common probe layout.
            if (ready == 0 && pass.left > 0 && row.size > 2L*budget)
                wideSheet = tracer.stageSheet(a.pos,a.c)
            val sheet = wideSheet
            for (i in ready until ready+pass.left) {
                val n = row[i]
                if (sheet == null) staged.add(tracer.stageColumn(n.pos,n.c)) else sheet.add(n.pos)
            }
            pass.left = 0
            pass.deferred = true
            return false
        }

        // A downstream chunk can unload or a wall can move between steps.
        // Validate the whole sheet before assigning any flow or charging it.
        val traces = rowScratch
        val sheet = wideSheet
        for (i in row.indices) {
            val n = row[i]
            if (i >= ready) pass.left--
            val trace = when {
                sheet != null -> sheet.trace(i,n.pos)
                i < ready -> tracer.traceColumn(staged[i])
                else -> tracer.traceFall(n.pos,n.c,0)
            }
            if (trace == null) {
                traces.clear()
                clearSheet()
                pass.deferred = true
                return pass.left > 0
            }
            traces.add(trace)
        }
        clearSheet()

        // Split the row at material changes. Empty columns share the available
        // sheet, but only columns containing liquid can pay for it.
        val width = 16*row.size-4
        fun edge(j: Int) = (16*j-2).coerceIn(0,width)
        var from = 0
        while (from < row.size) {
            var key: FluidKey? = null
            var end = from
            var q = 0
            while (end < row.size) {
                val n = row[end]
                if (key == null) key = n.liquid else if (!n.c.accepts(key)) break
                q += minOf(50,n.available)
                end++
            }
            if (key == null) break
            val x0 = edge(from)
            val span = edge(end)-x0
            var paid = 0
            for (j in from until end) {
                val n = row[j]
                val portion = MicroSpillway.share(q,edge(j)-x0,edge(j+1)-x0,span,step)
                val target = graph[traces[j].receiver]
                val caught = if (target == null) 0 else receiveFall(target,key,portion)
                val actual = if (target == null) portion else caught
                pass.pay(n.c,key,actual,caught)
                n.sheetFlow = actual; paid += actual
            }
            if (paid > 0) for (j in from until end) {
                val n = row[j]
                n.c.path = traces[j].path; n.c.pathFluid = key
                val debit = minOf(paid,50,n.available)
                n.outgoingMb += debit; paid -= debit
            }
            from = end
        }
        traces.clear()
        return true
    }

    private fun receiveFall(target: Node, key: FluidKey, amount: Int): Int {
        if (!target.accepts(key)) return 0
        val accepted = minOf(amount,target.room)
        if (accepted > 0) {
            target.incomingKey = key; target.incoming += accepted; target.impact += accepted
        }
        return accepted
    }

    /** Recheck the winning forward edges, including the liquid still in every intermediate pipe. */
    private fun markPoweredPorts() {
        val queue = poweredQueue
        for (pump in creativePumps) {
            val key = pump.c.selected ?: continue
            pump.upstream = null
            queue.add(pump)
            while (queue.isNotEmpty()) {
                val a = queue.removeFirst()
                for (i in a.outgoing.indices) {
                    val e = a.outgoing[i]
                    if (e.pump !== pump || !e.b.c.accepts(key)) continue
                    e.b.upstream = a
                    if (e.b.c.part.relay) queue.add(e.b)
                    else if (e.b.c.part == FLUID_PORT && e.b.c.mode && e.b.c.content == key) {
                        e.b.c.creativeFeed = true
                        // An OUT port has one inlet and each winning pump supplies a tree.
                        // Recheck fluid compatibility each step, reuse only the host set.
                        e.b.c.feedHosts = e.b.routeHosts ?: generateSequence(e.b) { it.upstream }
                            .map { it.pos.host }.toSet().also { e.b.routeHosts = it }
                    }
                }
            }
        }
    }

    private fun advance(c: MicroCell) {
        if (c.phase == BucketPhase.FILL && c.water < BucketMotion.threshold(c.part.capacity)) return
        if (c.phase == BucketPhase.DUMP && c.water > 0 && c.flow == 0) return
        c.remaining = maxOf(0,c.remaining-MICRO_STEP_TICKS)
        if (c.remaining > 0 || c.phase == BucketPhase.DUMP && c.water > 0) return
        c.phase = BucketPhase.entries[(c.phase.ordinal+1)%4]
        c.remaining = c.phase.duration
    }
}
