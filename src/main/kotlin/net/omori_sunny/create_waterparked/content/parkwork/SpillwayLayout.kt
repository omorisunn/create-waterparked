package net.omori_sunny.create_waterparked.content.parkwork

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** North-facing pixels relative to the NW corner of the anchor. All ranges are half open. */
data class SpillwayLayout(val size: WorkSize, val left: Int = 0, val right: Int = 0,
                          val bridgeLeft: Boolean = false, val bridgeRight: Boolean = false,
                          val kind: WorkKind = WorkKind.FLUME_SPILLWAY, val corner: Int = 0) {
    private val n = size.span
    // Unlike centred spillways/drains, the original 2x2 flume has its anchor in a corner.
    private val aligned = kind == WorkKind.FLUME && n == 2
    init {
        require(kind == WorkKind.FLUME_SPILLWAY || kind == WorkKind.FLUME || kind == WorkKind.RETURN_DRAIN)
        require(corner == 0 || aligned && corner in 1..3)
        require(left in 0..64 && right in 0..64 && n+left+right <= 64)
        require(n != 1 || left+right == 0)
        require(n == 2 && !aligned || !bridgeLeft && !bridgeRight)
        require(2*(n+left+right)+bridgeLeft.compareTo(false)+bridgeRight.compareTo(false) <= 128)
    }
    fun oriented(turn: Int) = if (aligned) copy(corner=turn.mod(4)) else this
    val z0 = if (!aligned) 8-8*n else if (corner in 1..2) -16 else 0
    val z1 = z0+16*n
    private val baseStart = if (!aligned) 8-8*n else if (corner >= 2) -16 else 0
    private val baseEnd = baseStart+16*n
    val x0 = baseStart-16*left-(if (bridgeLeft) 8 else 0)
    val x1 = baseEnd+16*right+(if (bridgeRight) 8 else 0)
    val width = x1-x0
    val capacity = kind.baseCapacityMb*n*width/16
    val rate = kind.rate*width/16
    val columns = Math.floorDiv(x0,16)..Math.floorDiv(x1-1,16)
    val rows = Math.floorDiv(z0,16)..Math.floorDiv(z1-1,16)
    val tiles = columns.flatMap { i -> rows.map { j -> tile(i,j) } }
    fun tile(i: Int,j: Int) = Tile(i,j,maxOf(0,x0-16*i),minOf(16,x1-16*i),maxOf(0,z0-16*j),minOf(16,z1-16*j))
    fun tileAt(offset: Cell, turn: Int): Tile? {
        val local = rotate(offset,-turn)
        return if (local.y == 0 && local.x in columns && local.z in rows) tile(local.x,local.z) else null
    }
    data class Tile(val i: Int,val j: Int,val x0: Int,val x1: Int,val z0: Int,val z1: Int) {
        val width get() = x1-x0
        fun offset(turn: Int) = rotate(Cell(i,0,j),turn)
        fun bounds(turn: Int): IntArray = when (turn.mod(4)) {
            0 -> intArrayOf(x0,z0,x1,z1)
            1 -> intArrayOf(16-z1,x0,16-z0,x1)
            2 -> intArrayOf(16-x1,16-z1,16-x0,16-z0)
            else -> intArrayOf(z0,16-x1,z1,16-x0)
        }
    }
    fun mirror() = copy(left=right,right=left,bridgeLeft=bridgeRight,bridgeRight=bridgeLeft,corner=if (aligned) 3-corner else 0)
    fun gapTo(other: SpillwayLayout, distance: Int) = distance*16+other.x0-x1
    fun joinedTo(other: SpillwayLayout,delta: Cell,turn: Int,otherTurn: Int,loaded: Boolean): Boolean {
        if (!loaded || kind!=other.kind || size!=other.size || turn!=otherTurn || z0!=other.z0) return false
        val local=rotate(delta,-turn)
        return local.y==0 && local.z==0 && gapTo(other,local.x)==0
    }
    fun added(sign: Int) = if (sign<0) x0-16 until x0 else x1 until x1+16
    /** The two half columns of a large centred extension may belong to different roots. */
    fun previewTiles(sign: Int): List<Tile> {
        val range=added(sign)
        return (Math.floorDiv(range.first,16)..Math.floorDiv(range.last,16)).flatMap { i ->
            rows.map { j -> tile(i,j).copy(x0=maxOf(0,range.first-16*i),x1=minOf(16,range.last+1-16*i)) }
        }
    }
    fun edges(tile: Tile,joins: Int) = encodeEdges(joins and 1==0 && tile.i==columns.first,
        joins and 2==0 && tile.i==columns.last,tile.j==rows.first,tile.j==rows.last)
    fun onSide(tile: Tile,clockwise: Int) = when (clockwise) {
        0 -> tile.j==rows.first
        1 -> tile.i==columns.last
        2 -> tile.j==rows.last
        else -> tile.i==columns.first
    }
    fun bridged(sign: Int) = if (sign<0) bridgeLeft else bridgeRight
    fun extend(sign: Int): SpillwayLayout? = when {
        n == 1 || width+16>1024 || bridged(sign) -> null
        sign<0 -> copy(left=left+1)
        else -> copy(right=right+1)
    }
    fun bridge(sign: Int): SpillwayLayout? = when {
        n != 2 || aligned || width+8>1024 || bridged(sign) -> null
        sign<0 -> copy(bridgeLeft=true)
        else -> copy(bridgeRight=true)
    }
    fun unlink(sign: Int) = if (sign<0) copy(bridgeLeft=false) else copy(bridgeRight=false)
    data class Cut(val remaining: SpillwayLayout?,val refund: Int)
    /** The left root (its right edge) owns the bridge item. Never count physical cells. */
    fun cut(pixel: Int): Cut {
        val x = pixel.coerceIn(x0,x1-1)
        val kept = when {
            x<baseStart -> copy(left=(baseStart-1-x)/16,bridgeLeft=false)
            x>=baseEnd -> copy(right=(x-baseEnd)/16,bridgeRight=false)
            else -> null
        }
        return Cut(kept,(if (kept == null) 1 else 0)+left+right-(kept?.left ?: 0)-(kept?.right ?: 0)+
            (if (bridgeRight && kept?.bridgeRight != true) 1 else 0))
    }
    data class Strip(val x0: Int,val x1: Int) {
        val width get() = x1-x0
        val column get() = Math.floorDiv(x0,16)
        fun jet(front: Int) = Jet((x0+x1)*.5-8,9.04,front-8.0,0.0,0.0,-1.25,width.toDouble(),true,MAX_DROP)
    }
    fun slices(joinLeft: Boolean,joinRight: Boolean) = buildList {
        for (i in columns) addAll(strips(maxOf(x0+(if (joinLeft) 0 else 2),i*16),minOf(x1-(if (joinRight) 0 else 2),i*16+16)))
    }
    companion object {
        const val MAX_DROP = 128
        // All lip strips share the same launch height and vertical velocity.
        val maxStop = (Strip(0,8).jet(0).end * ParkworkFlow.STEPS).roundToInt()

        fun encodeEdges(left: Boolean,right: Boolean,front: Boolean,back: Boolean) =
            (if (left) 1 else 0) or (if (right) 2 else 0) or (if (front) 4 else 0) or (if (back) 8 else 0)
        fun rotate(c: Cell, turn: Int) = when (turn.mod(4)) {
            0 -> c; 1 -> Cell(-c.z,c.y,c.x); 2 -> Cell(-c.x,c.y,-c.z); else -> Cell(c.z,c.y,-c.x)
        }
        fun inlet(face: Int,side: Int?) = side == null || face != side
        fun strips(start: Int,end: Int) = (start until end step 8).map { Strip(it,minOf(it+8,end)) }
        fun share(total: Int,a: Int,b: Int,width: Int,step: Long): Int {
            val k = step.mod(width)
            return ((total.toLong()*b+k)/width-(total.toLong()*a+k)/width).toInt()
        }
    }
}

