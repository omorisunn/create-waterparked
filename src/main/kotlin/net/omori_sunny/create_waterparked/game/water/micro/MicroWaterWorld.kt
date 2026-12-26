package net.omori_sunny.create_waterparked.game.water.micro

import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.tick.LevelTickEvent
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure
import java.util.IdentityHashMap
import java.util.TreeSet
import kotlin.math.abs
import kotlin.math.ceil

/** All mutations are on the logical server thread. No references survive level or chunk unload. */
object MicroWaterWorld {
    data class Stats(var input: Long = 0, var output: Long = 0, var loss: Long = 0, var pumped: Long = 0,
                     var recycled: Long = 0, var sprayed: Long = 0, var difference: Long = 0, var generated: Long = 0)
    private val worlds = IdentityHashMap<ServerLevel,Simulation>()
    private fun simulation(level: ServerLevel) = worlds.getOrPut(level) { Simulation(level) }
    fun stats(level: ServerLevel) = simulation(level).stats.copy()
    fun loaded(level: ServerLevel, pos: BlockPos): MicroWaterparkBlockEntity? {
        if (!level.isLoaded(pos)) return null
        return (level.getBlockEntity(pos) as? MicroWaterparkBlockEntity)?.takeUnless { it.isRemoved }
    }
    fun add(level: ServerLevel, pos: BlockPos) {
        simulation(level).hosts.add(pos.asLong())
        changed(level,pos)
    }
    fun remove(level: ServerLevel, pos: BlockPos) {
        val sim = worlds[level] ?: return
        val key = pos.asLong()
        sim.hosts.remove(key); sim.probes.remove(key); sim.active.remove(key); sim.refresh.remove(key)
        sim.invalidate(pos)
    }
    fun changed(level: ServerLevel, pos: BlockPos) = simulation(level).invalidate(pos)
    fun wake(level: ServerLevel, pos: BlockPos) { simulation(level).wake(pos.asLong()) }
    fun spill(level: ServerLevel, amount: Int) { simulation(level).stats.loss += amount }
    fun external(level: ServerLevel, pos: BlockPos, amount: Int) {
        val sim = simulation(level)
        if (amount >= 0) sim.stats.input += amount else sim.stats.output -= amount
        sim.wake(pos.asLong())
    }
    fun offerExternalSplash(level: ServerLevel, hit: BlockHitResult, amountMb: Int): Int {
        if (amountMb <= 0) return 0
        val be = loaded(level,hit.blockPos) ?: return 0
        val coord = MicroEdit.cellAt(hit,false)
        if (coord.host != hit.blockPos.asLong()) return 0
        val c = be.grid[coord.index] ?: return 0
        if (!c.acceptsFall || c.part == SPLASH_WHEEL || !c.accepts(PlainWater)) return 0
        val accepted = minOf(amountMb,c.part.capacity-c.water)
        if (accepted > 0) { c.water += accepted; c.splashedIn += accepted; be.setChanged(); external(level,hit.blockPos,accepted) }
        return accepted
    }
    fun unload(event: LevelEvent.Unload) { (event.level as? ServerLevel)?.let { worlds.remove(it) } }
    fun tick(event: LevelTickEvent.Post) {
        val world = event.level as? ServerLevel ?: return
        if (world.gameTime % MICRO_STEP_TICKS == 0L) worlds[world]?.tick(world.gameTime/MICRO_STEP_TICKS)
    }

    private class Simulation(val world: ServerLevel) {
        val stats = Stats()
        val hosts = hashSetOf<Long>()
        private val powered = mutableMapOf<MicroCoord,MicroCell>()
        val active = TreeSet<Long>()
        val refresh = hashSetOf<Long>()
        val probes = hashSetOf<Long>()
        private var cursor: Long? = null
        private var selected = emptySet<Long>()
        private var solver: MicroNetworkSolver? = null
        private var nodes = emptyMap<MicroCoord,MicroCell>()
        private var epoch = 0
        private val wet = mutableMapOf<Int,Long>()

