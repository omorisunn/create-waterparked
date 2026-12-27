package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity
import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.content.contraptions.StructureTransform
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity
import com.simibubi.create.content.kinetics.base.IRotate
import com.simibubi.create.foundation.blockEntity.SyncedBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.client.model.data.ModelData
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import net.omori_sunny.create_waterparked.network.ParkworkPayloads
import kotlin.math.abs
import kotlin.math.roundToInt

interface WorkHost { val work: ParkworkMachine }

class ParkworkBlockEntity(pos: BlockPos, state: BlockState) :
    SyncedBlockEntity(ParkworkRegistry.machine.get(),pos,state), WorkHost, TransformableBlockEntity, IHaveGoggleInformation {
    override val work = ParkworkMachine(this)
    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        if (work.spill != null && work.spill.root() == null) return false
        if (!containedFluidTooltip(tooltip, isPlayerSneaking, work)) return false
        if (work.spec.kind == TIPPING_BUCKET) with(work.cycle) {
            bucketGoggles(water, capacity, phase).forGoggles(tooltip)
        }
        return true
    }
    override fun transform(be: BlockEntity,transform: StructureTransform) { work.spill?.transform(transform) }
    override fun onChunkUnloaded() {
        val world=level as? ServerLevel
        val root=work.spill
        if (world!=null && root!=null && !root.readOnly) SpillwayRows.detach(world,root)
        super.onChunkUnloaded()
    }
    override fun getModelData() = work.spill?.model() ?: ModelData.EMPTY
    override fun writeClient(tag: CompoundTag, registries: HolderLookup.Provider) = super.writeClient(tag,registries).also {
        work.spill?.writeVisual(it)
        work.observeClientTag()
    }
    override fun readClient(tag: CompoundTag, registries: HolderLookup.Provider) { super.readClient(tag,registries); work.spill?.readVisual(tag) }
    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag,registries); work.save(tag)
    }
    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag,registries); work.load(tag)
    }
}

/** Only wheels join Create's kinetic graph. Other fixtures are ordinary non-kinetic tanks. */
class WheelEntity(pos: BlockPos, state: BlockState) :
    GeneratingKineticBlockEntity(ParkworkRegistry.wheel.get(),pos,state), WorkHost {
    override val work = ParkworkMachine(this)
    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        super.addToGoggleTooltip(tooltip, isPlayerSneaking)
        IRotate.SpeedLevel.getFormattedSpeedText(getSpeed(), isOverStressed).forGoggles(tooltip)
        containedFluidTooltip(tooltip, isPlayerSneaking, work)
        return true
    }
    override fun getGeneratedSpeed() = work.cycle.rpm.toFloat()
    override fun calculateAddedStressCapacity(): Float {
        lastCapacityProvided = 4f*work.spec.size.span
        return lastCapacityProvided
    }
    override fun write(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        super.write(tag,registries,clientPacket); work.save(tag)
        if (clientPacket) work.observeClientTag()
    }
    override fun read(tag: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        super.read(tag,registries,clientPacket); work.load(tag)
    }
}

// A new observer may see a transient volume between broadcasts. It must receive the next settled value
// even if that value equals the previous broadcast. An empty baseline means observers may disagree.
internal fun WorkCycle.afterClientTag(last: IntArray) = if (last.isNotEmpty() && last[0] != water) IntArray(0) else last
internal fun WorkCycle.spillwaySyncDue(time: Long, last: IntArray) =
    (water == 0 || time % 4L == 0L) && (last.isEmpty() || last[0] != water)

