package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.*

enum class WorkKind(val baseCapacityMb: Int, val rate: Int, val fixture: WaterFixture? = null) {
    TIPPING_BUCKET(2_000,0), SHOWERHEAD(1_000,20), FOUNTAIN_NOZZLE(1_000,25),
    SPLASH_WHEEL(1_000,50), RETURN_DRAIN(4_000,0), FLUME_SPILLWAY(1_500,40), FLUME(1_000,0),
    BRIDGE_SPOUT(1_000,30,WaterFixture.BRIDGE_SPOUT),
    SWITCH_SPOUT(1_000,30,WaterFixture.SWITCH_SPOUT),
    PULSE_GEYSER(1_000,0,WaterFixture.PULSE_GEYSER),
    INDEX_SPRINKLER(1_000,25,WaterFixture.INDEX_SPRINKLER),
    RAFT_ARCH(1_000,40,WaterFixture.RAFT_ARCH),
    DRENCH_TANK(1_000,0,WaterFixture.DRENCH_TANK),
    ROCKING_TROUGH(500,0,WaterFixture.ROCKING_TROUGH),
    TIMED_CURTAIN(1_000,0,WaterFixture.TIMED_CURTAIN),
    SURF_PAD(500,0,WaterFixture.SURF_PAD),
    SPRAY_RING(1_000,SprayRing.PER_TICK*SprayRing.PORTS,WaterFixture.SPRAY_RING),
    DIVING_PLATFORM(500,0,WaterFixture.DIVING_PLATFORM),
    BALL_SPOUT(500,0,WaterFixture.BALL_SPOUT),
    LIFT_PLATFORM(500,0,WaterFixture.LIFT_PLATFORM),
    WHIRLPOOL_JET(1_000,5,WaterFixture.WHIRLPOOL_JET),
    WAVE_MAKER(1_000,0,WaterFixture.WAVE_MAKER),
    POLO_GOAL(250,0,WaterFixture.POLO_GOAL),
    SWEEPER_JET(1_000,10,WaterFixture.SWEEPER_JET),
    WATER_CANNON(250,0,WaterFixture.WATER_CANNON),
    BUBBLE_LIFT(1_000,8,WaterFixture.BUBBLE_LIFT),
    MOORING_JET(250,5,WaterFixture.MOORING_JET)
}

enum class WorkSize(val span: Int) { MEDIUM(1), LARGE(2), JUMBO(3) }
enum class Phase { FILL, TIP, DUMP, RETURN }

data class Cell(val x: Int, val y: Int, val z: Int) {
    val back get() = Cell(-x,-y,-z)
    val index get() = 4+x+3*z+9*y
    operator fun plus(c: Cell) = Cell(x+c.x,y+c.y,z+c.z)
    companion object {
        val ORIGIN = Cell(0,0,0)
        fun decode(i: Int) = Cell(i%3-1,i/9,i/3%3-1)
    }
}

/** Local model pixels, X/Z relative to the centre. North is -Z. */
data class Jet(val x: Double, val y: Double, val z: Double, val dx: Double, val dy: Double,
               val dz: Double, val width: Double, val sheet: Boolean = false, val drop: Int = 12) {
    fun height(t: Double) = y + t*(dy-t)
    fun fallingTime(height: Double) = dy*.5 + sqrt(maxOf(0.0,dy*dy*.25 + y - height))
    val vertical = dx == 0.0 && dz == 0.0
    val straightUp = vertical && dy > 0.0
    // A straight jet falls back onto its own solid base. The return path overlaps the rise
    // exactly: trace the column once and never extend it through the inlet to a second tank.
    val end = if (straightUp) dy*.5 else fallingTime(-16.0*drop)
    fun verticalHitTime(height: Double) = if (straightUp) (dy-fallingTime(height)).coerceIn(0.0,end)
        else fallingTime(height)
}

