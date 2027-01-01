package net.omori_sunny.create_waterparked.game.water.micro

import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.BallStream
import net.omori_sunny.create_waterparked.content.parkwork.CannonJet
import net.omori_sunny.create_waterparked.content.parkwork.Mooring
import net.omori_sunny.create_waterparked.content.parkwork.raftReach
import net.omori_sunny.create_waterparked.content.parkwork.SprayRing
import kotlin.math.ceil
import kotlin.math.sqrt

/** Points are in global microcell units. A null trace means defer the entire transaction. */
class MicroFallTracer(private val nodes: Map<MicroCoord, MicroCell>, probe: Probe) {
    fun interface Probe {
        /** Null = unloaded, b = clear, otherwise first world collision. */
        fun clip(a: MicroPoint, b: MicroPoint): MicroPoint?
    }
    /** The server also needs the cell already located by the path. Keep the
     * two-point probe for callers that do not need a block lookup. */
    internal fun interface CellProbe : Probe {
        fun clipCell(a: MicroPoint,b: MicroPoint,cell: MicroCoord): MicroPoint?
        override fun clip(a: MicroPoint,b: MicroPoint) = clipCell(a,b,b.cell())
    }
    internal interface HostProbe : CellProbe {
        /** True for a whole loaded host that cannot trigger a world callback. */
        fun clearHost(cell: MicroCoord): Boolean
    }
    internal interface SheetProbe : HostProbe {
        override fun clipCell(a: MicroPoint,b: MicroPoint,cell: MicroCoord) = clipColumn(a,b,cell,null)
        /** A lane replaces one coordinate of both points. Return b itself
         * when clear, null when unloaded, or a hit in actual coordinates. */
        fun clipColumn(a: MicroPoint,b: MicroPoint,cell: MicroCoord,lane: Lane?): MicroPoint?
    }
    private val hostProbe = probe as? HostProbe
    private val cellProbe = probe as? CellProbe ?: CellProbe { a,b,_ -> probe.clip(a,b) }

    data class Trace(val path: List<MicroPoint>, val receiver: MicroCoord?, val upwardImpact: Boolean = false)

    companion object {
        private fun stopped(free: Trace, upward: Boolean, prefix: Int, end: MicroPoint?, receiver: MicroCoord? = null): Trace {
            val path = buildList(prefix+1) {
                for (i in 0 until prefix) add(free.path[i])
                if (end != null) add(end)
            }
            return Trace(path,receiver,upward)
        }

        /** Only interpolate a descending crossing inside the source we
         * actually probed. A side entry must not extend into another host. */
        internal fun stopAtWater(a: MicroPoint, b: MicroPoint, cell: MicroCoord, surface: Double): MicroPoint {
            if (a.y <= surface || b.y > surface) return a
            val t = (a.y-surface)/(a.y-b.y)
            val x = a.x+(b.x-a.x)*t
            val z = a.z+(b.z-a.z)*t
            if (x < cell.bx*3 || x >= cell.bx*3+3 || z < cell.bz*3 || z >= cell.bz*3+3) return a
            // Returning b means clear. Keep an exact endpoint contact on
            // the air side by one ULP, well below network precision.
            return MicroPoint(x,if (surface == b.y) Math.nextUp(surface) else surface,z)
        }

        // A fall into the void ends at the build limit. It is not waiting for a chunk to load.
        internal fun clipAtFloor(a: MicroPoint, b: MicroPoint, minBuildHeight: Int): MicroPoint? {
            val floor = 3.0 * minBuildHeight
            if (b.y >= floor) return null
            if (a.y <= floor) return a
            return a.lerp(b, (a.y - floor) / (a.y - b.y)).copy(y = floor)
        }
    }

