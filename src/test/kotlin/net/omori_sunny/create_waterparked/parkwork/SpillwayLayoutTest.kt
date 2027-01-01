package net.omori_sunny.create_waterparked.parkwork

import com.google.gson.JsonParser
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.parkwork.SpillwayMesh
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.network.SpillwaySlicePayload
import org.joml.Matrix4f
import org.joml.Vector3f
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** No Minecraft bootstrap: geometry, hit ownership and integer hydraulics. */
object SpillwayLayoutTest {
    private class Box(val from: IntArray,val to: IntArray,val faces: List<Direction>)

    private fun closedShells() {
        val folder=File("src/main/resources/assets/create_waterparked/models/block/parkwork/spillway")
        val pieces=folder.listFiles()!!.filter { it.extension=="json" }.associate { file ->
            val model=file.reader().use { JsonParser.parseReader(it).asJsonObject }
            file.nameWithoutExtension to model.getAsJsonArray("elements").map { element ->
                val box=element.asJsonObject
                fun point(key: String)=IntArray(3) { box.getAsJsonArray(key)[it].asInt }
                Box(point("from"),point("to"),box.getAsJsonObject("faces").keySet().map { Direction.valueOf(it.uppercase()) })
            }
        }
        val inlets=Direction.entries.filter { it!=Direction.NORTH }
        val steps=Direction.entries.associateWith { Cell(it.stepX,it.stepY,it.stepZ) }
        fun verify(row: List<SpillwayLayout>,ports: List<Direction>): Int {
            var faces=0
            val label="$row ports=$ports"
            val solid=hashSetOf<Cell>()
            val emitted=hashMapOf<Cell,Int>()
            var start=0
            for ((index,layout) in row.withIndex()) {
                for (t in layout.tiles) {
                    val left=index==0 && t.i==layout.columns.first
                    val right=index==row.lastIndex && t.i==layout.columns.last
                    val back=t.j==layout.rows.last
                    val edges=SpillwayLayout.encodeEdges(left,right,t.j==layout.rows.first,back)
                    val pipes=ports.filter { when (it) {
                        Direction.WEST -> left; Direction.EAST -> right; Direction.SOUTH -> back
                        else -> true
                    } }.sumOf { 1 shl it.ordinal }
                    val shell=SpillwayShell(Direction.NORTH,layout.size.span,t.x0,t.x1,t.z0,t.z1,edges,pipes,16*t.j-layout.z0)
                    val origin=Cell(start-layout.x0+16*t.i,0,16*t.j)
                    fun pixels(lo: IntArray,hi: IntArray,visit: (Cell)->Unit) {
                        for (x in lo[0] until hi[0]) for (y in lo[1] until hi[1]) for (z in lo[2] until hi[2]) {
                            if (x in 0..15 && y in 0..15 && z in 0..15) visit(origin+Cell(x,y,z))
                        }
                    }
                    // The reference solid is a union of JSON boxes, independent of face availability and X scans.
                    val mesh=SpillwayMesh<Unit>(shell) { name,matrix ->
                        pieces.getValue(name).flatMap { box ->
                            val (lo,hi)=bounds(box,matrix)
                            pixels(lo,hi) { solid.add(it) }
                            box.faces.map { face ->
                                val dir=Direction.rotate(matrix,face)
                                SpillwayMesh.Face(dir,vertices(lo,hi,dir),Unit)
                            }
                        }
                    }
                    mesh.build { dir,verts,_ ->
                        faces++
                        val axis=dir.axis.ordinal
                        fun pixel(i: Int,a: Int)=(Float.fromBits(verts[8*i+a])*16).roundToInt()
                        // A clipped half-panel must keep the original texel pitch.
                        for (i in 0..3) for (channel in 0..1) {
                            val expected=(pixel(i,(axis+channel+1)%3)+16)/64f
                            val actual=Float.fromBits(verts[8*i+4+channel])
                            check(abs(expected-actual)<1e-6f) { "$label: stretched UV on $dir" }
                        }
                        val lo=IntArray(3) { a -> (0..3).minOf { pixel(it,a) } }
                        val hi=IntArray(3) { a -> (0..3).maxOf { pixel(it,a) } }
                        for (a in 0..2) check(lo[a]>=0 && hi[a]<=16 && (if (a==axis) lo[a]==hi[a] else lo[a]<hi[a])) { "$label: invalid $dir quad" }
                        // Address a face by its occupied voxel and outward normal, including faces on plane 16.
                        if (dir.axisDirection==Direction.AxisDirection.POSITIVE) lo[axis]-- else hi[axis]++
                        check(lo[axis]>=0 && hi[axis]<=16) { "$label: inward boundary $dir" }
                        pixels(lo,hi) { p ->
                            val bit=1 shl dir.ordinal
                            val mask=emitted[p] ?: 0
                            check(mask and bit==0) { "$label: duplicate $dir at $p" }
                            emitted[p]=mask or bit
                        }
                    }
                }
                start+=layout.width
            }
            check(solid.isNotEmpty())
            for (p in solid) {
                val mask=emitted.remove(p) ?: 0
                for ((dir,step) in steps) {
                    val exposed=p+step !in solid
                    check((mask and (1 shl dir.ordinal)!=0)==exposed) {
                        "$label: ${if (exposed) "missing" else "internal"} $dir at $p"
                    }
                }
            }
            check(emitted.isEmpty()) { "$label: face on empty voxel ${emitted.keys.first()}" }
            return faces
        }
        val large=SpillwayLayout(WorkSize.LARGE)
        val bridge=large.copy(bridgeLeft=true,bridgeRight=true)
        val jumbo=SpillwayLayout(WorkSize.JUMBO)
        val rows=listOf(listOf(SpillwayLayout(WorkSize.MEDIUM)),listOf(large),listOf(large.copy(left=1,right=1)),
            listOf(bridge),listOf(large.bridge(1)!!,bridge,large.bridge(-1)!!),listOf(jumbo),listOf(jumbo.copy(left=1,right=2)))
        for (row in rows) {
            val bare=verify(row,emptyList())
            for (d in inlets) verify(row,listOf(d))
            val piped=verify(row,inlets)
            val n=row.first().size.span
            if (row.size==1 && row.first().width==16*n) {
                check(bare<=listOf(40,120,140)[n-1] && piped<=listOf(110,760,500)[n-1]) {
                    "Spillway $n rendered $bare faces ($piped with all pipes)"
                }
            }
        }
        println("PASS: closed spillway meshes for ${rows.size} layouts, bare, individual and combined inlets")
    }