class ParkworkMachine(private val be: BlockEntity) : IFluidHandler {
    private val block = be.blockState.block as ParkworkBlock
    val spec = block.spec
    val cycle = WorkCycle(spec).also { it.layout=it.layout?.oriented(facing.turn) }
    internal val spill = if (spec.expandable) SpillwayData(be as ParkworkBlockEntity) else null
    val port = if (spec.kind == SHOWERHEAD) Direction.UP else Direction.DOWN
    private val pos = be.blockPos
    private val outlet = spec.kind == RETURN_DRAIN
    private val canCatch = outlet || spec.flume || spec.kind == TIPPING_BUCKET || spec.isWheel || spec.kind == FLUME_SPILLWAY
    internal val facing get() = be.blockState.getValue(HORIZONTAL_FACING)
    internal fun open(side: Direction?) = side == null || side == Direction.DOWN ||
        (side.axis.isHorizontal && !be.blockState.getValue(FlumeBlock.caps.getValue(side)))
    private var flowing = false
    var ends = IntArray(0); private set
    internal fun resetJetPaths() {
        // A wrench update may reach tracking players before the next discharge.
        ends = IntArray(0)
        sent = IntArray(0)
    }
    var clock = 0L; private set
    private var angle = 0.0
    private var displayRpm = 0f
    private var lastSignal = 0
    private var lastAnalog = 0
    private var sent = if (spec.spillway) IntArray(5) else IntArray(0)
    private var dirty = true
    private var transferring = false
    private val speed get() = if (be is WheelEntity) be.speed else 0f
    val signal get() = when (spec.kind) {
        SPLASH_WHEEL -> (abs(speed)*15/(8+8*spec.size.span)).roundToInt().coerceIn(0,15)
        RETURN_DRAIN -> if (cycle.water == cycle.capacity) 15 else 0
        else -> if (flowing) 15 else 0
    }
    val analog get() = if (spec.isWheel) signal else if (cycle.water == 0) 0 else 1+cycle.water*14/cycle.capacity
    private fun valid() = !transferring && !be.isRemoved && be.level?.isLoaded(pos) == true && (spill==null || spill.root()===spill)
    private fun water(stack: FluidStack) = !stack.isEmpty && stack.fluid === Fluids.WATER && stack.isComponentsPatchEmpty
    private fun stack(n: Int) = if (n>0) FluidStack(Fluids.WATER,n) else FluidStack.EMPTY
    internal fun changed() {
        dirty = true
        be.setChanged()
        // A pipe or a spillway can deliver after this block entity has already ticked.
        if (spec.flume) (be.level as? ServerLevel)?.let { FlumeNetwork.submit(it,pos) }
    }
    override fun getTanks() = 1
    override fun getTankCapacity(tank: Int) = if (tank == 0 && valid()) cycle.capacity else 0
    override fun getFluidInTank(tank: Int) = stack(if (tank == 0 && valid()) cycle.water else 0)
    override fun isFluidValid(tank: Int, stack: FluidStack) = tank == 0 && !outlet && valid() && water(stack)
    override fun fill(resource: FluidStack, action: FluidAction): Int {
        if (!isFluidValid(0,resource) || action.execute() && be.level !is ServerLevel) return 0
        return cycle.fill(resource.amount,action.execute()).also { if (it>0 && action.execute()) changed() }
    }
    override fun drain(resource: FluidStack, action: FluidAction) =
        if (water(resource)) drain(resource.amount,action) else FluidStack.EMPTY
    override fun drain(maxDrain: Int, action: FluidAction): FluidStack {
        if ((!outlet && !spec.flume) || !valid() || action.execute() && be.level !is ServerLevel) return FluidStack.EMPTY
        return stack(cycle.take(maxDrain,action.execute()).also { if (it>0 && action.execute()) changed() })
    }
    fun collectFall(amount: Int): Int {
        if (!canCatch || !valid() || be.level !is ServerLevel) return 0
        return cycle.fill(amount,true).also { if (it>0) changed() }
    }

