package net.omori_sunny.create_waterparked.game.water.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.BucketMotion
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
        var previousEnd: MicroPoint? = null
        var row: List<Node>? = null
        var upstream: Node? = null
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
    private val tracer = MicroFallTracer(nodes,probe)
    private var fallCursor = 0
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
        if (reverse) suction += Suction(pump,ends.map { it.n }.filter { it.c.part == FLUID_PORT },
            marked.filter { it !== pump && it.c.part != FLUID_PORT })
        return edges
    }

    private fun beginRoutes() {
        suction.clear(); winners.clear(); partialRows.clear(); routeCursor = 0
        val queue = ArrayDeque<Node>()
        for (n in ordered) {
            n.key = n.key(); n.outgoing.clear(); n.pressure = 0; n.distance = Int.MAX_VALUE; n.row = null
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
        for (port in ordered) if (port.c.part == FLUID_PORT && !port.c.mode) {
            val d = port.c.face.back
            val next = port.neighbours[d.ordinal] ?: continue
            if (next.c.part == FLUME_SPILLWAY && port.c.feeds(d,next.c))
                port.outgoing.add(Edge(port,next,d,port,0))
        }
        winners.clear(); routeCursor = Int.MAX_VALUE
        return true
    }

    /** Fill requests only, before making a water snapshot. Stored return water always has priority. */
    fun intakeRequests(step: Long): Map<MicroCoord,Int> {
        if (!rebuild(step)) return emptyMap()
        val requests = mutableMapOf<MicroCoord,Int>()
        for (n in ordered) if (n.c.part == FLUID_PORT && n.outgoing.any { it.b.c.part == FLUME_SPILLWAY })
            requests[n.pos] = minOf(50,n.c.part.capacity-n.c.water)
        for ((p,ports,sources) in suction) {
            if (ports.isEmpty()) continue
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
        val q = minOf(amount,a.available,b.room,50,
            if (b.c.part == BRASS_PUMP) b.c.rate-b.incoming else 50)
        if (q <= 0) return 0
        a.outgoingMb += q; b.incoming += q; b.incomingKey = liquid
        a.c.flowMask = a.c.flowMask or d.bit
        return q
    }

    private fun pipes(a: Node, step: Long) {
        val edges = a.outgoing
        if (edges.isEmpty() || a.available <= 0) return
        var budget = minOf(a.available, if (a.c.part == BRASS_PUMP) a.c.rate else 50)
        // Rotate both the first and the remainder branch; never spend a blocked share twice.
        for (i in edges.indices) {
            val edge = edges[(step+i).mod(edges.size)]
            val share = (budget+edges.size-i-1)/(edges.size-i)
            budget -= reserve(a,edge.b,share,edge.d)
        }
    }

    private fun flume(a: Node, step: Long) {
        if (a.distance == 0 || a.available <= 0) return
        val outlets = MicroFace.entries.take(4).filter { d ->
            val b = a.neighbours[d.ordinal] ?: return@filter false
            a.c.feeds(d,b.c) && if (a.distance == Int.MAX_VALUE) a.c.water-b.c.water >= 2 else b.distance < a.distance
        }
        var budget = minOf(50,a.available)
        for (i in outlets.indices) {
            val d = outlets[(step+i).mod(outlets.size)]
            val b = a.neighbours[d.ordinal]!!
            val share = (budget+outlets.size-i-1)/(outlets.size-i)
            budget -= reserve(a,b,if (a.distance == Int.MAX_VALUE) minOf(share,(a.c.water-b.c.water)/2) else share,d)
        }
    }

    fun step(step: Long, maxFalls: Int = 256): Result {
        val ready = rebuild(step)
        val generated = mutableMapOf<FluidKey,Int>()
        val lost = mutableMapOf<FluidKey,Int>()
        var loss = 0; var pumped = 0; var sprayed = 0; var recycled = 0
        var deferred = !ready
        for (a in ordered) {
            a.incoming = 0; a.outgoingMb = 0; a.impact = 0; a.incomingKey = null; a.sheetFlow = 0
            a.c.feedHosts = emptySet()
            a.previousEnd = a.c.path.lastOrNull(); a.c.pathFluid = null; a.c.creativeFeed = false
            a.c.flowMask = 0; a.c.path = emptyList()
        }
        // First offer recirculated water; only then spend the IN reserve.
        for (pass in 0..1) for (i in ordered.indices) {
            val a = ordered[(i+step).mod(ordered.size)]
            if ((a.c.part == FLUID_PORT) != (pass == 1)) continue
            if (a.c.part == FLUME) flume(a,step) else if (ready) pipes(a,step)
        }
        var left = maxFalls
        val start = fallCursor
        for (i in ordered.indices) {
            val a = ordered[(start+i)%ordered.size]
            val c = a.c
            if (c.part == FLUME_SPILLWAY) {
                val row = a.row ?: continue
                if (row.none { it.available > 0 }) continue
                val traces = partialRows.getOrPut(a) { mutableListOf() }
                while (traces.size < row.size && left > 0) {
                    left--
                    val n = row[traces.size]
                    val trace = tracer.traceFall(n.pos,n.c,0) ?: break
                    traces += trace
                }
                if (traces.size < row.size) {
                    deferred = true
                    if (left == 0) { fallCursor = (start+i)%ordered.size; break }
                    partialRows.remove(a); continue
                }
                partialRows.remove(a)
                var from = 0
                while (from < row.size) {
                    val key = (from until row.size).firstNotNullOfOrNull { row[it].liquid } ?: break
                    val end = (from until row.size).firstOrNull { !row[it].c.accepts(key) } ?: row.size
                    val q = (from until end).sumOf { minOf(50,row[it].available) }
                    val width = 16*row.size-4
                    fun edge(j: Int) = (16*j-2).coerceIn(0,width)
                    val x0 = edge(from)
                    var paid = 0
                    for (j in from until end) {
                        val n = row[j]; val trace = traces[j]
                        val portion = MicroSpillway.share(q,edge(j)-x0,edge(j+1)-x0,edge(end)-x0,step)
                        val target = graph[trace.receiver]
                        val actual = if (target == null) portion else receiveFall(target,key,portion)
                        if (target == null && actual > 0) {
                            n.c.spilled += actual; loss += actual; lost.merge(key,actual,Int::plus)
                        }
                        n.sheetFlow = actual; paid += actual
                    }
                    sprayed += paid
                    if (paid > 0) for (j in from until end) {
                        val n = row[j]
                        n.c.path = traces[j].path; n.c.pathFluid = key
                        val debit = minOf(paid,50,n.available)
                        n.outgoingMb += debit; paid -= debit
                    }
                    from = end
                }
                continue
            }
            val limit = when (c.part) {
                FLUME -> if (c.mode) 50 else 0
                SHOWERHEAD -> 10
                FOUNTAIN_NOZZLE -> if (ready && a.pressure > 0) 10 else 0
                TIPPING_BUCKET -> if (c.phase == BucketPhase.DUMP) 100 else 0
                SPLASH_WHEEL -> 100
                else -> 0
            }
            val requested = minOf(limit,a.available)
            if (requested <= 0) continue
            if (left-- <= 0) { fallCursor = (start+i)%ordered.size; deferred = true; break }
            val trace = tracer.traceFall(a.pos,c,a.pressure)
            if (trace == null) { deferred = true; continue }
            val target = graph[trace.receiver]
            val key = a.liquid ?: continue
            val accepted = if (target == null) 0 else receiveFall(target,key,requested)
            val amount = if (target == null || c.part == TIPPING_BUCKET) requested else accepted
            if (amount == 0) continue
            if (amount > accepted) lost.merge(key,amount-accepted,Int::plus)
            // Nozzles have no pipe outputs. Reuse the visual UP bit for a paid jet's impact.
            if (trace.upwardImpact) c.flowMask = c.flowMask or MicroFace.U.bit
            c.pathFluid = key
            c.path = trace.path; a.outgoingMb += amount
            c.spilled += amount-accepted
            loss += amount-accepted; sprayed += amount
        }
        for (a in ordered) {
            val c = a.c
            val phase = c.phase
            val speed = c.speed
            val remaining = c.remaining
            val nextFlow = if (c.part == FLUME_SPILLWAY) a.sheetFlow else a.outgoingMb
            // A one-step resumption between two deferred falls is shorter than the normal sync interval.
            c.urgentFlowChange = (c.flow > 0 && nextFlow == 0) || (a.previousEnd != null && c.path.isEmpty()) ||
                (c.part == FOUNTAIN_NOZZLE && c.face == MicroFace.U && a.previousEnd != c.path.lastOrNull()) ||
                (c.part == TIPPING_BUCKET && c.flow == 0 && nextFlow > 0)
            c.persistedChange = a.incoming != a.outgoingMb || c.manual > 0
            c.flow = nextFlow
            if (!c.part.relay && c.part != FLUME) {
                c.throughput += c.flow
                if (c.flow != 0) c.persistedChange = true
            }
            if (a.creative) {
                if (c.flow > 0) generated.merge(requireNotNull(c.selected),c.flow,Int::plus)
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
                TIPPING_BUCKET -> {
                    // The last paid sheet may last only two ticks before its path clears.
                    if (c.flow > 0 && c.water == 0) c.urgentFlowChange = true
                    advance(c)
                }
                else -> Unit
            }
            c.phaseChanged = phase != c.phase
            if (c.phaseChanged || speed != c.speed || remaining != c.remaining) c.persistedChange = true
        }
        if (ready) markPoweredPorts()
        return Result(loss,pumped,sprayed,recycled,deferred,generated,lost)
    }

    private val partialRows = mutableMapOf<Node,MutableList<MicroFallTracer.Trace>>()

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
        for (pump in ordered) {
            val key = pump.c.selected ?: continue
            pump.upstream = null
            val queue = ArrayDeque<Node>(); queue.add(pump)
            while (queue.isNotEmpty()) {
                val a = queue.removeFirst()
                for (e in a.outgoing) {
                    if (e.pump !== pump || !e.b.c.accepts(key)) continue
                    e.b.upstream = a
                    if (e.b.c.part.relay) queue.add(e.b)
                    else if (e.b.c.part == FLUID_PORT && e.b.c.mode && e.b.c.content == key) {
                        e.b.c.creativeFeed = true
                        e.b.c.feedHosts = generateSequence(e.b) { it.upstream }.map { it.pos.host }.toSet()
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