    private fun bounds(box: Box,matrix: Matrix4f): Pair<IntArray,IntArray> {
        fun point(p: IntArray): IntArray {
            val v=matrix.transformPosition(Vector3f(p[0]/16f,p[1]/16f,p[2]/16f))
            return intArrayOf((16*v.x).roundToInt(),(16*v.y).roundToInt(),(16*v.z).roundToInt())
        }
        val a=point(box.from); val b=point(box.to)
        return IntArray(3) { minOf(a[it],b[it]) } to IntArray(3) { maxOf(a[it],b[it]) }
    }

    // Four corners in the block vertex format; only the faces present in the JSON feed the mesher.
    private fun vertices(lo: IntArray,hi: IntArray,dir: Direction): IntArray {
        val axis=dir.axis.ordinal
        val data=IntArray(32)
        for (i in 0..3) for (a in 0..2) {
            val high=when (a) {
                axis -> dir.axisDirection==Direction.AxisDirection.POSITIVE
                (axis+1)%3 -> i==1 || i==2
                else -> i>=2
            }
            data[8*i+a]=((if (high) hi[a] else lo[a])/16f).toRawBits()
        }
        // Affine UVs in a subregion of an atlas, independent of winding.
        for (i in 0..3) for (channel in 0..1) {
            val pos=Float.fromBits(data[8*i+(axis+channel+1)%3])
            data[8*i+4+channel]=((pos+1f)/4f).toRawBits()
        }
        return data
    }