    /** Reuse only the geometric path and quarter-cell probes. World collisions, chunk
     * availability, receivers and bucket phase are checked afresh for every paid fall. */
    internal class Path internal constructor(val word: Int, val rise: Int, val upward: Boolean, val free: Trace,
                                    origin: MicroCoord, val turn: Int = 0) {
        var lastStep = 0
        // Cache only the immutable polyline. A traced receiver, its height
        // and the available space are checked anew on every solver step.
        var landing: Trace? = null
        // Segment i uses probes in [ends[i-1],ends[i]). Share endpoints with the displayed
        // path and share coordinates between consecutive probes in the same microcell.
        val ends = IntArray(free.path.size)
        val probes: ArrayList<MicroPoint>
        val cells: Array<MicroCoord?>

        init {
            val points = free.path
            for (i in 1..points.lastIndex) {
                val a = points[i-1]
                val p = points[i]
                val dx = p.x-a.x
                val dy = p.y-a.y
                val dz = p.z-a.z
                ends[i] = ends[i-1] + ceil(4*sqrt(dx*dx + dy*dy + dz*dz)).toInt()
            }
            probes = ArrayList(ends.last())
            cells = arrayOfNulls(ends.last())
            var cell = origin
            var x = cell.x; var y = cell.y; var z = cell.z
            for (i in 1..points.lastIndex) {
                val a = points[i-1]
                val p = points[i]
                val count = ends[i]-ends[i-1]
                for (j in 1..count) {
                    // A parabola typically takes one probe per segment. Reuse its vertex
                    // when interpolation at t=1 rounds to the exact same coordinates.
                    val b = if (j == count && a.x+(p.x-a.x) == p.x && a.y+(p.y-a.y) == p.y && a.z+(p.z-a.z) == p.z)
                        p else a.lerp(p,j.toDouble()/count)
                    if (b.x < x || b.x >= x+1 || b.y < y || b.y >= y+1 || b.z < z || b.z >= z+1) {
                        cell = b.cell()
                        x = cell.x; y = cell.y; z = cell.z
                    }
                    if (cell != origin) cells[probes.size] = cell
                    probes.add(b)
                }
            }
        }

        fun stop(prefix: Int, end: MicroPoint?, receiver: MicroCoord? = null) =
            stopped(free,upward,prefix,end,receiver)
    }
    private val paths = HashMap<MicroCoord,Path>()
    // A ring can revisit each tap after a full rotation. Keep just one set
    // of immutable trajectories for each active cell, never world decisions.
    private class Taps {
        val ports = arrayOfNulls<Path>(SprayRing.PORTS)
        var lastStep = 0
    }
    private val rings = HashMap<MicroCoord,Taps>()
    private var step = 0

    /** Keep one extra turn only when the fall budget is exhausted. A rotating park
     * retains at most two steps of probes and a dry network releases them immediately. */
    internal fun finishStep(exhausted: Boolean) {
        val grace = if (exhausted) 1 else 0
        if (paths.isNotEmpty()) paths.values.removeIf { step-it.lastStep > grace }
        if (rings.isNotEmpty()) rings.values.removeIf { step-it.lastStep > grace }
        ++step
    }

