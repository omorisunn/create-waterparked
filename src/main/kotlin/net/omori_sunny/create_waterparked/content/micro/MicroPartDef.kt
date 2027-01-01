package net.omori_sunny.create_waterparked.content.micro

import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.parkwork.SweepContacts
import net.omori_sunny.create_waterparked.content.parkwork.CurtainControl
import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform
import net.omori_sunny.create_waterparked.content.parkwork.RaftGate
import net.omori_sunny.create_waterparked.content.parkwork.SurfPress
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.content.parkwork.WaveMaker

enum class MicroPartDef(val id: Int, val capacity: Int, val horizontal: Boolean = false,
                        val fixture: WaterFixture? = null) {
    COPPER_PIPE(1,50), GLASS_PIPE(2,50), BRASS_PUMP(3,100), COPPER_VALVE(4,50), FLUID_PORT(5,1000),
    FLUME(6,150,true), FLUME_SPILLWAY(7,100,true), TIPPING_BUCKET(8,500,true), SHOWERHEAD(9,75,true),
    FOUNTAIN_NOZZLE(10,75,true), SPLASH_WHEEL(11,500,true), RETURN_DRAIN(12,500,true), CREATIVE_PUMP(13,100),
    BRIDGE_SPOUT(14,100,true,WaterFixture.BRIDGE_SPOUT),
    SWITCH_SPOUT(15,100,true,WaterFixture.SWITCH_SPOUT),
    PULSE_GEYSER(16,200,true,WaterFixture.PULSE_GEYSER),
    INDEX_SPRINKLER(17,75,true,WaterFixture.INDEX_SPRINKLER),
    RAFT_ARCH(18,100,true,WaterFixture.RAFT_ARCH),
    DRENCH_TANK(19,250,true,WaterFixture.DRENCH_TANK),
    ROCKING_TROUGH(20,125,true,WaterFixture.ROCKING_TROUGH),
    TIMED_CURTAIN(21,250,true,WaterFixture.TIMED_CURTAIN),
    SURF_PAD(22,125,true,WaterFixture.SURF_PAD),
    SPRAY_RING(23,100,true,WaterFixture.SPRAY_RING),
    DIVING_PLATFORM(24,125,true,WaterFixture.DIVING_PLATFORM),
    BALL_SPOUT(25,125,true,WaterFixture.BALL_SPOUT),
    LIFT_PLATFORM(26,125,true,WaterFixture.LIFT_PLATFORM),
    WHIRLPOOL_JET(27,100,true,WaterFixture.WHIRLPOOL_JET),
    WAVE_MAKER(28,250,true,WaterFixture.WAVE_MAKER),
    POLO_GOAL(29,100,true,WaterFixture.POLO_GOAL),
    SWEEPER_JET(30,100,true,WaterFixture.SWEEPER_JET),
    WATER_CANNON(31,100,true,WaterFixture.WATER_CANNON),
    BUBBLE_LIFT(32,100,true,WaterFixture.BUBBLE_LIFT),
    MOORING_JET(33,100,true,WaterFixture.MOORING_JET);

    val itemId get() = "micro_${name.lowercase()}"
    val relay get() = this == COPPER_PIPE || this == GLASS_PIPE || this == COPPER_VALVE
    private fun allows(face: MicroFace) = !horizontal || face.dy == 0 || this == FOUNTAIN_NOZZLE && face == U
    fun word(face: MicroFace): Int {
        require(allows(face))
        return id or (face.ordinal shl 8) or (if (this == COPPER_VALVE) OPEN else 0)
    }

    companion object {
        const val OPEN = 1 shl 20
        const val SLANT = 1 shl 21
        const val MODE = 1 shl 17
        fun fromWord(word: Int): MicroPartDef? {
            val def = entries.getOrNull((word and 255)-1) ?: return null
            val f = MicroFace.entries.getOrNull((word ushr 8) and 7) ?: return null
            val allowed = when (def) {
                COPPER_PIPE -> 63 shl 11
                FLUME -> (15 shl 11) or MODE
                FLUID_PORT -> MODE
                COPPER_VALVE -> OPEN
                SHOWERHEAD -> SLANT
                else -> 0
            }
            return def.takeIf { def.allows(f) && word and (2047 or allowed).inv() == 0 }
        }
    }
}

/** Full-size and micro nozzles share a wrench order; their inlets always stay underneath. */
internal fun MicroFace.nextNozzleFace() = when (this) {
    N -> E; E -> S; S -> W; W -> U; U -> N
    D -> error("A fountain cannot spray downwards")
}