    private fun visibleCurtains() {
        val pos = BlockPos(-13, 149, -17)
        val maxStop = SpillwayLayout.maxStop
        val packet = SpillwaySlicePayload(pos, java.util.UUID(0L,1L), 1, 1, 4, 0, 16, 255, 255, listOf(maxStop,-maxStop))
        val tag = net.minecraft.nbt.CompoundTag()
        packet.writeTag(tag)
        check(SpillwaySlicePayload.fromTag(tag,pos,packet.owner,packet.rev) == packet)
        for (sign in listOf(-1,1)) {
            check(runCatching { packet.copy(stops=listOf(0,sign*(maxStop+1))) }.exceptionOrNull() is IllegalArgumentException)
        }
        val base = Vec3.atLowerCornerOf(pos)
        for (face in Direction.Plane.HORIZONTAL) for (lip in listOf(0, 8)) {
            val jet = SpillwayLayout.Strip(0, 8).jet(lip)
            check(SpillwayLayout.maxStop == (jet.end * ParkworkFlow.STEPS).roundToInt())
            for (drop in listOf(1, 12, 13, 64, 128)) {
                val stop = (jet.fallingTime(-16.0 * drop) * ParkworkFlow.STEPS).roundToInt()
                val bounds = ParkworkFlow.curtainBounds(pos, face, jet, -stop)
                check(bounds == ParkworkFlow.curtainBounds(pos, face, jet, stop))
                val height = bounds.maxY - bounds.minY
                check(height < drop + 2 && height >= drop + 1)
                for (j in 0..16) for (strip in SpillwayLayout.strips(0,16)) {
                    val t = stop / ParkworkFlow.STEPS * j / 16
                    val point = base.add(ParkworkFlow.point(strip.jet(lip), t, face))
                    val side = Vec3.atLowerCornerOf(face.clockWise.normal).scale(strip.width / 32.0)
                    check(bounds.contains(point.add(side)) && bounds.contains(point.subtract(side)))
                }
                val foot = base.add(ParkworkFlow.point(jet, stop / ParkworkFlow.STEPS, face))
                check(bounds.distanceToSqr(foot) == 0.0 && bounds.distanceToSqr(foot.add(0.0,-130.0,0.0)) > 128*128)
            }
        }
    }

