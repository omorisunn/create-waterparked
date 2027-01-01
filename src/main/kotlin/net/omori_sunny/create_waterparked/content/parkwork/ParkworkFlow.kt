package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.omori_sunny.create_waterparked.game.water.WaterRay
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import kotlin.math.abs
import kotlin.math.roundToInt

object ParkworkFlow {
    const val STEPS = 1024.0
    /** Credit only the measured amount from an upstream source. Returns the accepted mB. */
    fun collectFlume(level: ServerLevel, pos: BlockPos, amount: Int): Int {
        if (amount <= 0 || !level.isLoaded(pos)) return 0
        return level.spillAt(pos)?.root()?.machine?.takeIf { it.spec.basin }?.collectFall(amount) ?: 0
    }
    fun point(jet: Jet, t: Double, face: Direction): Vec3 {
        val x = (jet.x+jet.dx*t)/16
        val z = (jet.z+jet.dz*t)/16
        return Vec3(.5-x*face.stepZ-z*face.stepX,jet.height(t)/16,.5+x*face.stepX-z*face.stepZ)
    }

    /** Strips on the same lip share one forward trajectory. Only the longest extends the cell bounds. */
    internal fun curtainBounds(origin: BlockPos, face: Direction, jet: Jet, stop: Int): AABB {
        val t = abs(stop) / STEPS
        val forward = maxOf(0.0, -(jet.z + jet.dz * t) / 16 - .5)
        return AABB(origin).expandTowards(face.stepX * forward, minOf(0.0, jet.height(t) / 16), face.stepZ * forward)
            .inflate(.3)
    }

    internal data class Path(val stop: Int,val hit: BlockHitResult?=null,val unloaded: Boolean=false)

    /** Static geometry only. A probe holds neither a level nor a previous
     * hit. The loaded chunks, block shapes and free surfaces can change
     * between any two payments, even for a stationary stream. */
    private class Probe(private val origin: BlockPos, private val row: Set<BlockPos>,
                        start: Vec3, end: Vec3) : WaterRay(start,end) {
        override fun getBlockShape(state: BlockState, reader: BlockGetter, p: BlockPos): VoxelShape {
            if (p == origin || p in row || (state.block as? ParkworkProxyBlock)?.anchor(p,state) == origin)
                return Shapes.empty()
            val shape = super.getBlockShape(state,reader,p)
            val tank = (reader as? Level)?.flumeAt(p,state) ?: return shape
            val surface = tank.spill?.let { it.layout.waterBox(it.face,it.joins,tank.cycle.water) } ?: return shape
            return Shapes.or(shape,Shapes.box(0.0,.25,0.0,1.0,surface.maxY,1.0))
        }
    }

    /** Build each arm as far as it has actually flown. A new opening
     * extends the path lazily. A new obstacle stops the very next trace. */
    internal class Flights(pos: BlockPos, val face: Direction, val floor: Int, private val jets: List<Jet>) {
        val origin = pos.immutable()
        private val paths = Array(jets.size) { ArrayList<Probe>(if (jets[it].vertical) 1 else 4) }

        fun trace(level: ServerLevel, slot: Int) =
            ParkworkFlow.trace(level,origin,face,jets[slot],emptySet(),paths[slot])
    }

    internal fun trace(world: ServerLevel, origin: BlockPos, face: Direction, jet: Jet, row: Set<BlockPos> = emptySet()) =
        trace(world,origin,face,jet,row,null)