data class WorkSpec(val kind: WorkKind, val size: WorkSize) {
    val id = "${kind.name.lowercase()}_${size.name.lowercase()}"
    private val n = size.span
    val capacity = kind.baseCapacityMb*n*n
    val rate = kind.rate*n
    val height = if (kind == TIPPING_BUCKET || kind == SPLASH_WHEEL) 8+8*n else 16
    val pivot = height/2 + if (kind == SPLASH_WHEEL) 1 else 0
    val isWheel = kind == SPLASH_WHEEL
    val spillway = kind == FLUME_SPILLWAY
    val flume = kind == FLUME
    val basin = flume || kind == RETURN_DRAIN
    val expandable = spillway || basin
    val cells = buildList {
        add(Cell.ORIGIN)
        val r = if (n == 1) 0 else 1
        // An even trough starts at its NW corner: adjacent runs must not reserve a half-block gap.
        val start = if (flume && n == 2) 0 else -r
        for (dy in 0..(height-1)/16) for (dx in start..r) for (dz in start..r) {
            val cell = Cell(dx,dy,dz)
            if (cell != Cell.ORIGIN) add(cell)
        }
    }
    fun partsAt(anchor: Cell) = cells.map { anchor + it }
    fun hasConnection(c: Cell) = c == Cell.ORIGIN || (spillway || flume) && c in cells
    fun bounds(c: Cell): IntArray {
        if (flume) return intArrayOf(0,0,0,16,16,16)
        fun edge(offset: Int, end: Int) = (8 + end*8*n - offset*16).coerceIn(0,16)
        return intArrayOf(edge(c.x,-1),0,edge(c.z,-1),edge(c.x,1),minOf(16,height-c.y*16),edge(c.z,1))
    }
    fun duration(phase: Phase) = when (phase) {
        Phase.FILL -> 0
        Phase.TIP -> 6+n*2
        Phase.DUMP -> when (kind) {
            LIFT_PLATFORM -> LiftPlatform.TRAVEL
            PULSE_GEYSER -> 6
            DRENCH_TANK -> 12
            ROCKING_TROUGH, TIMED_CURTAIN, SURF_PAD, DIVING_PLATFORM, BALL_SPOUT, POLO_GOAL, WATER_CANNON -> 10
            else -> 10+n*4
        }
        Phase.RETURN -> 12+n*3
    }

    // Keep nozzle centres in lockstep with build_parkwork_scaled.py, including the outer ring.
    val jets: List<Jet> = buildList {
        fun ring(count: Int, radius: Int, emit: (Double,Double) -> Unit) {
            repeat(count) {
                val a = 2*Math.PI*it/count
                emit(round(radius*cos(a)),round(radius*sin(a)))
            }
        }
        if (kind.fixture != null) {
            addAll(kind.fixture.jets(n))
            return@buildList
        }
        when (kind) {
            RETURN_DRAIN, FLUME -> Unit
            SHOWERHEAD -> {
                fun drop(x: Double,z: Double) { add(Jet(x,4.0,z,0.0,-1.0,0.0,.62)) }
                drop(0.0,0.0)
                if (n == 1) ring(4,3,::drop) else {
                    ring(8,if (n == 2) 12 else 10,::drop)
                    if (n == 3) ring(16,21,::drop)
                }
            }
            FOUNTAIN_NOZZLE -> {
                // A slight forward throw keeps the descending jet clear of its own throat.
                add(Jet(0.0,16.0,0.0,0.0,9.0+3*n,-1.25*n,1.5+n))
                if (n > 1) ring(4*(n-1),if (n == 2) 11 else 18) { x,z ->
                    val k = 2.2/hypot(x,z)
                    add(Jet(x,10.0,z,x*k,6.0+n+if (x*z != 0.0) 2.0 else 0.0,z*k,1.5))
                }
            }
            else -> {
                val count = 2*n+1
                val width = when (kind) {
                    TIPPING_BUCKET -> listOf(8,22,40)[n-1]
                    SPLASH_WHEEL -> listOf(8,18,30)[n-1]
                    else -> 16*n-4
                }.toDouble()/count
                val z = when (kind) {
                    TIPPING_BUCKET -> -(3*n+1.0)
                    SPLASH_WHEEL -> -(pivot-1).toDouble()
                    else -> -8.0*n
                }
                val y = when (kind) {
                    TIPPING_BUCKET -> pivot-3*n-1.5
                    SPLASH_WHEEL -> pivot*.65
                    else -> 9.0
                }
                repeat(count) { add(Jet((it-count/2)*width,y,z,0.0,0.0,
                    if (kind == TIPPING_BUCKET) -3.0 else -1.25,width,true)) }
            }
        }
    }
    // Keep the same outlet indices, pressure, and volume shares in both modes.
    val verticalJets = if (kind == FOUNTAIN_NOZZLE) jets.map { it.copy(dx=0.0,dz=0.0) } else jets
    companion object {
        val all = WorkKind.entries.flatMap { k -> WorkSize.entries.map { WorkSpec(k,it) } }
    }
}

