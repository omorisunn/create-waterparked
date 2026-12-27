package net.omori_sunny.create_waterparked.content.parkwork

import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.*

enum class WorkKind(val baseCapacityMb: Int, val rate: Int) {
    TIPPING_BUCKET(2_000,0), SHOWERHEAD(1_000,20), FOUNTAIN_NOZZLE(1_000,25),
    SPLASH_WHEEL(1_000,50), RETURN_DRAIN(4_000,0), FLUME_SPILLWAY(1_500,40), FLUME(1_000,0)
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
        Phase.DUMP -> 10+n*4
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
    var layout: SpillwayLayout? = if (spec.expandable) SpillwayLayout(spec.size,kind=spec.kind) else null
        internal set
    val capacity get() = layout?.capacity ?: spec.capacity
    val readyToTip get() = spec.kind == TIPPING_BUCKET && water >= BucketMotion.threshold(capacity)
    var water = 0; private set
    var phase = Phase.FILL; private set
    var elapsed = 0; private set
    var rpm = 0; private set
    fun restore(volume: Int, stage: Int, time: Int, speed: Int) {
        water = volume.coerceIn(0,capacity)
        phase = if (spec.kind == TIPPING_BUCKET) Phase.entries.getOrNull(stage) ?: Phase.FILL else Phase.FILL
        elapsed = time.coerceIn(0,maxOf(0,spec.duration(phase)-1))
        rpm = if (spec.isWheel) speed.coerceIn(0,32) else 0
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
    fun tick(): Int {
        if (spec.kind != TIPPING_BUCKET) {
            val out = take(layout?.rate ?: spec.rate,true)
            if (spec.isWheel) {
                val target = (8+8*spec.size.span)*out/spec.rate
                rpm += (target-rpm).coerceIn(-1,2)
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