    private fun path(origin: MicroCoord, src: MicroCell, head: Int, turn: Int): Path {
        val rise = when (src.part) {
            FOUNTAIN_NOZZLE -> minOf(4,1+head/6)
            WATER_CANNON -> src.control
            else -> 0
        }
        val old = paths[origin]
        if (old != null && old.word == src.word && old.rise == rise && old.turn == turn) return old
        val f = if (turn == 0) src.face else MicroFace.entries[(src.face.ordinal+turn) and 3]
        val center = origin.center()
        if (src.part == MOORING_JET) {
            return Path(src.word,rise,false,Trace(Mooring.path(center,f),null),origin,turn).also {
                if (origin in nodes) paths[origin] = it
            }
        }
        if (src.part == WATER_CANNON) {
            val jet = CannonJet.jets(0)[rise]
            val steps = CannonJet.samples(jet)
            val points = List(steps+1) { CannonJet.micro(center,f,jet,it*jet.end/steps) }
            return Path(src.word,rise,false,Trace(points,null),origin,turn).also {
                if (origin in nodes) paths[origin] = it
            }
        }
        val serve = if (src.part == BALL_SPOUT) BallStream(origin,f) else null
        val start = serve?.start ?: when (src.part) {
            SHOWERHEAD, DRENCH_TANK, TIMED_CURTAIN -> center.move(D,.25)
            ROCKING_TROUGH -> center.move(f,.4375).move(D,.25)
            DIVING_PLATFORM -> center.move(U,.375).move(f,.375)
            LIFT_PLATFORM -> center.move(D,3.0/16).move(f,7.0/16)
            POLO_GOAL -> center.move(U,.25).move(f,.4375)
            WAVE_MAKER -> center.move(U,.4375).move(f,.4375)
            WHIRLPOOL_JET -> center.move(D,.125).move(src.face,.25).move(f,.4375)
            SURF_PAD -> center.move(U,.40625).move(f,.375)
            FOUNTAIN_NOZZLE -> center.move(U,.25)
            BRIDGE_SPOUT -> center.move(U,.3125).move(f,.25)
            SWITCH_SPOUT, INDEX_SPRINKLER, RAFT_ARCH -> center.move(U,.3125).move(f,.3125)
            PULSE_GEYSER -> center.move(U,.5)
            FLUME -> center.move(D,.32).move(f,.48)
            FLUME_SPILLWAY -> center.move(D,.375).move(f,.5)
            TIPPING_BUCKET -> center.move(f,.28).move(D,.12)
            else -> center.move(D,.41)
        }
        val straightUp = src.straightUp
        val steps = when {
            src.part == FOUNTAIN_NOZZLE && !straightUp -> ceil(4 * sqrt(4.0+16*rise*rise)).toInt()
            serve != null -> BallStream.STEPS
            src.part == WAVE_MAKER -> 12
            src.part == RAFT_ARCH -> 56
            src.part == LIFT_PLATFORM || src.part == WHIRLPOOL_JET || src.part == POLO_GOAL -> 24
            src.part == BRIDGE_SPOUT -> 36
            src.part == SWITCH_SPOUT || src.part == INDEX_SPRINKLER || src.part == SURF_PAD || src.part == DIVING_PLATFORM -> 24
            src.part == FLUME_SPILLWAY || src.part == ROCKING_TROUGH -> 16
            else -> 1
        }
        val points = buildList(steps+2) {
            add(start)
            when (src.part) {
                FOUNTAIN_NOZZLE -> if (straightUp) add(start.move(U,rise.toDouble())) else {
                    for (i in 1..steps) {
                        val t = i.toDouble()/steps
                        val d = 2*t
                        add(MicroPoint(start.x+f.dx*d,start.y+4*rise*t*(1-t),start.z+f.dz*d))
                    }
                }
                BALL_SPOUT -> for (i in 1..steps) add(requireNotNull(serve).point(i))
                POLO_GOAL -> for (i in 1..steps) {
                    val t = i.toDouble()/steps
                    add(start.move(f,3.5*t).move(D,4*t*t+.4*t))
                }
                WAVE_MAKER -> for (i in 1..steps) {
                    val t = i.toDouble()/steps
                    // The front slot is 1/16 cell inside the edge. The centre
                    // of the first source is another 1.5 micro cells ahead.
                    add(start.move(f,1.5625*t).move(U,.5*t*(1-t)-13.0/48*t))
                }
                WHIRLPOOL_JET -> for (i in 1..steps) {
                    // A low jet reaches the next pool source beside the housing.
                    val t = i*1.5/steps
                    add(start.move(f,3.25*t).move(U,t*(1.0-1.75*t)))
                }
                LIFT_PLATFORM -> {
                    val jet = LiftPlatform.jet(1)
                    for (i in 1..steps) {
                        val t = 11.0*i/steps
                        add(start.move(f,-jet.dz*t/16).move(U,(jet.height(t)-jet.y)/16))
                    }
                }
                PULSE_GEYSER -> add(start.move(U,5.0))
                ROCKING_TROUGH -> for (i in 1..steps) {
                    // Clear the feed below, then meet the adjacent tray two cells down.
                    val t = i.toDouble()/steps
                    add(start.move(f,.5625*t).move(D,1.25*t*t))
                }
                BRIDGE_SPOUT, SWITCH_SPOUT, INDEX_SPRINKLER, RAFT_ARCH, SURF_PAD, DIVING_PLATFORM -> {
                    // Launch below the top of the cell, at the inclined rim.
                    // Reach the cell boundary on the way down at the far end.
                    val distance = when (src.part) {
                        RAFT_ARCH -> raftReach(0)
                        BRIDGE_SPOUT, SURF_PAD -> 3
                        else -> 2
                    }
                    val apex = when (src.part) {
                        RAFT_ARCH -> 3.0
                        BRIDGE_SPOUT -> 2.0
                        SURF_PAD -> .8
                        else -> 1.0
                    }
                    val end = center.move(f,distance.toDouble()).move(U,.5)
                    for (i in 1..steps) {
                        val t = i.toDouble()/steps
                        val y = start.y+(end.y-start.y)*t+4*apex*t*(1-t)
                        add(MicroPoint(start.x+(end.x-start.x)*t,y,start.z+(end.z-start.z)*t))
                    }
                }
                SHOWERHEAD -> if (src.slant) add(start.move(f,1.0).move(D,2.0))
                FLUME, TIPPING_BUCKET -> add(center.move(f,1.0).move(D,center.y-start.y))
                FLUME_SPILLWAY -> for (i in 1..steps) {
                    val t = i/steps.toDouble()
                    add(start.move(f,.5*t*(2-t)).move(D,.5*t*t))
                }
                else -> Unit
            }
            // A straight jet returns to the same nozzle, never to the supply below.
            if (!straightUp) add(last().move(D,if (src.part == FLUME_SPILLWAY) 11.5 else 12.0))
        }
        val plan = Path(src.word,rise,straightUp,Trace(points,null),origin,turn)
        // A tracer belongs to one bounded solver batch. Never cache arbitrary caller coordinates.
        if (origin in nodes) paths[origin] = plan
        return plan
    }

