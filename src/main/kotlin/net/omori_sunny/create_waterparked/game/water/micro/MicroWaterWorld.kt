package net.omori_sunny.create_waterparked.game.water.micro

import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.event.tick.LevelTickEvent
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.BubbleDrive
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.parkwork.SweeperJet
import net.omori_sunny.create_waterparked.content.parkwork.FixtureFlow
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform
import net.omori_sunny.create_waterparked.content.parkwork.SurfPad
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.ceil

/** All mutations are on the logical server thread. No references survive level or chunk unload. */
object MicroWaterWorld {
    private const val MAX_EXCHANGES = 42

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
        sim.hosts.remove(key); sim.probes.remove(key); sim.forget(key); sim.refresh.remove(key)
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

    private class Simulation(val world: ServerLevel) : MicroFallTracer.SheetProbe,
        MicroNetworkSolver.LiftSafety, MicroNetworkSolver.BubbleProbe {
        override fun reserveRise(pos: MicroCoord, cell: MicroCell): Boolean {
            val base = BlockPos.of(pos.host)
            if (!world.isLoaded(base)) return false
            val be = world.getBlockEntity(base) as? MicroWaterparkBlockEntity ?: return false
            if (be.isRemoved || be.grid[pos.index] !== cell) return false
            return be.bubble(pos.index).wet(world)
        }

        override fun raise(pos: MicroCoord, from: Int, to: Int) =
            LiftPlatform.raise(world,BlockPos.of(pos.host),0,pos.index,from,to)

        val stats = Stats()
        val hosts = LongOpenHashSet()
        private val powered = mutableMapOf<MicroCoord,MicroCell>()
        private val active = LongAVLTreeSet()
        // Queue external wakes separately from the running hosts. A wake before
        // the ledger commits is consumed by this batch. A redstone or capability
        // callback during commit must survive even if its host just went idle.
        private var wakes = LongOpenHashSet(2)
        val refresh = LongOpenHashSet()
        val probes = LongOpenHashSet()
        private var cursor: Long? = null
        private var selected = LongOpenHashSet()
        private var emptyBatch: Long2ObjectLinkedOpenHashMap<MicroWaterparkBlockEntity>? = null
        private var solver: MicroNetworkSolver? = null
        private var nodes = emptyMap<MicroCoord,MicroCell>()
        private var ports = emptyList<Map.Entry<MicroCoord,MicroCell>>()
        private val exchange = ArrayList<MicroCoord>()
        private var epoch = 0
        private val wet = mutableMapOf<Int,Long>()

        fun forget(key: Long) { active.remove(key); wakes.remove(key) }
        fun wake(key: Long) { if (key in hosts) wakes.add(key) }
        fun invalidate(pos: BlockPos) {
            // An edited pump or valve can be in a different host from its driven OUT.
            for ((coord,c) in powered.toMap()) if (pos.asLong() in c.feedHosts) {
                powered.remove(coord)
                c.creativeFeed = false
                loaded(world,BlockPos.of(coord.host))?.let { CreativePipePressure.unregister(it,c.face.direction) }
            }
            emptyBatch = null
            epoch++; solver = null; nodes = emptyMap(); ports = emptyList()
            fun queue(p: BlockPos) {
                val key = p.asLong()
                if (key in hosts) { refresh.add(key); wakes.add(key) }
            }
            queue(pos); for (d in Direction.entries) queue(pos.relative(d))
        }

        private val MicroCell.usesDrive get() = part == BRASS_PUMP || part == COPPER_VALVE || part.fixture?.redstone == true
        private fun MicroGrid.needsDrive(): Boolean {
            each { _,c -> if (c.usesDrive) return true }
            return false
        }

        private fun probe(be: MicroWaterparkBlockEntity) {
            var power = 0; var shaft = 0
            var needsSwitch = false
            var hasBubble = false
            var bubbleRpm = 0f
            be.grid.each { _,c ->
                if (c.part.fixture?.redstone == true) needsSwitch = true
                if (c.part == BUBBLE_LIFT) hasBubble = true
            }
            val usable = !needsSwitch || FixtureFlow.inputsLoaded(world,be.blockPos,1)
            for (d in Direction.entries) {
                val neighbour = be.blockPos.relative(d)
                if (!world.isLoaded(neighbour)) continue
                val state = world.getBlockState(neighbour)
                if (usable) power = maxOf(power,world.getSignal(neighbour,d))
                if (hasBubble && d.axis.isHorizontal) {
                    val rpm = BubbleDrive.input(world,neighbour,state,d)
                    if (abs(rpm) > abs(bubbleRpm)) bubbleRpm = rpm
                }
                val kinetic = state.block as? IRotate ?: continue
                if (!kinetic.hasShaftTowards(world,neighbour,state,d.opposite)) continue
                val rpm = (world.getBlockEntity(neighbour) as? KineticBlockEntity)?.speed ?: continue
                shaft = maxOf(shaft,ceil(abs(rpm.toDouble())/8).toInt().coerceAtMost(16))
            }
            var changed = false
            var boats: List<Entity>? = null
            be.grid.each { i,c ->
                if (c.usesDrive) {
                    if (c.part == MOORING_JET) be.existingMooring(i)?.trackDepartures(world)
                    val old = c.open
                    c.power = when {
                        !usable -> if (c.part.fixture?.redstone == true) -1 else c.power
                        c.part == MOORING_JET -> if (c.water == 0) 0 else
                            be.mooring(i).microDemand(world,c.face.direction,c.water,power)
                        power > 0 || c.raftGate == null || c.water == 0 -> power
                        c.raftGate.open(world.gameTime,c.face.ordinal) {
                            // One broad phase per host, even with a whole row of micro arches.
                            val nearby = boats ?: FixtureFlow.boats(world,AABB(be.blockPos).inflate(1.6))
                                .also { boats = it }
                            if (nearby.isEmpty()) false else {
                                val p = MicroCoord(be.blockPos.asLong(),i).center()
                                val lane = FixtureFlow.lane(p.x/3,(p.y-.5)/3,p.z/3,c.face.dx,c.face.dz,0)
                                nearby.any { it.boundingBox.intersects(lane) }
                            }
                        } -> 15
                        else -> 0
                    }
                    c.wave?.tick(world,be.blockPos,c.face.direction,i,c.water,c.power)
                    c.shaft = if (c.part == BUBBLE_LIFT) BubbleRise.microDrive(bubbleRpm) else shaft
                    if (old != c.open) changed = true
                }
            }
            if (changed) invalidate(be.blockPos)
        }

        // Keep insertion order through probing, external transfers and sync.
        // The iterator reuses its entry, so only pass the key and value to callers.
        private inline fun Long2ObjectLinkedOpenHashMap<MicroWaterparkBlockEntity>.forEachHost(
            action: (Long,MicroWaterparkBlockEntity) -> Unit
        ) {
            val entries = long2ObjectEntrySet().fastIterator()
            while (entries.hasNext()) {
                val entry = entries.next()
                action(entry.longKey,entry.value)
            }
        }

        /** Include dry intermediary hosts as a group, but never visit disconnected sleeping samples. */
        private fun batch(): Long2ObjectLinkedOpenHashMap<MicroWaterparkBlockEntity> {
            // A nested world callback must build a separate batch.
            val result = emptyBatch ?: Long2ObjectLinkedOpenHashMap<MicroWaterparkBlockEntity>(maxOf(2,selected.size))
            emptyBatch = null
            var count = 0
            val queue = LongArrayFIFOQueue()
            // Active hosts are already sorted. Wrap only after the preceding batch hit the cell limit.
            val start = cursor
            val seeds = if (start == null) active.iterator() else active.tailSet(start).iterator()
            val wrap = start?.let { active.headSet(it).iterator() }
            cursor = null
            while (!queue.isEmpty || seeds.hasNext() || wrap?.hasNext() == true) {
                val key = when {
                    !queue.isEmpty -> queue.dequeueLong()
                    seeds.hasNext() -> seeds.nextLong()
                    else -> checkNotNull(wrap).nextLong()
                }
                if (result.containsKey(key) || key !in hosts) continue
                val p = BlockPos.of(key)
                val be = loaded(world,p) ?: continue
                val size = be.grid.occupied.countOneBits()
                if (count+maxOf(size,1) > 4096) { cursor = key; break }
                count += maxOf(size,1); result.put(key,be)
                for (d in Direction.entries) {
                    val k = BlockPos.offset(key,d)
                    if (k in hosts && !result.containsKey(k)) queue.enqueue(k)
                }
            }
            return result
        }

        // A deferred sheet rechecks loading and state on the payment step.
        // Only air and selected micro hosts are clear without fluid/shape callbacks.
        private var probePos = BlockPos.ZERO
        private fun probePosition(host: Long) =
            if (probePos.asLong() == host) probePos else BlockPos.of(host).also { probePos = it }

        override fun clearHost(cell: MicroCoord): Boolean {
            val pos = probePosition(cell.host)
            if (pos.y < world.minBuildHeight || !world.isLoaded(pos)) return false
            val state = world.getBlockState(pos)
            return state.isAir || state.block is MicroWaterparkBlock && cell.host in selected
        }

        override fun clipColumn(a: MicroPoint,b: MicroPoint,cell: MicroCoord,lane: MicroFallTracer.Lane?): MicroPoint? {
            MicroFallTracer.clipAtFloor(a,b,world.minBuildHeight)?.let { return lane?.point(it) ?: it }
            val pos = probePosition(cell.host)
            if (!world.isLoaded(pos)) return null
            val state = world.getBlockState(pos)
            if (state.isAir) return b
            if (state.block is MicroWaterparkBlock) {
                if (cell.host !in selected) { wake(cell.host); return null }
                return b
            }
            val fluid = state.fluidState
            if (!fluid.isEmpty) {
                val height = fluid.getHeight(world,pos)
                if (lane == null && state === Blocks.WATER.defaultBlockState()) {
                    val surface = 3*(pos.y+height.toDouble())
                    if (b.y <= surface) return MicroFallTracer.stopAtWater(a,b,cell,surface)
                } else if (b.y/3 <= pos.y+height) return lane?.point(a) ?: a
            }
            val shape = state.getCollisionShape(world,pos)
            if (shape.isEmpty) return b
            val at = shape.clip(a.vec(lane),b.vec(lane),pos)?.location ?: return b
            return MicroPoint(at.x*3,at.y*3,at.z*3)
        }

        private fun MicroPoint.vec(lane: MicroFallTracer.Lane? = null) =
            Vec3((lane?.x(this) ?: x)/3,y/3,(lane?.z(this) ?: z)/3)
        private fun wetEntities(c: MicroCell) {
            val path = c.path
            if (path.size < 2) return
            // One entity query for the entire short spray. A horizontal nozzle may have
            // 66 segments, each of which would otherwise search the same chunk sections.
            val first = path.first()
            var x0 = first.x; var y0 = first.y; var z0 = first.z
            var x1 = x0; var y1 = y0; var z1 = z0
            for (i in 1 until path.size) {
                val p = path[i]
                x0 = minOf(x0,p.x); y0 = minOf(y0,p.y); z0 = minOf(z0,p.z)
                x1 = maxOf(x1,p.x); y1 = maxOf(y1,p.y); z1 = maxOf(z1,p.z)
            }
            val box = AABB(x0/3,y0/3,z0/3,x1/3,y1/3,z1/3).inflate(.08)
            val t = world.gameTime
            for (e in world.getEntities(null,box) { !it.isSpectator && it.isAlive }) {
                if (t-(wet[e.id] ?: -100L) < 10) continue
                val bounds = e.boundingBox.inflate(.05)
                var a = first.vec()
                for (i in 1 until path.size) {
                    val b = path[i].vec()
                    if (c.part == SPRAY_RING && b.y >= a.y) {
                        a = b
                        continue
                    }
                    if (bounds.contains(a) || bounds.clip(a,b).isPresent) {
                        wet[e.id] = t; e.clearFire()
                        break
                    }
                    a = b
                }
            }
        }

        fun tick(step: Long) {
            if (step%10L == 0L) {
                active.addAll(probes)
                wet.values.removeIf { world.gameTime-it >= 10 }
            }
            if (!wakes.isEmpty()) {
                active.addAll(wakes)
                // Drop oversized buffers after chunk loads. Keep enough for normal port traffic.
                if (wakes.size > MAX_EXCHANGES) wakes = LongOpenHashSet(2) else wakes.clear()
            }
            if (active.isEmpty()) return
            val version = epoch
            val batch = batch()
            try {
                runBatch(step,batch)
            } finally {
                // Keep only the empty table for an unchanged, still active graph.
                // Chunk unload and grid edits invalidate it even during a callback.
                if (version == epoch && !active.isEmpty()) {
                    batch.clear()
                    emptyBatch = batch
                }
            }
        }

        private fun runBatch(step: Long, batch: Long2ObjectLinkedOpenHashMap<MicroWaterparkBlockEntity>) {
            val keys = batch.keys
            batch.forEachHost { key,be ->
                if (key in refresh) {
                    var wants = false
                    be.grid.each { _,c -> if (c.usesDrive || c.part == FLUID_PORT) wants = true }
                    if (wants) probes.add(key) else probes.remove(key)
                }
                // Ports wake for fluid exchange even if there is no drive to probe.
                if (key in probes && be.grid.needsDrive()) probe(be)
            }
            batch.forEachHost { key,be -> if (refresh.remove(key)) be.refreshLinks() }
            if (solver == null || keys != selected) {
                selected = LongOpenHashSet(keys)
                nodes = buildMap {
                    batch.forEachHost { key,be -> be.grid.each { i,c -> put(MicroCoord(key,i),c) } }
                }
                ports = nodes.entries.filter { it.value.part == FLUID_PORT }
                solver = MicroNetworkSolver(nodes,probe = this)
            }
            val current = solver ?: return
            val generation = epoch
            // Without an external endpoint there can be no transfer before step() checks the routes.
            val demand = if (ports.isEmpty()) emptyMap() else current.intakeRequests(step)
            exchange.clear()
            for ((k,c) in ports) if (k.aligned(c.face) && (c.mode && c.water > 0 || k in demand)) exchange.add(k)
            for (i in 0 until minOf(MAX_EXCHANGES,exchange.size)) {
                val k = exchange[(step*MAX_EXCHANGES+i).mod(exchange.size)]
                MicroExternalFluidAdapter.exchange(world,batch.getValue(k.host),k.index,demand[k] ?: 0)
                if (epoch != generation) return // endpoint changed the graph reentrantly
            }
            val before = nodes.values.sumOf { it.water }
            val result = current.step(step)
            stats.difference += nodes.values.sumOf { it.water } - before + result.loss - result.generated
            stats.generated += result.generated
            stats.pumped += result.pumped; stats.loss += result.loss; stats.recycled += result.recycled; stats.sprayed += result.sprayed
            if (!wakes.isEmpty()) wakes.removeAll(keys)
            batch.forEachHost { key,be ->
                var urgent = false; var running = false; var dirty = false; var metersOnly = true
                be.grid.each { i,c ->
                    if (c.part == FLUID_PORT) {
                        val coord = MicroCoord(key,i)
                        if (c.creativeFeed) powered[coord] = c else powered.remove(coord)
                        MicroExternalFluidAdapter.pressure(be,i,c)
                    }
                    if (c.phaseChanged && c.part == LIFT_PLATFORM) be.deckMoved()
                    if (c.phaseChanged || c.urgentFlowChange) urgent = true
                    if (c.firstBucketDrain || (c.part.fixture?.manualRelease == true || c.part == ROCKING_TROUGH) && c.phase.startsDraining(
                            c.flow > 0,(c.phase.duration-c.remaining).toLong())) {
                        world.playSound(null,be.blockPos,SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,.65f,1.15f)
                    }
                    if (c.path.isNotEmpty() && c.pathFluid == PlainWater && c.flow > 0) {
                        if (c.part == PULSE_GEYSER && c.phase.startsDraining(true,(c.phase.duration-c.remaining).toLong())) {
                            val start = c.path.first()
                            FixtureFlow.pulse(world,start.vec(),(c.path.last().y-start.y)/3,0)
                        }
                        if (c.part == SURF_PAD && c.surfPress != null && c.phase.startsDraining(true,(c.phase.duration-c.remaining).toLong())) {
                            val foot = MicroCoord(key,i).center().move(MicroFace.U,.5).vec()
                            val from = c.path.first()
                            val end = c.path.last()
                            val reach = ((end.x-from.x)*c.face.dx+(end.z-from.z)*c.face.dz)/3
                            SurfPad.launch(world,c.surfPress,foot,c.face.direction,0,reach)
                            c.surfPress = null
                        }
                        if (c.part == WHIRLPOOL_JET) be.whirlpool(i).micro(world,c.path.last(),c.power > 0)
                        c.wave?.paid(world,be.blockPos,c.face.direction,c.flow)
                        if (c.sweep != null) c.sweep.micro(world,SweeperJet.world(c.control,c.face.ordinal),c.path,c.power>0)
                        else if (c.part == MOORING_JET) be.mooring(i).microPaid(world,c.path.last())
                        else if (c.part == BUBBLE_LIFT) {
                            val rpm = c.shaft/100f
                            val face = if (BubbleRise.reverse(rpm,c.power)) c.face.back else c.face
                            be.bubble(i).paid(world,face.direction,rpm)
                        } else if (c.part != WATER_CANNON) wetEntities(c)
                    }
                    if (c.water > 0 || c.selected != null || c.part == BRASS_PUMP && c.rate > 0 || c.phase != BucketPhase.FILL ||
                        c.speed != 0 || c.flow != 0 || c.urgentFlowChange || c.wave?.busy == true) running = true
                    if (c.persistedChange) dirty = true
                    if (!c.meterOnly) metersOnly = false
                }
                // Only a host made exclusively of steady creative pumps and
                // nozzles has no changed external output. Ports, signal sources
                // and mixed grids always retain the full neighbor notification.
                if (dirty) {
                    if (metersOnly && !be.isRemoved && be.level === world) world.blockEntityChanged(be.blockPos)
                    else be.setChanged()
                }
                val waiting = be.sync(world,urgent)
                if (running || urgent || result.deferred || waiting) active.add(key) else active.remove(key)
            }
            // Notify only after the complete ledger has committed; redstone callbacks may edit the grid.
            batch.values.forEach { if (!it.isRemoved) it.updateSignals(world) }
        }
    }
}