internal object SpillwayImpact {
    // y = (y0 + dy*u - u²)/16 blocks. For g = 32 blocks/s², u = 16 * seconds.
    fun verticalSpeed(jet: Jet,u: Double) = jet.dy-2*u
    fun pool(top: Boolean,liquid: Boolean,error: Double) = top && liquid && abs(error)<.002

    /** Correct the chord's time only if the parabola still lands on this liquid block. */
    fun surfaceTime(jet: Jet,height: Double,axis: Int,step: Int,target: Int): Double? {
        val u=jet.fallingTime(height*16)
        val coordinate=axis+.5-(jet.z+jet.dz*u)*step/16
        return u.takeIf { it>0 && it<=jet.end && floor(coordinate).toInt()==target }
    }

    // Mix both halves of the packed cell position and the strip's local pixel; independent of row order.
    fun id(cell: Long,x: Int): Long {
        var z=cell+(x+1)*-7046029254386353131L
        z=(z xor (z ushr 30))*-4658895280553007687L
        z=(z xor (z ushr 27))*-7723592293110705685L
        return z xor (z ushr 31)
    }
}

/** One clock per dimension. Overdue sources compete by age, never by traversal order.
 * Only timing and fairness counters survive a tick, never a previously paid splash. */
internal class SpillwayCadence<T: Any> {
    internal class Slot<T>(val id: Long,var due: Long,var seen: Long) {
        var sent=0L
        var value: T?=null
    }
    private val slots=hashMapOf<Long,Slot<T>>()
    // Break ties by service count first: at 97+ strips a fixed ID tie-break penalizes the same lanes.
    private val worstFirst=Comparator<Slot<T>> { a,b -> when {
        a.due!=b.due -> b.due.compareTo(a.due)
        a.sent!=b.sent -> b.sent.compareTo(a.sent)
        else -> b.id.compareTo(a.id)
    } }
    private val chosen=PriorityQueue(16,worstFirst)
    private var now=0L
    val tracked get()=slots.size

    fun begin(tick: Long) {
        now=tick
        if (tick%12L==0L) slots.values.removeIf { tick-it.seen>=12 }
    }

    inline fun offer(id: Long,index: Int,paid: Boolean,value: () -> T) {
        val slot=slots.getOrPut(id) {
            // 0,3,1,4,2,5: the two halves of one outlet are three ticks apart.
            Slot(id,now+(index/2)%3+3*(index%2),now-1)
        }
        if (slot.seen==now) return
        slot.seen=now
        if (!paid || now<slot.due) return
        if (chosen.size==16) {
            if (worstFirst.compare(slot,chosen.peek())<=0) return
            chosen.remove().value=null
        }
        slot.value=value()
        chosen.add(slot)
    }

    fun flush(emit: (Long,T) -> Unit) {
        while (chosen.isNotEmpty()) {
            val slot=chosen.remove()
            val value=checkNotNull(slot.value)
            slot.value=null
            slot.due=now+6
            slot.sent++
            emit(slot.id,value)
        }
    }
}