/** Never round a fraction once and apply it to every outlet. */
fun portion(total: Int, i: Int, count: Int) = total/count + if (i < total%count) 1 else 0

class WorkCycle(val spec: WorkSpec) {
    internal val sweep = if (spec.kind == SWEEPER_JET) SweepContacts() else null
    internal val wave = if (spec.kind == WAVE_MAKER) WaveMaker(spec.size.span) else null
    internal val raftGate = if (spec.kind == RAFT_ARCH) RaftGate() else null
    var layout: SpillwayLayout? = if (spec.expandable) SpillwayLayout(spec.size,kind=spec.kind) else null
        internal set
    val capacity get() = layout?.capacity ?: spec.capacity
    val readyToTip get() = spec.kind == TIPPING_BUCKET && water >= BucketMotion.threshold(capacity)
    var water = 0; private set
    var phase = Phase.FILL; private set
    var elapsed = 0; private set
    val rpm get() = if (spec.isWheel) driveCode else 0
    // The fourth saved integer is per-mechanism state. Wheels retain their original RPM.
    internal var driveCode = 0; private set
    val tipRight get() = spec.kind == ROCKING_TROUGH && driveCode == 1
    internal val countdown get() = if (spec.kind == TIMED_CURTAIN) maxOf(0,driveCode-1) else 0
    internal var dive: DiveAim? = null
    internal var surfPress: SurfPress? = null
    internal var flights: ParkworkFlow.Flights? = null
    private val metered = spec.kind.fixture?.metered == true
    fun restore(volume: Int, stage: Int, time: Int, speed: Int) {
        raftGate?.reset()
        wave?.reset()
        sweep?.reset()
        dive = null
        surfPress = null
        flights = null
        water = volume.coerceIn(0,capacity)
        phase = when {
            spec.kind == TIPPING_BUCKET -> Phase.entries.getOrNull(stage) ?: Phase.FILL
            spec.kind == LIFT_PLATFORM && stage == Phase.DUMP.ordinal &&
                (time !in 0 until LiftPlatform.TRAVEL ||
                    water*LiftPlatform.TRAVEL != (LiftPlatform.TRAVEL-time)*capacity) -> Phase.FILL
            wave != null -> Phase.FILL
            metered && water > 0 && stage == Phase.DUMP.ordinal -> Phase.DUMP
            else -> Phase.FILL
        }
        elapsed = time.coerceIn(0,maxOf(0,spec.duration(phase)-1))
        driveCode = when (spec.kind) {
            SPLASH_WHEEL -> speed.coerceIn(0,32)
            WATER_CANNON -> if (phase == Phase.DUMP && speed == 1) 1 else 0
            SWEEPER_JET -> if (speed in 0 until SweeperJet.TURN) speed else 0
            ROCKING_TROUGH -> if (speed == 1) 1 else 0
            LIFT_PLATFORM -> if (stage == Phase.FILL.ordinal && time == 0 && water == capacity &&
                speed in 0 until LiftPlatform.RELEASE) speed else 0
            TIMED_CURTAIN -> if (phase == Phase.FILL && water == capacity && speed in 0..CurtainControl.LIMIT+1) speed else 0
            else -> 0
        }
    }
    fun fill(amount: Int, commit: Boolean): Int {
        if (phase != Phase.FILL) return 0
        val n = amount.coerceIn(0,capacity-water)
        if (commit) water += n
        return n
    }
    fun take(amount: Int, commit: Boolean): Int {
        val n = amount.coerceIn(0,water)
        if (commit) water -= n
        return n
    }
    internal val waitingForCharge get() = when {
        wave != null -> wave.pending == 0
        sweep != null || spec.kind == WHIRLPOOL_JET || spec.kind == BUBBLE_LIFT || spec.kind == MOORING_JET -> water < spec.rate
        else -> metered && phase == Phase.FILL &&
            (water < capacity || spec.kind.fixture?.manualRelease == true || spec.kind == LIFT_PLATFORM)
    }
    internal val needsTrigger get() = spec.kind == TIMED_CURTAIN && water == capacity && phase == Phase.FILL