    private fun impacts() {
        visibleCurtains()
        val strips=SpillwayLayout(WorkSize.MEDIUM).slices(false,false)
        val jet=strips.first().jet(0)
        val failures=mutableListOf<String>()
        fun expect(ok: Boolean, message: String) { if (!ok) failures+=message }
        val speed=SpillwayImpact.verticalSpeed(jet,jet.fallingTime(jet.y-4*16))
        expect(speed == -16.0,"4-block drop: vy=$speed")
        expect(SpillwayImpact.pool(true,true,.001),"source surface rejected")
        expect(!SpillwayImpact.pool(false,true,.0),"side treated as pool")
        expect(!SpillwayImpact.pool(true,false,.0),"solid treated as pool")
        expect(!SpillwayImpact.pool(true,true,-.01),"submerged hit treated as pool")
        // South-facing large spillway at Y=-54, top source block Y=-60, front half-cell Z=-13.
        val large=strips.first().jet(8)
        val height=-6+8.0/9
        val u=checkNotNull(SpillwayImpact.surfaceTime(large,height,-13,1,-12))
        val gap=abs(large.height((u*1024).roundToInt()/1024.0)/16-height)
        expect(gap<.001,"quantized curtain misses water by $gap blocks")
        expect(SpillwayImpact.surfaceTime(large,height,-13,-1,-14)==u,"reversed lip missed at negative coordinates")
        // At this height the traced chord lands just inside the old cell but the parabola crosses the border.
        val edge=large.height(6.42)/16
        expect(SpillwayImpact.surfaceTime(large,edge,-13,1,-13)==null,"correction crossed a cell boundary")
        for (front in listOf(0,8)) for (step in listOf(-1,1)) for (drop in listOf(13,24,48,64,96,128)) {
            val fall=strips.first().jet(front)
            val y=-drop+8.0/9
            val time=fall.fallingTime(y*16)
            val target=kotlin.math.floor(-13+.5-(fall.z+fall.dz*time)*step/16).toInt()
            expect(SpillwayImpact.surfaceTime(fall,y,-13,step,target)==time,"lost splash at $drop blocks, front=$front, step=$step")
            expect(SpillwayImpact.surfaceTime(fall,y,-13,step,target+step)==null,"splash crossed a block boundary")
        }
        expect(SpillwayImpact.surfaceTime(large,-129.0,-13,1,-9)==null,"correction exceeded trace limit")
        val ids=strips.map { SpillwayImpact.id(-53L,it.x0) }
        expect(ids.distinct().size==2 && ids==strips.map { SpillwayImpact.id(-53L,it.x0) },"non-unique/unstable strip IDs")
        fun run(n: Int, ticks: Int, amount: Int?=null, offset: Int=0, multiRow: Boolean=false): List<List<Int>> {
            val cadence=SpillwayCadence<Int>()
            val times=List(n) { mutableListOf<Int>() }
            val sources=LongArray(n) { SpillwayImpact.id(it.toLong()/2,if (it%2==0) 2 else 10) }
            for (t in 0 until ticks) {
                val time=t.toLong()+offset
                cadence.begin(time)
                val paid=BooleanArray(n)
                for (j in 0 until n) {
                    val i=if (multiRow) (j+t*2)%n else j
                    val strip=strips[i%2]
                    paid[i]=amount==null || SpillwayLayout.share(amount,strip.x0-2,strip.x1-2,12,time)>0
                    cadence.offer(sources[i],if (multiRow) i%2 else i,paid[i]) { i }
                }
                var count=0
                cadence.flush { id,i ->
                    check(++count<=16 && paid[i] && sources[i]==id)
                    check(times[i].isEmpty() || t-times[i].last()>=6)
                    times[i]+=t
                }
            }
            for (t in ticks..ticks+48) {
                cadence.begin(t.toLong()+offset)
                cadence.flush { _,_ -> error("replayed after stop") }
            }
            check(cadence.tracked==0)
            return times
        }
        val low=run(2,120,1).map { it.size }
        val full=run(2,60,40)
        val wide=run(128,240)
        val counts=wide.map { it.size }
        println("Impact: vy=$speed gap=$gap low=$low full=${full.map { it.size }} first=${full.map { it.firstOrNull() }} wide=${counts.min()}..${counts.max()} silent=${counts.count { it==0 }}")
        expect(low.all { it>=9 },"starved at 1 mB/t: $low")
        for (phase in 1..11) expect(run(2,120,1,phase).all { it.size>=9 },"starved at offset $phase")
        expect(full.all { it.size==10 } && abs(full[0].first()-full[1].first())==3,"unbalanced normal cadence")
        expect(counts.min()>=29 && counts.max()-counts.min()<=1,"unfair under overload: ${counts.min()}..${counts.max()}")
        val nearLimit=run(98,240).map { it.size }
        println("Impact: 98 strips at 240 ticks=${nearLimit.min()}..${nearLimit.max()}")
        expect(nearLimit.all { it in 39..40 },"unfair at 98 strips")
        expect(run(128,240,multiRow=true).all { it.size>=29 },"rotating rows starved")
        expect(run(2048,256).all { it.size==2 },"full ray budget starved")
        check(failures.isEmpty()) { failures.joinToString() }
    }