    private fun trace(world: ServerLevel, origin: BlockPos, face: Direction, jet: Jet,
                      row: Set<BlockPos>, saved: ArrayList<Probe>?): Path {
        fun at(t: Double) = point(jet,t,face).add(origin.x.toDouble(),origin.y.toDouble(),origin.z.toDouble())
        val limit = if (!jet.straightUp && origin.y - jet.drop < world.minBuildHeight)
            jet.fallingTime((world.minBuildHeight - origin.y)*16.0) else jet.end
        var time = 0.0
        var index = 0
        var from = saved?.firstOrNull()?.from ?: at(0.0)
        while (time < limit) {
            val next = if (jet.vertical) limit else minOf(limit,time+if (jet.dy>0) 1.0 else 2.0)
            val probe = saved?.getOrNull(index) ?: Probe(origin,row,from,at(next)).also { saved?.add(it) }
            if (!probe.loaded(world)) return Path((time*STEPS).roundToInt(),unloaded=true)
            val hit = world.clip(probe)
            if (hit.type == HitResult.Type.BLOCK) {
                val end = if (jet.vertical) jet.verticalHitTime((hit.location.y-origin.y)*16) else {
                    val fraction = (from.distanceTo(hit.location)/from.distanceTo(probe.to).coerceAtLeast(1e-9)).coerceIn(0.0,1.0)
                    time+(next-time)*fraction
                }
                return Path(-maxOf(1,(end*STEPS).roundToInt()),hit)
            }
            index++
            time = next
            from = probe.to
        }
        return Path((time*STEPS).roundToInt())
    }
    internal fun deliver(world: ServerLevel,path: Path,amount: Int) =
        path.hit?.let { deliver(world,it,amount) } ?: 0

    internal fun deliver(world: ServerLevel,hit: BlockHitResult,amount: Int): Int {
        val p=hit.blockPos
        if (amount<=0 || !world.isLoaded(p)) return 0
        val state=world.getBlockState(p)
        val block=state.block
        if (block is WorkPart) {
            val root=if (block.expandable) world.spillAt(p)?.root()?.pos ?: return 0 else block.anchor(p,state)
            return if (world.isLoaded(root)) world.machine(root)?.collectFall(amount) ?: 0 else 0
        }
        return if (state.hasBlockEntity()) MicroWaterWorld.offerExternalSplash(world,hit,amount) else 0
    }
    fun discharge(world: ServerLevel, origin: BlockPos, state: BlockState, spec: WorkSpec, amount: Int): IntArray {
        val face = state.getValue(HORIZONTAL_FACING)
        val jets = spec.jetsFor(state)
        val ends = IntArray(jets.size) { i ->
            val share=portion(amount,i,jets.size)
            if (share==0) 0 else trace(world,origin,face,jets[i]).also { deliver(world,it,share) }.stop
        }
        extinguish(world,origin,face,jets,ends,spec.kind == WorkKind.TIPPING_BUCKET)
        return ends
    }
    /** Each jet is monotone on X and Z. Include the apex only if it falls
     * before the first hit. Long arches can reach past the normal search box. */
    internal fun fixtureBounds(origin: BlockPos, face: Direction, jets: List<Jet>, ends: IntArray): AABB {
        var box = AABB(origin)
        for (i in ends.indices) {
            if (ends[i] == 0) continue
            val jet = jets[i]
            val stop = abs(ends[i])/STEPS
            val top = minOf(stop,maxOf(0.0,jet.dy*.5))
            val section = AABB(point(jet,0.0,face),point(jet,stop,face))
                .setMaxY(jet.height(top)/16).inflate(jet.width/32)
            box = box.minmax(section.move(origin))
        }
        return box
    }

    internal fun extinguish(world: ServerLevel,origin: BlockPos,face: Direction,jets: List<Jet>,ends: IntArray,
                            bucket: Boolean=false, spillway: Boolean=false, fixture: Boolean=false) {
        if (world.gameTime%4L == 0L) {
            val base = Vec3.atLowerCornerOf(origin)
            val area = when {
                spillway -> curtainBounds(origin,face,jets.first(),ends.maxOf { abs(it) })
                fixture -> fixtureBounds(origin,face,jets,ends)
                else -> AABB(origin).inflate(6.0,13.0,6.0)
            }
            val wet = world.getEntitiesOfClass(LivingEntity::class.java,area) { !it.isSpectator && (bucket || it.isOnFire) }
            for (entity in wet) {
                val bounds = entity.boundingBox.move(base.reverse())
                for ((i,jet) in jets.withIndex()) {
                    val end = abs(ends[i])/STEPS
                    val radius = jet.width/32
                    val target = bounds.inflate(radius)
                    var t = 0.0
                    var hit = false
                    while (t < end) {
                        val next = minOf(end,t+1.0)
                        val p = point(jet,t,face)
                        if (target.contains(p) || target.clip(p,point(jet,next,face)).isPresent) { hit=true; break }
                        t = next
                    }
                    if (hit) {
                        entity.clearFire()
                        if (bucket && !entity.isPassenger) entity.fallDistance = 0f
                        break
                    }
                }
            }
        }
    }
}