    /** A deferred column owns just the geometric path. Chunk, wall and
     * receiver checks all happen on the step that might pay for the sheet. */
    internal fun stageColumn(origin: MicroCoord, src: MicroCell) = prepare(origin,src,0)

    private fun prepare(origin: MicroCoord, src: MicroCell, head: Int, turn: Int = 0) =
        path(origin,src,head,turn).also { it.lastStep = step }

    /** Ring ports land in the eight neighbouring cells two levels below.
     * Six vertices per port fit into the existing 80-point path payload. */
    internal fun stageTap(origin: MicroCoord, src: MicroCell, slot: Int): Path {
        val index = SprayRing.port(slot,2*src.face.ordinal)
        val taps = if (origin in nodes) rings.getOrPut(origin,::Taps) else null
        if (taps != null) {
            taps.lastStep = step
            taps.ports[index]?.let { return it }
        }
        val jet = SprayRing.microJets[index]
        val points = buildList(6) {
            for (i in 0..4) {
                val t = i*.75
                add(MicroPoint(origin.x+.5+(jet.x+jet.dx*t)/16,origin.y+jet.height(t)/16,
                    origin.z+.5+(jet.z+jet.dz*t)/16))
            }
            add(last().move(D,12.0))
        }
        val path = Path(src.word,0,false,Trace(points,null),origin,index)
        if (taps != null) taps.ports[index] = path
        return path
    }

    /** Eight short chords fit the low arc, including the drop to the pool
     * one microcell below. Retain the probe only while the payment waits. */
    private fun sweep(origin: MicroCoord, src: MicroCell): Path {
        val slot = SweeperJet.advance(src.control,src.power>0,MICRO_STEP_TICKS)
        val angle = SweeperJet.world(slot,src.face.ordinal)
        val old = paths[origin]
        if (old != null && old.word == src.word && old.turn == angle) return old
        val jet = SweeperJet.jets(0,angle)[0]
        val points = List(9) { i ->
            val t = jet.end*i/8
            MicroPoint(origin.x+.5+(jet.x+t*jet.dx)/16,origin.y+jet.height(t)/16,
                origin.z+.5+(jet.z+t*jet.dz)/16)
        }
        return Path(src.word,0,false,Trace(points,null),origin,angle).also {
            if (origin in nodes) paths[origin] = it
        }
    }

    fun traceFall(origin: MicroCoord, src: MicroCell, head: Int, ticks: Long = 0L): Trace? {
        if (src.sweep != null) return traceColumn(sweep(origin,src).also { it.lastStep = step })
        if (src.part == SPRAY_RING) return traceColumn(stageTap(origin,src,SprayRing.first(ticks)))
        val turn = src.part.fixture?.turn(src.power,ticks,src.tipRight) ?: 0
        return traceColumn(prepare(origin,src,head,turn))
    }

    internal fun traceColumn(plan: Path): Trace? {
        var host = 0L
        var checked = false
        var clear = false
        var empty: MicroCoord? = null
        for (i in 1..plan.free.path.lastIndex) {
            val start = plan.free.path[i-1]
            var previous = start
            for (j in plan.ends[i-1] until plan.ends[i]) {
                val a = previous
                val b = plan.probes[j]
                previous = b
                val c = plan.cells[j] ?: continue // skip probes still inside the emitter
                if (c === empty) continue
                if (hostProbe != null && (!checked || c.host != host)) {
                    host = c.host
                    checked = true
                    clear = hostProbe.clearHost(c)
                    empty = null
                }
                if (!clear) {
                    val hit = cellProbe.clipCell(a,b,c) ?: return null
                    if (hit != b) {
                        val atLaunch = plan.upward && hit == start
                        return plan.stop(i,if (atLaunch) null else hit)
                    }
                }
                val target = nodes[c]
                if (target == null) {
                    // No callback can change an empty cell in this loaded host.
                    if (clear) empty = c
                    continue
                }
                // The .25-cell substeps meet an overhead part exactly at its lower face.
                if (plan.upward) return plan.stop(i,b,c.takeIf { target.acceptsFall })
                return receive(plan.free,i,a,b,c,target,plan)
            }
        }
        return plan.free
    }