enum class BucketPhase(val duration: Int) { FILL(0), TIP(6), DUMP(10), RETURN(14) }

interface FluidKey
data object PlainWater : FluidKey

class MicroCell(word: Int) {
    val part = requireNotNull(MicroPartDef.fromWord(word))
    internal val sweep = if (part == MicroPartDef.SWEEPER_JET) SweepContacts() else null
    internal val wave = if (part == MicroPartDef.WAVE_MAKER) WaveMaker(0) else null
    internal val raftGate = if (part == MicroPartDef.RAFT_ARCH) RaftGate() else null
    var word = word
        internal set(value) { require(MicroPartDef.fromWord(value) == part); field = value }
    var selected: FluidKey? = null
        internal set(value) { require(value == null || part == MicroPartDef.CREATIVE_PUMP); field = value }
    var content: FluidKey? = null
        internal set
    var pathFluid: FluidKey? = null
    var creativeFeed = false
    internal var feedHosts: Set<Long> = emptySet()
    var water = 0
        internal set(value) {
            require(value in 0..part.capacity && (value == 0 || part != MicroPartDef.CREATIVE_PUMP))
            field = value
            content = if (value == 0) null else content ?: PlainWater
        }
    internal val needsWater get() = part == MicroPartDef.LIFT_PLATFORM || part == MicroPartDef.WHIRLPOOL_JET ||
        part == MicroPartDef.POLO_GOAL || part == MicroPartDef.WATER_CANNON ||
        part == MicroPartDef.BUBBLE_LIFT || part == MicroPartDef.MOORING_JET || wave != null || sweep != null
    fun accepts(key: FluidKey) = (content == null || content == key) &&
        (part != MicroPartDef.DRENCH_TANK && part != MicroPartDef.SURF_PAD &&
            part != MicroPartDef.DIVING_PLATFORM && part != MicroPartDef.BALL_SPOUT &&
            !needsWater || key == PlainWater)
    internal var dive: DiveAim? = null
    internal var surfPress: SurfPress? = null
    internal fun openHatch() = part == MicroPartDef.DRENCH_TANK && discharge()
    internal fun fireCannon(raised: Boolean): Boolean {
        if (part != MicroPartDef.WATER_CANNON || !discharge()) return false
        control = if (raised) 1 else 0
        return true
    }
    internal fun scoreGoal() = part == MicroPartDef.POLO_GOAL && discharge()
    internal fun serveBall() = part == MicroPartDef.BALL_SPOUT && discharge()
    internal fun launchDive() = part == MicroPartDef.DIVING_PLATFORM && discharge()
    internal fun stepOnPad() = part == MicroPartDef.SURF_PAD && discharge()

    private fun discharge(): Boolean {
        if (phase != BucketPhase.FILL || content != PlainWater || water != part.capacity) return false
        phase = BucketPhase.DUMP
        remaining = phase.duration
        return true
    }
    fun export(key: FluidKey, requested: Int, execute: Boolean): Int {
        if (part != MicroPartDef.FLUID_PORT || !mode || content != key || requested <= 0) return 0
        val n = minOf(requested,water)
        if (execute) water -= n
        return n
    }
    var phase = BucketPhase.FILL
    var remaining = 0
    var speed = 0 // millidegrees/tick
    var manual = 0
    internal var control = 0
    internal var tipRight: Boolean
        get() = part == MicroPartDef.ROCKING_TROUGH && control == 1
        set(value) { control = if (value) 1 else 0 }
    internal val countdown get() = if (part == MicroPartDef.TIMED_CURTAIN) maxOf(0,control-1) else 0

    // Age while rising or holding. The return stroke follows the remaining
    // paid duration, so a missing chunk cannot lower a deck for free.
    internal val lift get() = minOf(control,LiftPlatform.TRAVEL)

    internal inline fun advanceLift(ticks: Int, raise: (Int,Int) -> Boolean): Boolean {
        if (part != MicroPartDef.LIFT_PLATFORM || phase != BucketPhase.FILL || water != part.capacity ||
            content != PlainWater) return false
        val next = LiftPlatform.advance(control,ticks,raise)
        if (next == control) return false
        if (next == LiftPlatform.RELEASE) {
            if (!discharge()) return false
            control = remaining
        } else control = next
        return true
    }