    /** Only a directly mounted passive Create tank needs active exchange. Pumps drive all pipe transfers. */
    private fun exchangeTank(world: ServerLevel) {
        val amount = minOf(250*spec.size.span,if (outlet) cycle.water else cycle.fill(cycle.capacity,false))
        if (amount == 0) return
        val p = pos.relative(port)
        if (!world.isLoaded(p) || world.getBlockEntity(p) !is FluidTankBlockEntity) return
        val handler = world.getCapability(Capabilities.FluidHandler.BLOCK,p,port.opposite) ?: return
        transferring = true
        try {
            val moved = if (outlet) {
                val n = handler.fill(stack(amount),FluidAction.SIMULATE).coerceIn(0,amount)
                if (n == 0 || be.isRemoved) return
                cycle.take(handler.fill(stack(n),FluidAction.EXECUTE).coerceIn(0,n),true)
            } else {
                val sample = handler.drain(stack(amount),FluidAction.SIMULATE)
                if (!water(sample) || be.isRemoved) return
                val result = handler.drain(stack(minOf(amount,sample.amount)),FluidAction.EXECUTE)
                if (!water(result)) return
                cycle.fill(result.amount.coerceIn(0,amount),true)
            }
            if (moved>0) changed()
        } finally { transferring = false }
    }