    @JvmStatic fun main(args: Array<String>) {
        closedShells()
        impacts()
        val anchor = Cell(-16,62,-1)
        for (size in WorkSize.entries) for (turn in 0..3) {
            val base = SpillwayLayout(size)
            val n = size.span
            check(base.capacity == 1500*n*n && base.rate == 40*n)
            val along=SpillwayLayout.rotate(Cell(n,0,0),turn)
            check(base.joinedTo(base,along,turn,turn,true))
            check(!base.joinedTo(base,along,turn,turn,false))
            check(!base.joinedTo(base,along,turn,(turn+1)%4,true))
            for (delta in listOf(Cell(1,0,0),Cell(0,1,0),Cell(0,0,1))) {
                check(!base.joinedTo(base,along+SpillwayLayout.rotate(delta,turn),turn,turn,true))
            }
            check(!base.joinedTo(SpillwayLayout(WorkSize.entries[n%3]),along,turn,turn,true))
            for (l in 0..2) for (r in 0..2) {
                if (n == 1 && l+r != 0) {
                    val roots = (-l..r).map { anchor + SpillwayLayout.rotate(Cell(it,0,0),turn) }
                    check(roots.distinct().size == l+r+1 && base.gapTo(base,1) == 0)
                    check(roots.indices.sumOf { base.slices(it>0,it<roots.lastIndex).sumOf { strip -> strip.width } } == 16*roots.size-4)
                    continue
                }
                val layout = base.copy(left=l,right=r)
                val points = mutableSetOf<Cell>()
                for (tile in layout.tiles) {
                    val offset = tile.offset(turn)
                    check(offset == tile.offset(turn+4))
                    check(tile == layout.tileAt(offset,turn))
                    val pos = anchor + offset
                    val bounds = tile.bounds(turn)
                    check(bounds.all { it in 0..16 })
                    for (x in bounds[0] until bounds[2]) for (z in bounds[1] until bounds[3]) {
                        check(points.add(Cell(pos.x*16+x,62,pos.z*16+z)))
                    }
                    check((0..5).count { SpillwayLayout.inlet(turn,it) } == 5)
                    check(!SpillwayLayout.inlet(turn,turn) && SpillwayLayout.inlet(turn,null))
                }
                check(points.size == (n+l+r)*n*256)
                check(layout.mirror().mirror() == layout)
                check(layout.mirror().left == r)
                for (sign in listOf(-1,1)) {
                    val added=layout.added(sign)
                    check(added.count()==16 && added.none { it in layout.x0 until layout.x1 })
                    val previews=added.groupBy { Math.floorDiv(it,16) }
                    check(previews.size==if (size==WorkSize.LARGE) 2 else 1)
                    if (size==WorkSize.LARGE) check(previews.values.all { it.size==8 })
                }
                val tank = WorkCycle(WorkSpec(WorkKind.FLUME_SPILLWAY,size))
                tank.layout = layout
                tank.restore(Int.MAX_VALUE,0,0,0)
                check(tank.water == layout.capacity && tank.fill(10,true) == 0)
                check(tank.tick() == layout.rate)
                val front = layout.slices(false,false)
                check(front.sumOf { it.width } == layout.width-4)
                check(front.all { it.width in 1..8 })
                check(front.zipWithNext().all { (a,b) -> a.x1 == b.x0 })
                val joined = layout.slices(true,true)
                check(joined.sumOf { it.width } == layout.width)
                for (q in listOf(0,1,2,layout.rate,Int.MAX_VALUE)) for (step in -1L..32L) {
                    val portions = front.map { SpillwayLayout.share(q,it.x0-front.first().x0,it.x1-front.first().x0,layout.width-4,step) }
                    check(portions.all { it >= 0 } && portions.sum() == q)
                }
                val cuts = front.mapIndexed { i,s ->
                    val jet = s.jet(layout.z0)
                    if (i == front.size/2) jet.fallingTime(-16.0) else jet.end
                }
                check(cuts[front.size/2] < cuts.first())
                check(front.first().jet(layout.z0).z == -8.0*n)
                if (size != WorkSize.MEDIUM) for (sign in listOf(-1,1)) {
                    val next = layout.extend(sign)!!
                    check(next.width == layout.width+16 && next.rows == layout.rows)
                    check(next.cut(if (sign<0) next.x0 else next.x1-1).remaining == layout)
                    val cut = next.cut(if (sign<0) base.x0-1 else base.x1)
                    check(cut.refund == 1+if (sign<0) l else r)
                }
                check(layout.cut(8).let { it.remaining == null && it.refund == 1+l+r })
            }
        }
        val large = SpillwayLayout(WorkSize.LARGE)
        val extended = large.extend(1)!!.extend(1)!!
        check(extended.x0 == -8 && extended.x1 == 56 && extended.columns == -1..3)
        check(extended.tile(2,0).width == 16 && extended.tile(3,0).width == 8)
        check(extended.cut(23).remaining == null && extended.cut(24).remaining == large)
        check(extended.cut(39).refund == 2 && extended.cut(40).refund == 1)
        check(large.gapTo(large,3) == 16 && large.gapTo(large,4) == 32)
        val a = large.bridge(1)!!; val b = large.bridge(-1)!!
        check(a.gapTo(b,3) == 0 && a.width+b.width == 80)
        check(a.rate == 100 && a.capacity == 7500 && a.extend(1) == null)
        check(a.cut(24).remaining == large && b.cut(-9).remaining == large)
        check(a.cut(24).refund + b.cut(-9).refund == 1)
        check(SpillwayLayout(WorkSize.JUMBO,61).extend(-1) == null)
        check(runCatching { large.copy(left=Int.MAX_VALUE) }.isFailure)
        check(runCatching { large.copy(left=-1) }.isFailure)
        println("PASS: spillway rotations, negative chunks, cuts, bridge ownership, inlets, row shares and independent trajectories")
    }
}
