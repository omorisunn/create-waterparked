package net.omori_sunny.create_waterparked.game.fluids

import com.simibubi.create.AllFluids
import com.simibubi.create.foundation.fluid.SmartFluidTank
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.common.NeoForgeMod
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FlowMath

object FluidTraits {
    fun resolve(stack: FluidStack): SlideFluidSpec {
        val fluid = stack.fluid
        val category = FlowMath.classify {
            when (it) {
                FluidCategory.WATER -> fluid.isSame(Fluids.WATER)
                FluidCategory.LAVA -> fluid.isSame(Fluids.LAVA) || fluid.isSame(Fluids.FLOWING_LAVA) || fluid.`is`(FluidTags.LAVA)
                FluidCategory.HONEY -> fluid.isSame(AllFluids.HONEY.getSource<net.neoforged.neoforge.fluids.BaseFlowingFluid>())
                FluidCategory.CHOCOLATE -> fluid.isSame(AllFluids.CHOCOLATE.getSource<net.neoforged.neoforge.fluids.BaseFlowingFluid>())
                FluidCategory.MILK -> NeoForgeMod.MILK.isBound && fluid.isSame(NeoForgeMod.MILK.get())
                FluidCategory.TEA -> fluid.isSame(AllFluids.TEA.getSource<net.neoforged.neoforge.fluids.BaseFlowingFluid>())
                FluidCategory.POTION -> fluid.isSame(AllFluids.POTION.getSource<net.neoforged.neoforge.fluids.BaseFlowingFluid>())
                else -> false
            }
        }
        val sample = stack.copyWithAmount(1)
        val viscosity = runCatching { sample.fluidType.getViscosity(sample) }.getOrNull()?.takeIf { it > 0 } ?: 1000
        val temperature = runCatching { sample.fluidType.getTemperature(sample) }.getOrNull()?.takeIf { it >= 0 } ?: 300
        val light = runCatching { sample.fluidType.getLightLevel(sample) }.getOrDefault(0).coerceIn(0,15)
        return SlideFluidSpec(stack,category,viscosity,temperature,light)
    }
}

/** This is the only owner of quantity. Export two non-overlapping, defensive capability views. */
class SlideFluidTank(capacity: Int, changed: () -> Unit) : SmartFluidTank(capacity, { changed() }) {
    private var quarantined: CompoundTag? = null
    val inlet: IFluidHandler = View(false)
    val outlet: IFluidHandler = View(true)

    override fun isFluidValid(stack: FluidStack): Boolean = quarantined == null && !stack.isEmpty &&
        BuiltInRegistries.FLUID.getResourceKey(stack.fluid).isPresent &&
        (ModConfig.multiFluidSlides() || stack.fluid.isSame(Fluids.WATER)) &&
        (fluid.isEmpty || FluidStack.isSameFluidSameComponents(fluid,stack))

    fun restore(registries: HolderLookup.Provider, tag: CompoundTag) {
        quarantined = null
        val ok = runCatching { readFromNBT(registries,tag); !fluid.isEmpty || tag.isEmpty ||
            (tag.contains("Fluid",10) && tag.getCompound("Fluid").isEmpty) }.getOrDefault(false)
        if (!ok) {
            readFromNBT(registries, CompoundTag())
            quarantined = tag.copy()
            if (!warned) {
                warned = true
                CreateWaterparked.LOGGER.warn("Unresolved slide fluid; preserving original tank NBT and disabling fill")
            }
        }
    }
    fun save(registries: HolderLookup.Provider) = quarantined?.copy() ?: writeToNBT(registries,CompoundTag())

    private inner class View(val extracting: Boolean) : IFluidHandler {
        override fun getTanks() = 1
        override fun getTankCapacity(tank: Int) = if (tank == 0) capacity else 0
        override fun getFluidInTank(tank: Int) = if (tank == 0) fluid.copy() else FluidStack.EMPTY
        override fun isFluidValid(tank: Int, stack: FluidStack) = tank == 0 && !extracting && this@SlideFluidTank.isFluidValid(stack)
        override fun fill(resource: FluidStack, action: FluidAction) =
            if (!isFluidValid(0,resource) || fluidAmount >= capacity) 0 else this@SlideFluidTank.fill(resource.copy(),action)
        override fun drain(resource: FluidStack, action: FluidAction): FluidStack =
            if (extracting && !resource.isEmpty && FluidStack.isSameFluidSameComponents(resource,fluid))
                drain(resource.amount,action) else FluidStack.EMPTY
        override fun drain(maxDrain: Int, action: FluidAction): FluidStack =
            if (extracting && maxDrain > 0) this@SlideFluidTank.drain(maxDrain, action).copy() else FluidStack.EMPTY
    }
    private companion object { var warned = false }
}