    internal fun advanceCurtain(ticks: Int): Boolean {
        if (part != MicroPartDef.TIMED_CURTAIN || phase != BucketPhase.FILL || water != part.capacity) return false
        val next = CurtainControl.advance(control,power,ticks)
        if (next == control) return false
        if (next == CurtainControl.FIRE) {
            control = 0
            phase = BucketPhase.DUMP
            remaining = phase.duration
        } else control = next
        return true
    }
    var power = 0
    var shaft = 0
    internal var portBusy = false
    var flow = 0
    var throughput = 0L
    var spilled = 0L
    var splashedIn = 0L
    var flowMask = 0
    var path = emptyList<MicroPoint>()
    internal var persistedChange = false
    internal var meterOnly = false
    internal var phaseChanged = false
    internal var urgentFlowChange = false
    val face get() = MicroFace.entries[(word ushr 8) and 7]
    val mode get() = word and MicroPartDef.MODE != 0
    val slant get() = word and MicroPartDef.SLANT != 0
    val open get() = word and MicroPartDef.OPEN != 0 && power == 0
    val straightUp get() = part == MicroPartDef.PULSE_GEYSER || part == MicroPartDef.FOUNTAIN_NOZZLE && face == U
    val acceptsFall get() = when (part) {
        MicroPartDef.FLUME, MicroPartDef.RETURN_DRAIN, MicroPartDef.SPLASH_WHEEL -> true
        MicroPartDef.TIPPING_BUCKET -> phase == BucketPhase.FILL
        else -> part.fixture?.catches == true
    }
    val rate get() = if (part == MicroPartDef.CREATIVE_PUMP) (if (selected == null) 0 else 50)
        else maxOf(if (manual > 0) 10 else 0, if (power > 0) 10+power else 0, if (shaft > 0) 10+2*shaft else 0)
    val head get() = if (rate == 0) 0 else if (part == MicroPartDef.CREATIVE_PUMP) 96 else 18 + if (shaft*2 > power) shaft else power

    fun blocked(d: MicroFace) = word and (d.bit shl 11) != 0
    fun facing(f: MicroFace) = (word and (7 shl 8).inv()) or (f.ordinal shl 8)

    /** Distinct channels avoid accidentally joining a flume to the side of a pipe. */
    private fun channel(d: MicroFace, out: Boolean): Int {
        if (blocked(d)) return 0
        val axial = d == face || d == face.back
        return when (part) {
            MicroPartDef.COPPER_PIPE -> 1
            MicroPartDef.GLASS_PIPE -> if (axial) 1 else 0
            MicroPartDef.COPPER_VALVE -> if (axial && open) 1 else 0
            MicroPartDef.BRASS_PUMP -> if (d == if (out) face else face.back) 1 else 0
            MicroPartDef.CREATIVE_PUMP -> if (out && d == face) 3 else 0
            MicroPartDef.FLUID_PORT -> if (d == face.back && mode != out) 1 else 0
            MicroPartDef.FLUME -> if (d.dy == 0 && !(mode && d == face)) 2 else 0
            MicroPartDef.FLUME_SPILLWAY -> if (!out && d != face) 3 else 0
            MicroPartDef.TIPPING_BUCKET -> if (!out && d == face.back) 1 else 0
            MicroPartDef.SHOWERHEAD, MicroPartDef.DRENCH_TANK, MicroPartDef.TIMED_CURTAIN,
            MicroPartDef.SPRAY_RING, MicroPartDef.POLO_GOAL -> if (!out && d == U) 1 else 0
            MicroPartDef.FOUNTAIN_NOZZLE, MicroPartDef.PULSE_GEYSER, MicroPartDef.INDEX_SPRINKLER,
            MicroPartDef.BRIDGE_SPOUT, MicroPartDef.SWITCH_SPOUT, MicroPartDef.RAFT_ARCH,
            MicroPartDef.ROCKING_TROUGH, MicroPartDef.SURF_PAD, MicroPartDef.DIVING_PLATFORM,
            MicroPartDef.BALL_SPOUT, MicroPartDef.LIFT_PLATFORM, MicroPartDef.WHIRLPOOL_JET,
            MicroPartDef.WAVE_MAKER, MicroPartDef.SWEEPER_JET, MicroPartDef.WATER_CANNON, MicroPartDef.BUBBLE_LIFT,
            MicroPartDef.MOORING_JET -> if (!out && d == D) 1 else 0
            MicroPartDef.SPLASH_WHEEL -> 0
            MicroPartDef.RETURN_DRAIN -> when { out && d == face -> 1; !out && d.dy == 0 && d != face -> 2; else -> 0 }
        }
    }
    fun feeds(d: MicroFace, other: MicroCell): Boolean {
        val ch = channel(d,true)
        return ch and other.channel(d.back,false) != 0
    }
    fun connects(d: MicroFace, other: MicroCell) = feeds(d,other) || other.feeds(d.back,this)
}