        fun wake(key: Long) { if (key in hosts) active.add(key) }
        fun invalidate(pos: BlockPos) {
            // An edited pump or valve can be in a different host from its driven OUT.
            for ((coord,c) in powered.toMap()) if (pos.asLong() in c.feedHosts) {
                powered.remove(coord)
                c.creativeFeed = false
                loaded(world,BlockPos.of(coord.host))?.let { CreativePipePressure.unregister(it,c.face.direction) }
            }
            epoch++; solver = null; nodes = emptyMap()
            fun queue(p: BlockPos) {
                val key = p.asLong()
                if (key in hosts) { refresh.add(key); active.add(key) }
            }
            queue(pos); for (d in Direction.entries) queue(pos.relative(d))
        }

        private fun probe(be: MicroWaterparkBlockEntity) {
            var power = 0; var shaft = 0
            for (d in Direction.entries) {
                val neighbour = be.blockPos.relative(d)
                if (!world.isLoaded(neighbour)) continue
                val state = world.getBlockState(neighbour)
                power = maxOf(power,world.getSignal(neighbour,d))
                val kinetic = state.block as? IRotate ?: continue
                if (!kinetic.hasShaftTowards(world,neighbour,state,d.opposite)) continue
                val rpm = (world.getBlockEntity(neighbour) as? KineticBlockEntity)?.speed ?: continue
                shaft = maxOf(shaft,ceil(abs(rpm.toDouble())/8).toInt().coerceAtMost(16))
            }
            var changed = false
            be.grid.each { _,c ->
                if (c.part == BRASS_PUMP || c.part == COPPER_VALVE) {
                    val old = c.open
                    c.power = power; c.shaft = shaft
                    if (old != c.open) changed = true
                }
            }
            if (changed) invalidate(be.blockPos)
        }

        /** Include dry intermediary hosts as a group, but never visit disconnected sleeping samples. */
        private fun batch(): Map<Long,MicroWaterparkBlockEntity> {
            val result = linkedMapOf<Long,MicroWaterparkBlockEntity>()
            var count = 0
            val queue = ArrayDeque<Long>()
            val first = cursor?.let { active.ceiling(it) } ?: active.firstOrNull() ?: return result
            val seeds = (active.tailSet(first).asSequence()+active.headSet(first).asSequence()).iterator()
            cursor = null
            while (queue.isNotEmpty() || seeds.hasNext()) {
                val key = if (queue.isNotEmpty()) queue.removeFirst() else seeds.next()
                if (key in result || key !in hosts) continue
                val p = BlockPos.of(key)
                val be = loaded(world,p) ?: continue
                val size = be.grid.occupied.countOneBits()
                if (count+maxOf(size,1) > 4096) { cursor = key; break }
                count += maxOf(size,1); result[key] = be
                for (d in Direction.entries) {
                    val k = p.relative(d).asLong()
                    if (k in hosts && k !in result) queue.add(k)
                }
            }
            return result
        }

        private fun clip(a: MicroPoint,b: MicroPoint): MicroPoint? {
            MicroFallTracer.clipAtFloor(a,b,world.minBuildHeight)?.let { return it }
            val coord = b.cell()
            val pos = BlockPos.of(coord.host)
            if (!world.isLoaded(pos)) return null
            val state = world.getBlockState(pos)
            if (state.isAir) return b
            if (state.block is MicroWaterparkBlock) {
                if (coord.host !in selected) { wake(coord.host); return null }
                return b
            }
            val from = a.vec(); val to = b.vec()
            val fluid = state.fluidState
            if (!fluid.isEmpty && to.y <= pos.y+fluid.getHeight(world,pos)) return a
            val shape = state.getCollisionShape(world,pos)
            if (shape.isEmpty) return b
            val at = shape.clip(from,to,pos)?.location ?: return b
            return MicroPoint(at.x*3,at.y*3,at.z*3)
        }

