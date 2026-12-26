package net.omori_sunny.create_waterparked.content.pump

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.foundation.utility.CreateLang
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.Connection
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure
import net.omori_sunny.create_waterparked.game.fluids.CreativePumpTransfer
import net.omori_sunny.create_waterparked.game.fluids.CreativePumpTransfer.DISPLAY_CAPACITY

internal fun creativePumpGoggles(tooltip: MutableList<Component>, selected: FluidStack, running: Boolean) {
    val fluid = LangBuilder(CreateWaterparked.ID).translate("gui.goggles.pump_fluid").style(ChatFormatting.GRAY).space()
    if (selected.isEmpty) fluid.translate("gui.goggles.pump_unset").style(ChatFormatting.DARK_GRAY)
    else fluid.add(CreateLang.fluidName(selected).style(ChatFormatting.AQUA))
    fluid.forGoggles(tooltip)
    val status = LangBuilder(CreateWaterparked.ID)
    if (running) status.translate("gui.goggles.pump_running").style(ChatFormatting.GREEN)
    else status.translate("port.idle").style(ChatFormatting.GRAY)
    status.forGoggles(tooltip, 1)
}

class CreativePumpBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(CreativePumpRegistry.blockEntity.get(),pos,state), IHaveGoggleInformation {
    private var selected = FluidStack.EMPTY
    private var preserved: CompoundTag? = null
    private var revision = 0L
    private var generation = 0L
    private var busy = false
    private var connected = false
    private var view: IFluidHandler? = null
    private var lastOutput = -100L
    var running = false
        private set
    val facing get() = blockState.getValue(CreativePumpBlock.FACING)
    fun sampleCopy() = selected.copy()

    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        if (preserved != null || isRemoved) return false
        creativePumpGoggles(tooltip, selected, running)
        return true
    }

    fun target() = object : CreativePumpInteraction.Target {
        private val version = generation
        override val pos = blockPos
        override fun stillValid() = preserved == null && !busy && !isRemoved && generation == version &&
            level?.getBlockEntity(pos) === this@CreativePumpBlockEntity
        override fun sampleCopy() = this@CreativePumpBlockEntity.sampleCopy()
        override fun select(copy: FluidStack) {
            if (!stillValid() || FluidStack.isSameFluidSameComponents(selected,copy)) return
            close()
            selected = if (copy.isEmpty) FluidStack.EMPTY else copy.copyWithAmount(1)
            changed()
        }
    }
    private fun close() {
        connected = false; generation++; view = null; running = false; lastOutput = -100L
        CreativePipePressure.unregister(this)
    }
    private fun attach() {
        if (level !is ServerLevel || isRemoved) return
        connected = true
        val version = generation
        if (!selected.isEmpty) CreativePipePressure.register(this,facing,selected) { connected && generation == version && !isRemoved }
    }
    private fun changed() {
        val world = level as? ServerLevel ?: return
        revision++; setChanged(); invalidateCapabilities(); attach()
        world.sendBlockUpdated(blockPos,blockState,blockState,Block.UPDATE_ALL)
        world.updateNeighborsAt(blockPos,blockState.block)
    }
    override fun setBlockState(state: BlockState) {
        val rotate = connected && state.hasProperty(CreativePumpBlock.FACING) && facing != state.getValue(CreativePumpBlock.FACING)
        if (rotate) close()
        super.setBlockState(state)
        if (rotate) changed()
    }
    override fun onLoad() { super.onLoad(); attach() }
    override fun setRemoved() { close(); super.setRemoved() }
    override fun onChunkUnloaded() { close(); super.onChunkUnloaded() }

    fun updateRunning(world: ServerLevel) {
        val active = world.gameTime-lastOutput < 8
        if (running == active) return
        running = active; world.chunkSource.blockChanged(blockPos)
    }
    fun pushDirect(world: ServerLevel, pos: BlockPos, side: Direction) {
        if (busy || !connected || selected.isEmpty) return
        val version = generation
        busy = true
        try {
            val block = world.getBlockState(pos)
            val be = world.getBlockEntity(pos)
            val target = world.getCapability(Capabilities.FluidHandler.BLOCK,pos,side) ?: return
            val n = CreativePumpTransfer.push(CreativePumpTransfer.RATE,{
                connected && version == generation && CreativePipePressure.loaded(world,pos) &&
                    world.getBlockState(pos) === block && world.getBlockEntity(pos) === be && !CreativePipePressure.isPipe(world,pos)
            }) { amount, execute ->
                target.fill(selected.copyWithAmount(amount),if (execute) FluidAction.EXECUTE else FluidAction.SIMULATE)
            }
            if (n > 0) lastOutput = world.gameTime
        } finally { busy = false }
    }
    fun output(side: Direction?): IFluidHandler? {
        if (isRemoved || (side != null && side != facing)) return null
        view?.let { return it }
        val version = generation
        val d = facing
        return object : IFluidHandler {
            private fun valid() = !busy && !isRemoved && generation == version && d == facing && level?.isLoaded(blockPos) == true
            override fun getTanks() = 1
            override fun getTankCapacity(tank: Int) = if (tank == 0 && valid()) DISPLAY_CAPACITY else 0
            override fun getFluidInTank(tank: Int) = if (tank == 0 && valid() && !selected.isEmpty)
                selected.copyWithAmount(DISPLAY_CAPACITY) else FluidStack.EMPTY
            override fun isFluidValid(tank: Int, stack: FluidStack) = false
            override fun fill(resource: FluidStack, action: FluidAction) = 0
            override fun drain(resource: FluidStack, action: FluidAction) =
                if (!resource.isEmpty && FluidStack.isSameFluidSameComponents(resource,selected)) drain(resource.amount,action) else FluidStack.EMPTY
            override fun drain(maxDrain: Int, action: FluidAction): FluidStack {
                if (maxDrain <= 0 || selected.isEmpty || !valid()) return FluidStack.EMPTY
                val world = level as? ServerLevel
                if (world == null && action.execute()) return FluidStack.EMPTY
                if (world != null && (!connected || !CreativePipePressure.mayDrain(world,this@CreativePumpBlockEntity,d))) return FluidStack.EMPTY
                if (action.execute()) lastOutput = world!!.gameTime
                return selected.copyWithAmount(minOf(DISPLAY_CAPACITY,maxDrain))
            }
        }.also { view = it }
    }
    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag,registries)
        preserved?.let { tag.merge(it); return }
        tag.putInt("PumpVersion",1); tag.putLong("Revision",revision)
        tag.put("Selected",selected.saveOptional(registries))
    }
    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag,registries)
        val reattach = connected
        close()
        revision = tag.getLong("Revision")
        val saved = tag.getCompound("Selected")
        val stack = runCatching { FluidStack.parseOptional(registries,saved) }.getOrDefault(FluidStack.EMPTY)
        preserved = if (tag.contains("PumpVersion") && tag.getInt("PumpVersion") != 1 ||
            !saved.isEmpty && stack.isEmpty || tag.contains("Selected") && !tag.contains("Selected",10)) tag.copy() else null
        if (preserved != null) { selected = FluidStack.EMPTY; return }
        selected = if (stack.isEmpty) FluidStack.EMPTY else stack.copyWithAmount(1)
        running = tag.getBoolean("Running")
        if (reattach) { invalidateCapabilities(); attach() }
    }
    override fun getUpdateTag(registries: HolderLookup.Provider) = CompoundTag().also {
        saveAdditional(it,registries); it.putBoolean("Running",running)
    }
    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun onDataPacket(connection: Connection, packet: ClientboundBlockEntityDataPacket, registries: HolderLookup.Provider) {
        if (packet.tag.getLong("Revision") >= revision) handleUpdateTag(packet.tag,registries)
    }
}