    fun tick(world: ServerLevel) {
        val now = world.gameTime
        if (spill != null) {
            val refresh=spill.checkStructure || spill.resuming || spill.shell==null || (now+pos.asLong())%40L==0L
            if (spill.readOnly || !SpillwayTransaction.validate(world,spill)) return
            if (spec.spillway) {
                if ((now+pos.asLong())%4L == 0L) exchangeTank(world)
                if (!be.isRemoved) SpillwayRows.submit(world,pos)
                return
            }
            if (refresh) spill.refreshBasin(world)
        }
        if (spill==null && spec.size != WorkSize.MEDIUM && (now+pos.asLong())%100L == 0L && !block.intact(world,pos)) {
            world.destroyBlock(pos,true); return
        }
        if ((now+pos.asLong())%4L == 0L) exchangeTank(world)
        if (spec.flume) {
            if (!be.isRemoved && (dirty || now%4L == 0L)) FlumeNetwork.submit(world,pos)
            return
        }
        if (!dirty && !flowing && cycle.phase == Phase.FILL && cycle.rpm == 0 &&
            (cycle.water == 0 || outlet || spec.kind == TIPPING_BUCKET && !cycle.readyToTip) && signal == lastSignal) return
        val phase = cycle.phase
        val rpm = cycle.rpm
        val wasFlowing = flowing
        val amount = cycle.tick()
        if (be is WheelEntity && rpm != cycle.rpm) {
            be.updateGeneratedRotation()
            if (be.isRemoved) return
        }
        val previousEnds = ends
        flowing = amount>0
        if (flowing) ends = ParkworkFlow.discharge(world,pos,be.blockState,spec,amount)
        else if (wasFlowing) ends = IntArray(0)
        if (spec.kind == TIPPING_BUCKET && !wasFlowing && flowing)
            world.playSound(null,pos,SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,.5f+.2f*spec.size.span,1f-.1f*spec.size.span)
        if (wasFlowing != flowing || flowing || cycle.phase != Phase.FILL || phase != cycle.phase || rpm != cycle.rpm) changed()
        notifySignals(world)
        val jetChanged = spec.kind == FOUNTAIN_NOZZLE && !ends.contentEquals(previousEnds)
        if (jetChanged || flowing != wasFlowing || phase != cycle.phase || dirty && now%4L == 0L) {
            sendSnapshot(world)
        }
    }
    private fun sendSnapshot(world: ServerLevel) {
        val values = snapshot()
        if (!sent.contentEquals(values)) {
            PacketDistributor.sendToPlayersTrackingChunk(world,ChunkPos(pos),ParkworkPayloads(pos,world.gameTime,values))
            sent = values
        }
        dirty = false
    }
    internal fun observeClientTag() {
        if (be.level !is ServerLevel) return
        sent = cycle.afterClientTag(sent)
        if (sent.isEmpty()) dirty = true
    }
    internal fun syncSpillway(world: ServerLevel) {
        if (!be.isRemoved && cycle.spillwaySyncDue(world.gameTime, sent)) sendSnapshot(world)
    }
    internal fun transferTo(other: ParkworkMachine, limit: Int) {
        if (other === this || !valid() || limit <= 0) return
        val moved = other.collectFall(minOf(cycle.water,limit))
        if (moved > 0) { cycle.take(moved,true); changed() }
    }
    internal fun syncFlume(world: ServerLevel) {
        if (be.isRemoved || !dirty) return
        notifySignals(world)
        // Physics uses this same volume on the prediction and authority sides, including the last mB.
        if (!be.isRemoved) sendSnapshot(world)
    }
    internal fun settle(world: ServerLevel, active: Boolean) {
        if (flowing != active || active) changed()
        flowing=active
        notifySignals(world)
    }
    private fun notifySignals(world: ServerLevel) {
        val power = signal; val comparator = analog
        if (power != lastSignal || comparator != lastAnalog) {
            val updatePower = power != lastSignal
            val updateAnalog = comparator != lastAnalog
            lastSignal = power; lastAnalog = comparator
            fun notifyAt(p: BlockPos) {
                val source = world.getBlockState(p).block
                if (updatePower) world.updateNeighborsAt(p,source)
                if (updateAnalog) world.updateNeighbourForOutputSignal(p,source)
            }
            notifyAt(pos)
            // A comparator cannot occupy a reserved cell. Side proxies read the centre, never a second tank.
            if (spill != null) for (tile in spill.layout.tiles) {
                val p=pos.local(tile.i,tile.j,spill.face)
                if (p!=pos && world.isLoaded(p)) notifyAt(p)
            } else if (spec.size != WorkSize.MEDIUM) for (dir in Direction.Plane.HORIZONTAL) {
                val p = pos.relative(dir)
                if (world.isLoaded(p)) notifyAt(p)
            }
        }
    }
    private fun snapshot() = intArrayOf(cycle.water,cycle.phase.ordinal,cycle.elapsed,cycle.rpm,(speed*64).roundToInt()) + ends
    fun save(tag: CompoundTag) {
        spill?.save(tag)
        tag.putIntArray("Parkwork",snapshot()); tag.putLong("ParkClock",be.level?.gameTime ?: 0L)
    }
    private fun unpackEnds(data: IntArray): IntArray {
        if (spec.spillway || data.size != 5+spec.jets.size) return IntArray(0)
        // Keep the wider arc range on receipt: the new cutoff can precede its blockstate packet.
        // Each renderer clamps it to the currently selected jet before sampling.
        return IntArray(spec.jets.size) { i ->
            val limit = (spec.jets[i].end*ParkworkFlow.STEPS).roundToInt()
            data[i+5].coerceIn(-limit,limit)
        }
    }
    fun load(tag: CompoundTag) {
        spill?.load(tag)
        val data = tag.getIntArray("Parkwork")
        if (data.size < 5) return
        if (be.level?.isClientSide == true) receive(tag.getLong("ParkClock"),data)
        else {
            cycle.restore(data[0],data[1],data[2],data[3]); dirty = true
            if (spec.spillway) sent = data // The initial chunk tag already carries this root's volume.
            // A chunk's initial update tag can be decoded before setLevel().
            clock = tag.getLong("ParkClock"); displayRpm = (data[4]/64f).coerceIn(-256f,256f)
            ends = unpackEnds(data)
            flowing = ends.isNotEmpty()
        }
    }
    fun receive(time: Long, data: IntArray) {
        if (time < clock || data.size != 5 && data.size != 5+spec.jets.size) return
        angle = angleAt(time.toDouble()); clock = time
        cycle.restore(data[0],data[1],data[2],data[3]); displayRpm = (data[4]/64f).coerceIn(-256f,256f)
        ends = unpackEnds(data); flowing = ends.isNotEmpty()
    }
    fun angleAt(t: Double) = (angle-(t-clock)*.3*displayRpm)%360
}