    internal class Lane(private val alongX: Boolean, private val offset: Int) {
        fun x(p: MicroPoint) = if (alongX) offset+.5 else p.x
        fun z(p: MicroPoint) = if (alongX) p.z else offset+.5
        fun point(p: MicroPoint) = MicroPoint(x(p),p.y,z(p))
        fun cell(c: MicroCoord) = if (alongX) MicroCoord.of(offset,c.y,c.z) else MicroCoord.of(c.x,c.y,offset)
    }

    private class Column(val lane: Lane, val free: Trace, val cells: Array<MicroCoord>)

    internal fun stageSheet(origin: MicroCoord, src: MicroCell) =
        (hostProbe as? SheetProbe)?.let { WideSheet(origin,src,it) }

    /** A wide, straight spillway translates one arc along the perpendicular
     * axis. All other coordinates and probe boundaries are identical. Keep
     * one set of intermediate points, then only the vertices and distinct
     * cell addresses of each staged column. */
    internal inner class WideSheet(origin: MicroCoord, src: MicroCell, private val probe: SheetProbe) {
        private val basis = stageColumn(origin,src)
        private val acrossX = src.face.dx == 0
        private val starts = basis.cells.indices.filter { j ->
            j == 0 || basis.cells[j] !== basis.cells[j-1]
        }.toIntArray()
        private val segment = IntArray(basis.probes.size).apply {
            for (i in 1..basis.ends.lastIndex) fill(i,basis.ends[i-1],basis.ends[i])
        }
        private val columns = ArrayList<Column>()
        val size get() = columns.size

        private fun column(pos: MicroCoord): Column {
            val lane = Lane(acrossX,if (acrossX) pos.x else pos.z)
            val points = buildList(basis.free.path.size) {
                for (p in basis.free.path) add(lane.point(p))
            }
            val cells = Array(starts.size) { k -> lane.cell(checkNotNull(basis.cells[starts[k]])) }
            return Column(lane,Trace(points,null),cells)
        }

        fun add(pos: MicroCoord) { columns.add(column(pos)) }

        // A certificate lasts only within the synchronous validation pass.
        // Share an entirely clear stack across adjacent columns in that same
        // host, invalidating before any uncertain clip or receiver interaction.
        private var emptyStack: MicroCoord? = null

        fun trace(index: Int, pos: MicroCoord): Trace? {
            val column = if (index < columns.size) columns[index] else column(pos)
            val free = column.free
            val lane = column.lane
            val first = column.cells.first()
            val previous = emptyStack
            val same = index > 0 && previous != null && previous.host == first.host
            emptyStack = null
            var clear = same
            var allClear = true
            for (k in column.cells.indices) {
                val c = column.cells[k]
                if (!same && (k == 0 || c.host != column.cells[k-1].host)) {
                    clear = probe.clearHost(c)
                    if (!clear) allClear = false
                }
                if (clear && c !in nodes) continue
                val end = if (k+1 < starts.size) starts[k+1] else segment.size
                for (j in starts[k] until end) {
                    val i = segment[j]
                    val a = if (j == basis.ends[i-1]) basis.free.path[i-1] else basis.probes[j-1]
                    val b = basis.probes[j]
                    if (!clear) {
                        val hit = probe.clipColumn(a,b,c,lane) ?: return null
                        if (hit !== b && hit != lane.point(b)) return stopped(free,false,i,hit)
                    }
                    val target = nodes[c]
                    if (target != null) return receive(free,i,lane.point(a),lane.point(b),c,target)
                }
            }
            if (allClear) emptyStack = first
            return free
        }
    }

    private fun receive(free: Trace, i: Int, a: MicroPoint, b: MicroPoint, c: MicroCoord, target: MicroCell,
                        plan: Path? = null): Trace {
        // A locked bucket is a closed receiver, not a hole through which to lose water.
        if (!target.acceptsFall && target.part != TIPPING_BUCKET) return stopped(free,false,i,a)
        val height = when (target.part) { FLUME -> .22; RETURN_DRAIN -> .43; else -> .72 }
        val y = minOf(b.y,c.y+height)
        val old = plan?.landing
        if (old != null && old.receiver == c && old.path.size == i+1) {
            val end = old.path[i]
            if (end.x == b.x && end.y == y && end.z == b.z) return old
        }
        return stopped(free,false,i,MicroPoint(b.x,y,b.z),c).also { plan?.landing = it }
    }
}