        private fun MicroPoint.vec() = Vec3(x/3,y/3,z/3)
        private fun wetEntities(c: MicroCell) {
            val t = world.gameTime
            for (i in 1 until c.path.size) {
                val a = c.path[i-1].vec(); val b = c.path[i].vec()
                val box = AABB(a,b).inflate(.08)
                for (e in world.getEntities(null,box) { !it.isSpectator && it.isAlive }) {
                    if (t-(wet[e.id] ?: -100L) < 10) continue
                    val bounds = e.boundingBox.inflate(.05)
                    if (!bounds.contains(a) && !bounds.clip(a,b).isPresent) continue
                    wet[e.id] = t; e.clearFire()
                }
            }
        }

        fun tick(step: Long) {
            if (step%10L == 0L) {
                active.addAll(probes)
                wet.values.removeIf { world.gameTime-it >= 10 }
            }
            if (active.isEmpty()) return
            val batch = batch()
            val keys = batch.keys
            for ((key,be) in batch) {
                if (key in refresh) {
                    var wants = false
                    be.grid.each { _,c -> if (c.part == BRASS_PUMP || c.part == COPPER_VALVE || c.part == FLUID_PORT) wants = true }
                    if (wants) probes.add(key) else probes.remove(key)
                }
                if (key in probes) probe(be)
            }
            for ((key,be) in batch) if (refresh.remove(key)) be.refreshLinks()
            if (solver == null || keys != selected) {
                selected = keys.toSet()
                nodes = buildMap { for ((key,be) in batch) be.grid.each { i,c -> put(MicroCoord(key,i),c) } }
                solver = MicroNetworkSolver(nodes,probe = ::clip)
            }
            val current = solver ?: return
            val generation = epoch
            val demand = current.intakeRequests(step)
            val ports = nodes.filter { (k,c) -> c.part == FLUID_PORT && k.aligned(c.face) &&
                (c.mode && c.water > 0 || k in demand) }.keys.toList()
            for (i in 0 until minOf(42,ports.size)) {
                val k = ports[(step*42+i).mod(ports.size)]
                MicroExternalFluidAdapter.exchange(world,batch.getValue(k.host),k.index,demand[k] ?: 0)
                if (epoch != generation) return // endpoint changed the graph reentrantly
            }
            val before = nodes.values.sumOf { it.water }
            val result = current.step(step)
            stats.difference += nodes.values.sumOf { it.water } - before + result.loss - result.generated
            stats.generated += result.generated
            stats.pumped += result.pumped; stats.loss += result.loss; stats.recycled += result.recycled; stats.sprayed += result.sprayed
            active.removeAll(keys)
            for ((key,be) in batch) {
                var urgent = false; var running = false; var dirty = false
                be.grid.each { i,c ->
                    if (c.part == FLUID_PORT) {
                        val coord = MicroCoord(key,i)
                        if (c.creativeFeed) powered[coord] = c else powered.remove(coord)
                        MicroExternalFluidAdapter.pressure(be,i,c)
                    }
                    if (c.phaseChanged || c.urgentFlowChange) urgent = true
                    if (c.firstBucketDrain) {
                        world.playSound(null,be.blockPos,SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,.65f,1.15f)
                    }
                    if (c.path.isNotEmpty() && c.pathFluid == PlainWater && c.flow > 0) wetEntities(c)
                    if (c.water > 0 || c.selected != null || c.part == BRASS_PUMP && c.rate > 0 || c.phase != BucketPhase.FILL ||
                        c.speed != 0 || c.flow != 0 || c.urgentFlowChange) running = true
                    if (c.persistedChange) dirty = true
                }
                if (dirty) be.setChanged()
                val waiting = be.sync(world,urgent)
                if (running || urgent || result.deferred || waiting) active.add(key)
            }
            // Notify only after the complete ledger has committed; redstone callbacks may edit the grid.
            batch.values.forEach { if (!it.isRemoved) it.updateSignals(world) }
        }
    }
}
