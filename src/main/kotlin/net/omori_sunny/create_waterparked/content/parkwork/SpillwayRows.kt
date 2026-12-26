package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.network.SpillwaySlicePayload
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Level-end settlement. Queue entries and deferred ray results never retain a Level or a BE. */
object SpillwayRows {
    private val water by lazy { SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER) }
    private data class Line(val face: Direction,val y: Int,val depth: Int,val n: Int)
    private data class Member(val pos: BlockPos,val id: UUID,val rev: Long,val face: Direction)
    private data class Work(val key: List<Member>,val paths: MutableList<ParkworkFlow.Path> = mutableListOf())
    private data class Impact(val point: Vec3,val velocity: Vec3,val q: Int,val face: Direction,val pool: Boolean)
    private class Queue {
        val submitted=linkedSetOf<BlockPos>()
        val partial=mutableMapOf<BlockPos,Work>()
        val impacts=SpillwayCadence<Impact>()
        var last=Long.MIN_VALUE
        var cursor=0
        var delivered=0L; var lost=0L; var deferred=0L; var sequence=0L
    }
    private val levels=WeakHashMap<ServerLevel,Queue>()
    data class Stats(val delivered: Long,val lost: Long,val deferred: Long)
    fun stats(level: ServerLevel) = levels[level]?.let { Stats(it.delivered,it.lost,it.deferred) } ?: Stats(0,0,0)
    internal fun submit(level: ServerLevel,pos: BlockPos) { levels.getOrPut(level,::Queue).submitted.add(pos) }
    internal fun detach(level: ServerLevel,root: SpillwayData) {
        levels[level]?.submitted?.remove(root.pos)
        val here=ChunkPos(root.pos)
        for (tile in root.layout.tiles) {
            val p=root.pos.local(tile.i,tile.j,root.face)
            val there=ChunkPos(p)
            if (here==there) continue
            val chunk=level.chunkSource.getChunkNow(there.x,there.z) ?: continue
            val cell=chunk.blockEntities[p]?.spill ?: continue
            if (cell.id!=root.id || cell.rev!=root.rev) continue
            val frame=cell.frame
            if (frame!=null && (frame.fill>0 || frame.strength>0)) {
                val stop=frame.copy(time=level.gameTime,fill=0,strength=0,stops=emptyList())
                cell.frame=stop
                PacketDistributor.sendToPlayersTrackingChunk(level,there,stop)
            }
            level.invalidateCapabilities(p)
        }
    }
    private fun BlockPos.dot(d: Direction) = x*d.stepX+z*d.stepZ
    private data class Plan(val roots: List<SpillwayData>,val debit: List<Int>)
    fun tick(level: ServerLevel) {
        val queue=levels[level] ?: return
        if (queue.last==level.gameTime) return
        queue.last=level.gameTime
        val groups=queue.submitted.mapNotNull { level.spillAt(it)?.root() }.groupBy { Line(it.face,it.pos.y,it.pos.dot(it.face),it.layout.size.span) }
        queue.submitted.clear()
        val plans=mutableListOf<Plan>()
        for ((line,all) in groups) {
            val r=line.face.clockWise
            val ordered=all.sortedBy { it.pos.dot(r) }
            var first=0
            for (i in ordered.indices) {
                val a=ordered[i]; val b=ordered.getOrNull(i+1)
                if (b!=null && a.layout.joinedTo(b.layout,Cell(b.pos.x-a.pos.x,b.pos.y-a.pos.y,b.pos.z-a.pos.z),a.face.turn,b.face.turn,true)) continue
                val row=ordered.subList(first,i+1)
                // Reserve from the pre-discharge snapshot. A lower row cannot spend today's incoming splash.
                plans+=Plan(row,row.map { it.machine!!.cycle.take(it.layout.rate,false) })
                first=i+1
            }
        }
        val pending=mutableSetOf<BlockPos>()
        var budget=2048
        queue.impacts.begin(level.gameTime)
        for (index in plans.indices) {
            val (row,debit)=plans[(index+queue.cursor)%plans.size]
            val key=row.first().pos
            val occupied=hashSetOf<BlockPos>()
            val cells=mutableListOf<SpillwayData>()
            var complete=true
            for ((idx,root) in row.withIndex()) {
                val layout=root.layout
                for (t in layout.tiles) {
                    val pos=root.pos.local(t.i,t.j,root.face)
                    val data=level.spillAt(pos)
                    if (data==null || data.id!=root.id || data.rev!=root.rev || data.be.isRemoved || data.readOnly ||
                        data.i!=t.i || data.j!=t.j || data.face!=root.face) { complete=false; continue }
                    occupied.add(pos); cells+=data
                    val edges=SpillwayLayout.encodeEdges(idx==0 && t.i==layout.columns.first,
                        idx==row.lastIndex && t.i==layout.columns.last,t.j==layout.rows.first,t.j==layout.rows.last)
                    val shell=data.shell
                    if (shell==null || shell.edges!=edges || shell.face!=data.face) {
                        data.shell=SpillwayCell.shell(data.be.blockState,edges,data.ports(level),t.j*16-layout.z0)
                        data.be.setChanged(); data.be.sendData()
                    } else if ((level.gameTime+pos.asLong())%40L==0L) data.updatePorts(level)
                }
            }
            val amount=if (complete) debit.sum() else 0
            val width=row.sumOf { it.layout.width }-4
            val paths=if (amount>0) {
                val members=row.map { Member(it.pos,it.id,it.rev,it.face) }
                val work=queue.partial[key]?.takeIf { it.key==members } ?: Work(members)
                var cursor=0
                for (data in cells) {
                    val s=data.shell!!
                    if (!s.front) continue
                    for (strip in SpillwayLayout.strips(s.start,s.end)) {
                        if (cursor++<work.paths.size || budget==0) continue
                        work.paths+=ParkworkFlow.trace(level,data.pos,s.face,strip.jet(s.z0),occupied)
                        budget--
                    }
                }
                if (work.paths.size<cursor) {
                    queue.partial[key]=work; pending+=key; queue.deferred+=amount
                    continue
                }
                for ((i,root) in row.withIndex()) root.machine!!.cycle.take(debit[i],true)
                work.paths
            } else emptyList()
            val capacity=row.sumOf { it.layout.capacity.toLong() }
            val stored=row.sumOf { it.machine!!.cycle.water.toLong() }
            val fill=(255*stored/capacity).toInt()
            val strength=if (amount==0) 0 else maxOf(1,(amount*255L/row.sumOf { it.layout.rate }).toInt())
            var px=0; var indexPath=0; var accepted=0
            for (cell in cells) {
                val s=cell.shell!!
                val stops=mutableListOf<Int>()
                if (s.front && amount>0) {
                    val jets=mutableListOf<Jet>(); val real=mutableListOf<Int>()
                    for (strip in SpillwayLayout.strips(s.start,s.end)) {
                        val path=paths[indexPath++]
                        val q=SpillwayLayout.share(amount,px,px+strip.width,width,level.gameTime)
                        px+=strip.width
                        val jet=strip.jet(s.z0)
                        if (q>0) {
                            accepted+=ParkworkFlow.deliver(level,path,q)
                            jets+=jet; real+=path.stop
                        }
                        // Delivery and extinguishing keep the original hit. Align only the visual slice and FX.
                        val hit=path.hit
                        if (hit==null || !level.isLoaded(hit.blockPos)) { stops+=path.stop; continue }
                        val p=hit.blockPos
                        val state=level.getBlockState(p)
                        val fluid=state.fluidState
                        val pool=!fluid.isEmpty && SpillwayImpact.pool(hit.direction==Direction.UP,state.block is LiquidBlock,
                            hit.location.y-p.y-fluid.getHeight(level,p))
                        val corrected=if (pool) SpillwayImpact.surfaceTime(jet,hit.location.y-cell.pos.y,
                            cell.pos.get(s.face.axis),s.face.stepX+s.face.stepZ,p.get(s.face.axis)) else null
                        stops+=if (corrected==null) path.stop else -maxOf(1,(corrected*ParkworkFlow.STEPS).roundToInt())
                        val id=SpillwayImpact.id(cell.pos.asLong(),strip.x0)
                        queue.impacts.offer(id,indexPath-1,q>0) {
                            val t=corrected ?: -path.stop/ParkworkFlow.STEPS
                            val point=if (corrected==null) hit.location else Vec3.atLowerCornerOf(cell.pos).add(ParkworkFlow.point(jet,t,s.face))
                            val velocity=Vec3(-jet.dz*s.face.stepX,SpillwayImpact.verticalSpeed(jet,t),-jet.dz*s.face.stepZ)
                            Impact(point,velocity,q,hit.direction,pool)
                        }
                    }
                    if (jets.isNotEmpty()) ParkworkFlow.extinguish(level,cell.pos,s.face,jets,real.toIntArray(),spillway=true)
                }
                val frame=SpillwaySlicePayload(cell.pos,cell.id,cell.rev,level.gameTime,s.edges,s.start,s.end,fill,strength,stops)
                if (cell.frame?.copy(time=frame.time)!=frame) {
                    cell.frame=frame
                    PacketDistributor.sendToPlayersTrackingChunk(level,ChunkPos(cell.pos),frame)
                }
            }
            queue.delivered+=accepted; queue.lost+=amount-accepted
            for (root in row) root.machine!!.settle(level,amount>0)
        }
        // Row fill is only a visual average. Sample each root after all incoming splashes, even on deferred rows.
        for (plan in plans) for (root in plan.roots) root.machine!!.syncSpillway(level)
        queue.impacts.flush { id,impact ->
            val space=FlowSpaceKey.Main(ServerWaterSimulation.epochFor(level),level.dimension().location())
            // Keep the lip's direction on the pool surface, unlike an isolated player splash.
            val tangent=if (impact.pool) impact.velocity.multiply(1.0,0.0,1.0).normalize() else null
            val source=SlideFxSource(space,id,++queue.sequence,level.gameTime,impact.point,impact.velocity,water,
                (impact.q/25.0).coerceAtMost(1.0),Vec3.atLowerCornerOf(impact.face.normal),tangent)
            ServerFxEvents.offer(SlideFxEvent.Splash(source,if (impact.pool) SplashKind.POOL_IMPACT else SplashKind.JET))
        }
        queue.partial.keys.retainAll(pending)
        queue.cursor=if (plans.isEmpty()) 0 else (queue.cursor+1)%plans.size
    }
}
