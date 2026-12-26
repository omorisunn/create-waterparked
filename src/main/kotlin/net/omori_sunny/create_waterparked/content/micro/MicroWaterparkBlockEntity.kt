package net.omori_sunny.create_waterparked.content.micro

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.content.kinetics.base.IRotate
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.templates.FluidTank
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure
import net.omori_sunny.create_waterparked.game.water.micro.StackKey
import net.omori_sunny.create_waterparked.game.water.micro.stack
import net.minecraft.network.Connection
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.client.model.data.ModelData
import net.neoforged.neoforge.client.model.data.ModelProperty
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.Phase
import net.omori_sunny.create_waterparked.content.parkwork.bucketGoggles
import net.omori_sunny.create_waterparked.content.pump.creativePumpGoggles
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.network.MicroStatePayload
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import kotlin.math.abs
import kotlin.math.roundToInt

data class RenderSlot(val index: Int, val part: MicroPartDef, val face: MicroFace, val links: Int, val mode: Boolean)
data class RenderLayout(val slots: List<RenderSlot>)

internal sealed interface MicroGauge {
    data class Source(val selected: FluidKey?, val running: Boolean) : MicroGauge
    data class Tank(val fluid: FluidKey?, val amount: Int, val capacity: Int, val phase: Phase?, val rpm: Float?) : MicroGauge
}

/** The grid describes the part; only its latest client frame describes its contents and motion. */
internal fun microGoggles(grid: MicroGrid, frames: Array<MicroWaterparkBlockEntity.Frame?>, slot: Int?): MicroGauge? {
    if (slot == null) return null
    val part = grid[slot]?.part ?: return null
    val state = frames[slot]?.state ?: return null
    if (part == MicroPartDef.CREATIVE_PUMP) return MicroGauge.Source(state.selected, state.active)
    val phase = if (part == MicroPartDef.TIPPING_BUCKET) when (state.phase) {
        BucketPhase.FILL -> Phase.FILL
        BucketPhase.TIP -> Phase.TIP
        BucketPhase.DUMP -> Phase.DUMP
        BucketPhase.RETURN -> Phase.RETURN
    } else null
    // 1 RPM = 360,000 millidegrees / 1,200 ticks.
    val rpm = if (part == MicroPartDef.SPLASH_WHEEL) state.speed / 300f else null
    return MicroGauge.Tank(state.content, state.water, part.capacity, phase, rpm)
}

/** A chunk tag can reach just one observer between deltas. Invalidate only slots it saw change. */
internal fun Array<Visual?>.observeMicroTag(slot: Int, state: Visual) {
    if (this[slot] != state) this[slot] = null
}

class MicroWaterparkBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(MicroRegistry.blockEntity.get(),pos,state), IHaveGoggleInformation {
    var grid = MicroGrid()
        private set
    var revision = 0
        private set
    private var preserved: CompoundTag? = null
    val readOnly get() = preserved != null
    var connections = IntArray(27)
        private set
    private var shapeMask = -1
    private var shape = Shapes.empty()
    private val sent = arrayOfNulls<Visual>(27)
    private var lastTime = Long.MIN_VALUE
    private var lastSent = -100L
    private var lastSignal = 0
    private var lastAnalog = 0
    private var pending: MicroStatePayload? = null
    val frames = arrayOfNulls<Frame>(27)
    data class Frame(val state: Visual, val time: Long, val angle: Double, val valve: Double) {
        fun angleAt(t: Double) = (angle+(t-time)*(if (state.active) 12.0 else if (state.selected != null) 2.0 else state.speed/1000.0))%360
        fun valveAt(t: Double) = valve + ((if (state.open) 0.0 else 90.0)-valve)*((t-time)/4).coerceIn(0.0,1.0)
    }

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        when (val gauge = microGoggles(grid, frames, goggleSlot(this))) {
            null -> return false
            is MicroGauge.Source -> creativePumpGoggles(tooltip, gauge.selected.stack(1), gauge.running)
            is MicroGauge.Tank -> {
                val tank = FluidTank(gauge.capacity).apply { fluid = gauge.fluid.stack(gauge.amount) }
                containedFluidTooltip(tooltip, isPlayerSneaking, tank)
                gauge.phase?.let { bucketGoggles(gauge.amount, gauge.capacity, it).forGoggles(tooltip) }
                gauge.rpm?.let { IRotate.SpeedLevel.getFormattedSpeedText(it, false).forGoggles(tooltip) }
            }
        }
        return true
    }

    fun signal(): Int {
        var s = 0
        grid.each { _, c -> s = maxOf(s,(abs(c.speed)*15/36000.0).roundToInt()) }
        return s
    }
    fun analog(): Int {
        var s = 0
        grid.each { _, c -> if (c.part == MicroPartDef.TIPPING_BUCKET) s = maxOf(s,15*c.water/c.part.capacity) }
        return s
    }
    fun shape(): net.minecraft.world.phys.shapes.VoxelShape {
        if (readOnly) return Shapes.block()
        if (shapeMask != grid.occupied) {
            shape = MicroVoxelShapes.union(grid.occupied); shapeMask = grid.occupied
        }
        return shape
    }
    fun install(parts: Map<Int,Int>): Boolean {
        if (readOnly || parts.isEmpty() || level !is ServerLevel || isRemoved ||
            parts.any { (i,w) -> i !in 0..26 || grid[i] != null || MicroPartDef.fromWord(w) == null }) return false
        parts.forEach { (i,w) -> grid.put(i,w) }
        structureChanged()
        return true
    }
    fun clearSilently() {
        if (readOnly) return
        CreativePipePressure.unregister(this)
        grid = MicroGrid(); revision++; invalidateCapabilities(); setChanged()
        (level as? ServerLevel)?.let { MicroWaterWorld.changed(it,blockPos) }
    }
    fun structureChanged() {
        val server = level as? ServerLevel ?: return
        server.setBlock(blockPos,blockState.cycle(MicroWaterparkBlock.REVISION),Block.UPDATE_ALL)
        publishStructureChange()
    }
    /** Placement already toggled the state to capture the pre-edit grid in NeoForge's snapshot. */
    internal fun publishStructureChange() {
        val server = level as? ServerLevel ?: return
        CreativePipePressure.unregister(this)
        revision++; sent.fill(null); invalidateCapabilities(); setChanged()
        MicroWaterWorld.changed(server,blockPos)
        server.chunkSource.blockChanged(blockPos)
        updateSignals(server)
    }
    fun refreshLinks() {
        val world = level as? ServerLevel ?: return
        val links = IntArray(27)
        grid.each { i,c ->
            val here = MicroCoord(blockPos.asLong(),i)
            links[i] = c.connectionMask(here) { next ->
                val other = if (next.host == here.host) this else MicroWaterWorld.loaded(world,BlockPos.of(next.host))
                other?.grid?.get(next.index)
            }
        }
        if (!connections.contentEquals(links)) {
            connections = links
            world.chunkSource.blockChanged(blockPos)
        }
    }
    fun updateSignals(world: ServerLevel) {
        val s = signal(); val a = analog()
        if (lastSignal != s) { lastSignal = s; world.updateNeighborsAt(blockPos,blockState.block) }
        if (lastAnalog != a) { lastAnalog = a; world.updateNeighbourForOutputSignal(blockPos,blockState.block) }
    }
    override fun onLoad() {
        super.onLoad()
        (level as? ServerLevel)?.let { MicroWaterWorld.add(it,blockPos) }
    }
    override fun setRemoved() {
        CreativePipePressure.unregister(this)
        (level as? ServerLevel)?.let { MicroWaterWorld.remove(it,blockPos) }
        super.setRemoved()
    }
    override fun onChunkUnloaded() {
        CreativePipePressure.unregister(this)
        (level as? ServerLevel)?.let { MicroWaterWorld.remove(it,blockPos) }
        super.onChunkUnloaded()
    }
    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag,registries)
        preserved?.let { tag.merge(it); return }
        tag.putInt("MicroVersion",2); tag.putInt("Revision",revision); tag.putInt("Occupied",grid.occupied)
        tag.put("Selected",samples(registries) { it.selected })
        tag.put("Contents",samples(registries) { it.content })
        tag.putIntArray("Parts",grid.parts()); tag.putIntArray("Water",grid.water()); tag.putIntArray("Aux",grid.aux())
        val counters = LongArray(3*grid.occupied.countOneBits())
        var n = 0
        grid.each { _,c -> counters[n++] = c.throughput; counters[n++] = c.spilled; counters[n++] = c.splashedIn }
        tag.putLongArray("Meters",counters)
    }
    private fun samples(registries: HolderLookup.Provider, read: (MicroCell) -> FluidKey?) = ListTag().also { list ->
        grid.each { i,c ->
            val key = read(c) ?: return@each
            list.add(CompoundTag().apply { putInt("Slot",i); put("Stack",key.stack(1).saveOptional(registries)) })
        }
    }
    private fun readSamples(tag: CompoundTag, name: String, grid: MicroGrid, registries: HolderLookup.Provider): Boolean {
        val list = tag.get(name) as? ListTag ?: return false
        if (list.size > 27) return false
        var mask = 0
        for (entry in list) {
            if (entry !is CompoundTag || !entry.contains("Slot",3)) return false
            val i = entry.getInt("Slot")
            val c = grid[i] ?: return false
            if (mask and (1 shl i) != 0) return false
            mask = mask or (1 shl i)
            val sample = runCatching { FluidStack.parseOptional(registries,entry.getCompound("Stack")) }.getOrNull() ?: return false
            if (sample.amount != 1 || registries is net.minecraft.core.RegistryAccess &&
                !MicroStatePayload.acceptsSample(registries,sample)) return false
            val key = StackKey.of(sample) ?: return false
            when (name) {
                "Selected" -> if (c.part == MicroPartDef.CREATIVE_PUMP) c.selected = key else return false
                "Contents" -> if (c.water > 0) c.content = key else return false
                "Paths" -> c.pathFluid = key
            }
        }
        if (name == "Contents") grid.each { i,c -> if (c.water > 0 && mask and (1 shl i) == 0) return false }
        return true
    }
    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag,registries)
        CreativePipePressure.unregister(this)
        val version = tag.getInt("MicroVersion")
        val loaded = if (version in 1..2 && tag.contains("Occupied",3) &&
            tag.contains("Parts",11) && tag.contains("Water",11) && tag.contains("Aux",11))
            MicroGrid.restore(tag.getInt("Occupied"),tag.getIntArray("Parts"),tag.getIntArray("Water"),tag.getIntArray("Aux"))?.takeIf {
                if (version == 1) it.parts().none { word -> MicroPartDef.fromWord(word) == MicroPartDef.CREATIVE_PUMP }
                else readSamples(tag,"Selected",it,registries) && readSamples(tag,"Contents",it,registries)
            } else null
        if (loaded == null && preserved == null) CreateWaterparked.LOGGER.warn("Preserving unknown micro waterpark at {}",blockPos)
        preserved = if (loaded == null) tag.copy() else null
        grid = loaded ?: MicroGrid(); revision = tag.getInt("Revision"); shapeMask = -1
        val counters = tag.getLongArray("Meters")
        var n = 0
        if (counters.size == 3*grid.occupied.countOneBits()) grid.each { _,c ->
            c.throughput = counters[n++]; c.spilled = counters[n++]; c.splashedIn = counters[n++]
        }
        (level as? ServerLevel)?.let { MicroWaterWorld.changed(it,blockPos) }
    }

    private fun visual(c: MicroCell, time: Long) = Visual(c.water,c.flowMask,c.speed,c.phase,
        if (c.phase == BucketPhase.FILL) 0 else time - c.phase.duration + c.remaining,
        c.part == MicroPartDef.BRASS_PUMP && c.rate > 0 || c.selected != null && c.flow > 0,c.open,
        c.path.map { MicroPoint(it.x-3*blockPos.x,it.y-3*blockPos.y,it.z-3*blockPos.z) },
        c.selected,c.content,c.pathFluid,c.flow > 0)

    override fun getUpdateTag(registries: HolderLookup.Provider) = CompoundTag().also { tag ->
        saveAdditional(tag,registries)
        if (!readOnly) {
            val t = level?.gameTime ?: 0
            tag.putLong("Clock",t); tag.putIntArray("Links",connections)
            tag.put("Paths",samples(registries) { it.pathFluid })
            grid.each { i,c ->
                val state = visual(c,t)
                tag.putIntArray("V$i",state.packed())
                if (level is ServerLevel) sent.observeMicroTag(i,state)
            }
        }
    }
    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun onDataPacket(connection: Connection, packet: ClientboundBlockEntityDataPacket, registries: HolderLookup.Provider) =
        handleUpdateTag(packet.tag,registries)
    override fun handleUpdateTag(tag: CompoundTag, registries: HolderLookup.Provider) {
        if (tag.getInt("Revision") < revision || tag.getInt("Revision") == revision && tag.getLong("Clock") < lastTime) return
        val old = grid
        loadAdditional(tag,registries)
        val legacy = tag.getInt("MicroVersion") == 1
        if (!legacy && !readOnly) readSamples(tag,"Paths",grid,registries)
        connections = tag.getIntArray("Links").copyOf(27)
        lastTime = tag.getLong("Clock")
        for (i in frames.indices) {
            if (grid[i] == null || old[i]?.part != grid[i]?.part) frames[i] = null
            val c = grid[i] ?: continue
            if (tag.contains("V$i",11)) {
                val v = Visual.unpack(tag.getIntArray("V$i"))
                apply(i,v.copy(selected=c.selected,content=c.content,
                    pathFluid=if (legacy && v.path.isNotEmpty()) PlainWater else c.pathFluid),lastTime)
            }
        }
        requestModelDataUpdate()
        level?.sendBlockUpdated(blockPos,blockState,blockState,Block.UPDATE_CLIENTS)
        pending?.takeIf { it.revision <= revision }?.let { pending = null; receive(it) }
    }
    private fun apply(i: Int, v: Visual, time: Long) {
        val old = frames[i]
        frames[i] = Frame(v,time,old?.angleAt(time.toDouble()) ?: 0.0,
            old?.valveAt(time.toDouble()) ?: if (v.open) 0.0 else 90.0)
    }
    fun receive(delta: MicroStatePayload) {
        if (delta.revision > revision) {
            val prior = pending
            if (prior == null || delta.revision > prior.revision || delta.revision == prior.revision && delta.time >= prior.time)
                pending = delta
            return
        }
        if (delta.revision != revision || delta.time < lastTime || delta.mask and grid.occupied != delta.mask) return
        var k = 0
        grid.each { i,c -> if (delta.mask and (1 shl i) != 0) {
            val v = delta.states[k++]
            if (v.water > c.part.capacity || (v.selected != null && c.part != MicroPartDef.CREATIVE_PUMP)) return
        } }
        lastTime = delta.time; k = 0
        grid.each { i,_ -> if (delta.mask and (1 shl i) != 0) apply(i,delta.states[k++],delta.time) }
    }
    /** True keeps this host awake until the last (possibly all-zero) delta is sent. */
    fun sync(world: ServerLevel, urgent: Boolean): Boolean {
        val time = world.gameTime
        if (!urgent && time-lastSent < 4) return true
        val states = mutableListOf<Visual>()
        var mask = 0
        grid.each { i,c ->
            val v = visual(c,time)
            if (v != sent[i] || (time % 40L == 0L && (c.flow != 0 || c.speed != 0 || v.active))) {
                mask = mask or (1 shl i); states += v; sent[i] = v
            }
        }
        if (mask == 0) return false
        lastSent = time
        PacketDistributor.sendToPlayersTrackingChunk(world,ChunkPos(blockPos),MicroStatePayload(blockPos,revision,time,mask,states))
        return false
    }
    override fun getModelData(): ModelData = ModelData.of(LAYOUT,RenderLayout(buildList {
        grid.each { i,c -> add(RenderSlot(i,c.part,c.face,connections[i],c.mode)) }
    }))
    companion object {
        val LAYOUT = ModelProperty<RenderLayout>()
        internal var goggleSlot: (MicroWaterparkBlockEntity) -> Int? = { null }
    }
}
