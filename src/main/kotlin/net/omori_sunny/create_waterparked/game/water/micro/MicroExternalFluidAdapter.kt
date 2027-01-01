package net.omori_sunny.create_waterparked.game.water.micro

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.game.fluids.CreativePipePressure
import net.omori_sunny.create_waterparked.game.fluids.CreativePumpTransfer
import net.omori_sunny.create_waterparked.content.pump.CreativePumpBlockEntity
import net.omori_sunny.create_waterparked.network.MicroStatePayload

/** A component-aware, immutable key. Never expose the stored stack to a capability. */
class StackKey private constructor(private val sample: FluidStack): FluidKey {
    override fun equals(other: Any?) = other is StackKey && FluidStack.isSameFluidSameComponents(sample,other.sample)
    override fun hashCode() = FluidStack.hashFluidAndComponents(sample)
    fun copy(n: Int) = sample.copyWithAmount(n)
    companion object {
        private fun plain(s: FluidStack) = s.fluid === Fluids.WATER && s.isComponentsPatchEmpty

        /** Compare an offered stack without copying its components or retaining a capability-owned stack. */
        internal fun matches(key: FluidKey?, s: FluidStack): Boolean = when {
            s.isEmpty -> false
            plain(s) -> key === PlainWater
            else -> key is StackKey && FluidStack.isSameFluidSameComponents(key.sample,s)
        }

        fun of(s: FluidStack): FluidKey? = when {
            s.isEmpty -> null
            plain(s) -> PlainWater
            else -> StackKey(s.copyWithAmount(1))
        }
    }
}

fun FluidKey?.stack(n: Int): FluidStack = when {
    n <= 0 -> FluidStack.EMPTY
    this === PlainWater -> FluidStack(Fluids.WATER,n)
    this is StackKey -> copy(n)
    else -> FluidStack.EMPTY
}

object MicroExternalFluidAdapter {
    enum class SourceMode { CAPABILITY_ONLY, RENEWABLE, ALLOW_BUCKET_PICKUP }
    fun pressure(be: MicroWaterparkBlockEntity, i: Int, cell: MicroCell) {
        if (!cell.mode || cell.face.centerIndex != i) return
        val side = cell.face.direction
        val key = cell.content
        if (!cell.creativeFeed || key == null || cell.water == 0) {
            CreativePipePressure.unregister(be,side); return
        }
        val rev = be.revision
        CreativePipePressure.register(be,side,key.stack(1)) {
            !be.isRemoved && be.revision == rev && be.grid[i] === cell && cell.creativeFeed && cell.mode &&
                cell.face.direction == side && cell.content == key && cell.water > 0
        }
    }

    fun port(be: MicroWaterparkBlockEntity, side: Direction?): IFluidHandler? {
        if (side == null || be.isRemoved || be.readOnly) return null
        val cell = be.grid[side.micro.centerIndex] ?: return null
        if (cell.part != MicroPartDef.FLUID_PORT || cell.face.direction != side) return null
        val version = be.revision
        return object : IFluidHandler {
            private fun valid() = !be.isRemoved && be.revision == version && be.grid[side.micro.centerIndex] === cell &&
                !cell.portBusy && be.level?.isLoaded(be.blockPos) == true
            override fun getTanks() = 1
            override fun getTankCapacity(tank: Int) = if (tank == 0 && valid()) 1000 else 0
            override fun getFluidInTank(tank: Int) = cell.content.stack(if (tank == 0 && valid()) cell.water else 0)
            override fun isFluidValid(tank: Int, stack: FluidStack): Boolean {
                if (tank != 0 || !valid() || cell.mode) return false
                val key = cell.content
                return if (key != null) StackKey.matches(key,stack)
                    else MicroStatePayload.acceptsSample(be.level!!.registryAccess(),stack)
            }
            override fun fill(resource: FluidStack, action: FluidAction): Int {
                if (!isFluidValid(0,resource) || action.execute() && be.level !is ServerLevel) return 0
                val n = minOf(resource.amount,1000-cell.water)
                if (action.execute() && n > 0) transfer(be,cell,n,cell.content ?: requireNotNull(StackKey.of(resource)))
                return n
            }
            override fun drain(resource: FluidStack, action: FluidAction) =
                if (StackKey.matches(cell.content,resource)) drain(resource.amount,action) else FluidStack.EMPTY
            override fun drain(maxDrain: Int, action: FluidAction): FluidStack {
                if (!valid() || !cell.mode || maxDrain <= 0 || action.execute() && be.level !is ServerLevel) return FluidStack.EMPTY
                val key = cell.content ?: return FluidStack.EMPTY
                val world = be.level as? ServerLevel
                if (world != null && !CreativePipePressure.mayDrain(world,be,side)) return FluidStack.EMPTY
                val n = cell.export(key,maxDrain,action.execute())
                if (action.execute() && n > 0) { be.setChanged(); MicroWaterWorld.external(world!!,be.blockPos,-n) }
                return key.stack(n)
            }
        }
    }