    internal val lift get() = if (phase == Phase.DUMP) LiftPlatform.TRAVEL-elapsed else minOf(LiftPlatform.TRAVEL,driveCode)

    internal inline fun advanceLift(raise: (Int,Int) -> Boolean): Boolean {
        if (spec.kind != LIFT_PLATFORM || phase != Phase.FILL || water != capacity) return false
        val next = LiftPlatform.advance(driveCode,1,raise)
        if (next == driveCode) return false
        if (next == LiftPlatform.RELEASE) {
            driveCode = 0
            return discharge()
        }
        driveCode = next
        return true
    }

    internal fun advanceCurtain(power: Int): Boolean {
        if (!needsTrigger) return false
        val next = CurtainControl.advance(driveCode,power,1)
        if (next == driveCode) return false
        if (next == CurtainControl.FIRE) {
            driveCode = 0
            phase = Phase.DUMP
            elapsed = 0
        } else driveCode = next
        return true
    }

    internal fun openHatch() = spec.kind == DRENCH_TANK && discharge()
    internal fun fireCannon(raised: Boolean): Boolean {
        if (spec.kind != WATER_CANNON || !discharge()) return false
        driveCode = if (raised) 1 else 0
        return true
    }
    internal fun scoreGoal() = spec.kind == POLO_GOAL && discharge()
    internal fun serveBall() = spec.kind == BALL_SPOUT && discharge()
    internal fun launchDive() = spec.kind == DIVING_PLATFORM && discharge()
    internal fun stepOnPad() = spec.kind == SURF_PAD && discharge()

    private fun discharge(): Boolean {
        if (phase != Phase.FILL || water != capacity) return false
        phase = Phase.DUMP
        elapsed = 0
        return true
    }

    /** The path check and the debit must agree on which outlets can be paid. */
    internal fun fixtureAmount(): Int {
        if (waitingForCharge) return 0
        if (wave != null) return wave.pending
        if (!metered) return minOf(water,spec.rate)
        val ticks = spec.duration(Phase.DUMP)-elapsed
        return (water+ticks-1)/ticks
    }

    internal fun rotateTo(angle: Int) {
        if (sweep != null && angle in 0 until SweeperJet.TURN) driveCode = angle
    }

    fun tick(): Int {
        if (wave != null) return take(wave.debit(water),true)
        if ((sweep != null || spec.kind == WHIRLPOOL_JET || spec.kind == BUBBLE_LIFT || spec.kind == MOORING_JET) && water < spec.rate) return 0
        if (metered) {
            if (waitingForCharge) return 0
            val out = take(fixtureAmount(),true)
            phase = Phase.DUMP
            if (++elapsed >= spec.duration(phase) || water == 0) {
                if (spec.kind == ROCKING_TROUGH && out > 0) driveCode = 1-driveCode
                if (spec.kind == WATER_CANNON) driveCode = 0
                phase = Phase.FILL
                elapsed = 0
            }
            return out
        }
        if (spec.kind != TIPPING_BUCKET) {
            val out = take(layout?.rate ?: spec.rate,true)
            if (spec.isWheel) {
                val target = (8+8*spec.size.span)*out/spec.rate
                driveCode += (target-rpm).coerceIn(-1,2)
            }
            return out
        }
        if (phase == Phase.FILL) {
            if (!readyToTip) return 0
            phase = Phase.TIP
        }
        val duration = spec.duration(phase)
        val out = if (phase == Phase.DUMP) take((water+duration-elapsed-1)/(duration-elapsed),true) else 0
        if (++elapsed == duration) {
            phase = Phase.entries[(phase.ordinal+1)%Phase.entries.size]
            elapsed = 0
        }
        return out
    }
}
