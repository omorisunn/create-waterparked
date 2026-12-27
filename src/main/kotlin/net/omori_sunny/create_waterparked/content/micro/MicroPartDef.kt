package net.omori_sunny.create_waterparked.content.micro

import net.omori_sunny.create_waterparked.content.micro.MicroFace.*

enum class MicroPartDef(val id: Int, val capacity: Int, val horizontal: Boolean = false) {
    COPPER_PIPE(1,50), GLASS_PIPE(2,50), BRASS_PUMP(3,100), COPPER_VALVE(4,50), FLUID_PORT(5,1000),
    FLUME(6,150,true), FLUME_SPILLWAY(7,100,true), TIPPING_BUCKET(8,500,true), SHOWERHEAD(9,75,true),
    FOUNTAIN_NOZZLE(10,75,true), SPLASH_WHEEL(11,500,true), RETURN_DRAIN(12,500,true), CREATIVE_PUMP(13,100);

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
    fun accepts(key: FluidKey) = content == null || content == key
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
    internal var phaseChanged = false
    internal var urgentFlowChange = false
    val face get() = MicroFace.entries[(word ushr 8) and 7]
    val mode get() = word and MicroPartDef.MODE != 0
    val slant get() = word and MicroPartDef.SLANT != 0
    val open get() = word and MicroPartDef.OPEN != 0 && power == 0
    val acceptsFall get() = when (part) {
        MicroPartDef.FLUME, MicroPartDef.RETURN_DRAIN, MicroPartDef.SPLASH_WHEEL -> true
        MicroPartDef.TIPPING_BUCKET -> phase == BucketPhase.FILL
        else -> false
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
            MicroPartDef.SHOWERHEAD -> if (!out && d == U) 1 else 0
            MicroPartDef.FOUNTAIN_NOZZLE -> if (!out && d == D) 1 else 0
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