    private fun transfer(be: MicroWaterparkBlockEntity, cell: MicroCell, delta: Int, key: FluidKey) {
        val world = be.level as? ServerLevel ?: return
        if (delta > 0) cell.content = key
        cell.water += delta
        be.setChanged()
        MicroWaterWorld.external(world,be.blockPos,delta)
    }

    private fun source(world: ServerLevel, p: BlockPos): Boolean = world.isLoaded(p) &&
        world.getBlockState(p).`is`(Blocks.WATER) && world.getFluidState(p).isSource

    /** World water is separate from capability transfers; finite sources require explicit opt-in. */
    private fun sample(world: ServerLevel,p: BlockPos,amount: Int,be: MicroWaterparkBlockEntity,i: Int,c: MicroCell): Int {
        val mode = ModConfig.microSourceMode()
        if (mode == SourceMode.CAPABILITY_ONLY || world.dimensionType().ultraWarm() || !source(world,p)) return 0
        val renewable = world.gameRules.getBoolean(GameRules.RULE_WATER_SOURCE_CONVERSION) &&
            (world.getBlockState(p.below()).isSolid || source(world,p.below())) &&
            Direction.Plane.HORIZONTAL.count { source(world,p.relative(it)) } >= 2
        if (!renewable && (mode != SourceMode.ALLOW_BUCKET_PICKUP || c.water != 0)) return 0
        val actor = FakePlayerFactory.getMinecraft(world)
        val state = world.getBlockState(p)
        if (!world.mayInteract(actor,p) || NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(world,p,state,actor)).isCanceled ||
            be.isRemoved || be.grid[i] !== c || c.mode || world.getBlockState(p) !== state) return 0
        if (renewable) return amount
        if (c.water != 0) return 0
        return if ((state.block as LiquidBlock).pickupBlock(actor,world,p,state).`is`(Items.WATER_BUCKET)) 1000 else 0
    }

    /** An endpoint that accepted less than it simulated is billed only for the EXECUTE result. */
    fun exchange(world: ServerLevel, be: MicroWaterparkBlockEntity, i: Int, demand: Int) {
        val c = be.grid[i] ?: return
        if (c.portBusy || c.part != MicroPartDef.FLUID_PORT || c.face.centerIndex != i) return
        val amount = if (c.mode) minOf(50,c.water) else minOf(1000-c.water,demand)
        if (amount <= 0) return
        val d = c.face.direction
        val p = be.blockPos.relative(d)
        if (!CreativePipePressure.loaded(world,p) || CreativePipePressure.isPipe(world,p)) return
        val endpoint = world.getBlockEntity(p)
        if (endpoint is MicroWaterparkBlockEntity || endpoint is CreativePumpBlockEntity) return
        val version = be.revision
        fun valid() = !be.isRemoved && be.revision == version && be.grid[i] === c &&
            CreativePipePressure.loaded(world,p) && world.getBlockEntity(p) === endpoint
        c.portBusy = true
        try {
            val other = world.getCapability(Capabilities.FluidHandler.BLOCK,p,d.opposite)
            if (!valid()) return
            var key = c.content ?: PlainWater
            val delta = when {
                other == null -> if (!c.mode && key == PlainWater) sample(world,p,amount,be,i,c) else 0
                c.mode -> {
                    -CreativePumpTransfer.push(amount,::valid) { n,execute ->
                        other.fill(key.stack(n),if (execute) FluidAction.EXECUTE else FluidAction.SIMULATE)
                    }
                }
                else -> {
                    if (c.content == null) key = StackKey.of(other.drain(amount,FluidAction.SIMULATE)) ?: return
                    val s = other.drain(key.stack(amount),FluidAction.SIMULATE)
                    if (!StackKey.matches(key,s) || !valid() ||
                        (c.content == null && !MicroStatePayload.acceptsSample(world.registryAccess(),s))) return
                    val n = minOf(s.amount,amount)
                    val result = other.drain(key.stack(n),FluidAction.EXECUTE)
                    if (StackKey.matches(key,result)) result.amount.coerceIn(0,n) else 0
                }
            }
            if (delta != 0 && !be.isRemoved && be.grid[i] === c && be.revision == version) transfer(be,c,delta,key)
        } finally { c.portBusy = false }
    }
}
