package net.omori_sunny.create_waterparked.content.attachment.refill

import net.createmod.catnip.nbt.NBTProcessors
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity

/** Pipe ends live on the four sides of the stationary casing, away from the axle. */
internal class RefillPipe private constructor(
    private val host: SlideAttachmentBlockEntity, private val station: RefillStation, private val side: Direction?
) : IFluidHandler {
    private fun valid(): Boolean {
        val level = host.level as? ServerLevel ?: return false
        return level.server.isSameThread && !host.isRemoved && level.isLoaded(host.blockPos) &&
            level.getBlockEntity(host.blockPos) === host && host.attachment() === station &&
            side?.axis != host.blockState.getValue(AXIS)
    }

    override fun getTanks() = 1
    override fun getTankCapacity(tank: Int) = if (tank == 0) station.size.capacity else 0
    override fun getFluidInTank(tank: Int): FluidStack =
        if (tank == 0 && valid() && station.stored > 0) FluidStack(Fluids.WATER, station.stored) else FluidStack.EMPTY

    override fun isFluidValid(tank: Int, stack: FluidStack) = tank == 0 && !stack.isEmpty &&
        FluidStack.isSameFluidSameComponents(stack, WATER)

    override fun fill(resource: FluidStack, action: FluidAction): Int {
        if (!isFluidValid(0, resource) || !valid()) return 0
        val moved = minOf(resource.amount, station.size.capacity - station.stored)
        if (moved > 0 && action.execute()) station.change(host, moved)
        return moved
    }

    override fun drain(resource: FluidStack, action: FluidAction): FluidStack =
        if (isFluidValid(0, resource)) drain(resource.amount, action) else FluidStack.EMPTY

    override fun drain(maxDrain: Int, action: FluidAction): FluidStack {
        if (maxDrain <= 0 || !valid()) return FluidStack.EMPTY
        val moved = minOf(maxDrain, station.stored)
        if (moved <= 0) return FluidStack.EMPTY
        if (action.execute()) station.change(host, -moved)
        return FluidStack(Fluids.WATER, moved)
    }

    companion object {
        private val WATER = FluidStack(Fluids.WATER, 1)

        fun register(event: RegisterCapabilitiesEvent) {
            for (type in ModSlideAttachments.refillHeads.values) {
                event.registerBlockEntity<IFluidHandler, Direction?, SlideAttachmentBlockEntity>(
                    Capabilities.FluidHandler.BLOCK, type.blockEntityType.get()
                ) { be, side ->
                    val station = be.attachment() as? RefillStation
                    if (station == null || side?.axis == be.blockState.getValue(AXIS))
                        null else RefillPipe(be, station, side)
                }
            }
        }

        // The Schematicannon writes only safe BE behaviours. Direct schematic
        // imports have their own processor and must also start with a dry tank.
        fun schematicProcessors() {
            for (type in ModSlideAttachments.refillHeads.values) {
                NBTProcessors.addProcessor(type.blockEntityType.get()) { clean(it) }
            }
        }

        fun clean(tag: CompoundTag) = tag.copy().apply {
            getCompound("Data").remove(RefillStation.WATER_KEY)
            // Keep the look of the cladding, but only the paid original
            // may hand its material stack back to a survival player.
            remove("AttachmentMaterialItem")
        }
    }
}
