package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.fluids.pipes.FluidPipeBlock
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.BlockCapabilityCache
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.refill.*
import net.omori_sunny.create_waterparked.content.attachment.station.StationPass
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.InstrumentGameTests.Lane

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RefillGameTests {
    private fun gun(amount: Int = 0) = ItemStack(ModItems.BRASS_WATER_BLASTER).apply {
        set(ModDataComponents.BLASTER_WATER,amount)
    }

    private fun lane(test: GameTestHelper, exercise: Lane.() -> Unit) {
        val lane = Lane(test)
        try { lane.exercise() } finally { lane.close() }
        test.succeed()
    }

    private fun Lane.mount(size: RefillSize) = add(ModSlideAttachments.refillHeads.getValue(size),2)
    private fun Lane.pipe(host: SlideAttachmentBlockEntity) =
        checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK,host.blockPos,
            Direction.entries.first { it.axis != host.blockState.getValue(AXIS) }))

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun refillStorage(test: GameTestHelper) = lane(test) {
        val fluid = Capabilities.FluidHandler.BLOCK
        for (size in RefillSize.entries) {
            val host = mount(size)
            val at = host.blockPos
            val state = host.blockState
            for (side in Direction.entries) {
                val open = side.axis != state.getValue(AXIS)
                check((level.getCapability(fluid,at,side) != null) == open)
                check(FluidPipeBlock.canConnectTo(level,at,state,side.opposite) == open)
            }
            val port = pipe(host)
            val water = FluidStack(Fluids.WATER, size.capacity+100)
            check(port.fill(water,SIMULATE) == size.capacity && port.getFluidInTank(0).isEmpty)
            check(port.fill(FluidStack(Fluids.LAVA, 100),EXECUTE) == 0)
            check(port.fill(water.copy().apply { set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true) },EXECUTE) == 0)
            check(state.hasAnalogOutputSignal() && state.getAnalogOutputSignal(level,at) == 0)
            check(port.fill(water,EXECUTE) == size.capacity && port.fill(water,EXECUTE) == 0)
            check(state.getAnalogOutputSignal(level,at) == 15)
            check(port.drain(1,SIMULATE).amount == 1 && port.getFluidInTank(0).amount == size.capacity)
            check(port.drain(1,EXECUTE).amount == 1 && state.getAnalogOutputSignal(level,at) == 14)
            val casing = Blocks.COPPER_BLOCK
            check(host.setAttachmentMaterial(casing.defaultBlockState(),ItemStack(casing)).isEmpty)
            val tag = host.saveCustomOnly(level.registryAccess())
            val safe = RefillPipe.clean(tag)
            check(!safe.getCompound("Data").contains(RefillStation.WATER_KEY))
            check(safe.contains("AttachmentMaterial") && !safe.contains("AttachmentMaterialItem"))
            check(tag.contains("AttachmentMaterialItem") && host.resetAttachmentMaterial().item == casing.asItem())
            check(host.resetAttachmentMaterial().isEmpty)
            check(tag.getCompound("Data").getInt(RefillStation.WATER_KEY) == size.capacity-1)
            val item = ItemStack(state.block)
            host.saveToItem(item,level.registryAccess())
            check(!item.has(DataComponents.BLOCK_ENTITY_DATA))
            host.bind(checkNotNull(SlideAttachmentEntry.read(tag)))
            check(port.drain(10,EXECUTE).isEmpty && port.fill(water,EXECUTE) == 0)
            val restored = pipe(host)
            check(restored.drain(water,EXECUTE).amount == size.capacity-1)
            check(state.getAnalogOutputSignal(level,at) == 0)
            level.removeBlock(at,false)
            check(restored.fill(water,EXECUTE) == 0)
        }
    }

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun refillFollowsRotatedShaft(test: GameTestHelper) = lane(test) {
        val host = mount(RefillSize.MEDIUM)
        val at = host.blockPos
        level.setBlockAndUpdate(at,host.blockState.setValue(AXIS,Direction.Axis.Y))
        val west = BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK,level,at,Direction.WEST)
        val top = BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK,level,at,Direction.UP)
        val old = checkNotNull(west.capability)
        check(top.capability == null)
        val water = FluidStack(Fluids.WATER,155)
        check(old.fill(water,EXECUTE) == 155)
        level.setBlockAndUpdate(at,host.blockState.setValue(AXIS,Direction.Axis.X))
        check(west.capability == null)
        check(old.drain(water,EXECUTE).isEmpty && old.fill(water,EXECUTE) == 0)
        val open = checkNotNull(top.capability)
        check(open.drain(water,EXECUTE).amount == 155 && open.getFluidInTank(0).isEmpty)
    }

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun refillCrossings(test: GameTestHelper) = lane(test) {
        for (size in RefillSize.entries) {
            val host = mount(size)
            val station = host.attachment() as RefillStation
            val main = gun()
            val other = gun()
            rider.setItemInHand(MAIN_HAND,main)
            rider.setItemInHand(OFF_HAND,other)
            commit(1.0,3.0)
            check(WaterBlasterItem.water(main) == 0)
            check(pipe(host).fill(FluidStack(Fluids.WATER,size.capacity),EXECUTE) == size.capacity)
            StationPass.limit(access,sample(1.0),sample(3.0),view)
            commit(1.0,3.0,gen=9)
            commit(1.0,1.95)
            level.setBlockAndUpdate(host.blockPos.above(),Blocks.REDSTONE_BLOCK.defaultBlockState())
            commit(1.0,3.0)
            check(station.stored == size.capacity && WaterBlasterItem.water(main) == 0)
            level.removeBlock(host.blockPos.above(),false)
            commit(3.0,1.6)
            commit(1.6,2.4)
            check(WaterBlasterItem.water(main) == size.quota && WaterBlasterItem.water(other) == 0) { "Wrong $size dose, ${station.stored} left" }
            check(station.stored == size.capacity-size.quota)
            val full = test.makeMockPlayer(GameType.SURVIVAL)
            full.setItemInHand(MAIN_HAND,gun(1000))
            commit(1.5,2.5,full)
            check(station.stored == size.capacity-size.quota)
            val spare = gun(994)
            full.setItemInHand(OFF_HAND,spare)
            commit(1.5,2.5,full)
            check(WaterBlasterItem.water(spare) == 1000 && station.stored == size.capacity-size.quota-6)
            rider.setItemInHand(MAIN_HAND,ItemStack.EMPTY)
            rider.setItemInHand(OFF_HAND,ItemStack.EMPTY)
            press(host)
            val visitor = test.makeMockPlayer(GameType.SURVIVAL)
            visitor.igniteForSeconds(5f)
            val before = station.stored
            commit(1.5,2.5,visitor)
            check(!visitor.isOnFire && station.stored == before-size.rinseCost)
            level.removeBlock(host.blockPos,false)
        }
    }

    @GameTest(template = "current_basin", batch = "instruments", timeoutTicks = 180)
    @JvmStatic fun refillPoweredPipe(test: GameTestHelper) {
        val slide = SlideLifecycleGameTests.Fixture(test,BlockPos(2,2,9),BlockPos(6,2,9))
        slide.build()
        val pos = BlockPos(3,3,7)
        val type = ModSlideAttachments.refillHeads.getValue(RefillSize.MEDIUM)
        test.setBlock(pos,type.block.get().defaultBlockState().setValue(AXIS,Direction.Axis.Y))
        val host = test.getBlockEntity<SlideAttachmentBlockEntity>(pos)
        host.bind(SlideAttachmentEntry(type.id.toString(),slide.a,slide.b,type.site,.5f,270f))
        val tap = pos.west()
        test.setBlock(tap.below(),Blocks.STONE)
        test.setBlock(tap,Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST))
        val pipe = AllBlocks.FLUID_PIPE.get().getAxisState(Direction.Axis.X)
        val source = pos.east(4)
        test.setBlock(source,AllBlocks.FLUID_TANK.get())
        test.setBlock(pos.east(),pipe)
        test.setBlock(source.west(),pipe)
        val pump = pos.east(2)
        test.setBlock(pump,AllBlocks.MECHANICAL_PUMP.get().defaultBlockState().setValue(FACING,Direction.WEST))
        val gear = pump.north()
        test.setBlock(gear,AllBlocks.COGWHEEL.get().defaultBlockState().setValue(AXIS,Direction.Axis.X))
        test.setBlock(gear.east(),AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING,Direction.WEST))
        test.getBlockEntity<CreativeMotorBlockEntity>(gear.east()).generatedSpeed.setValue(64)
        val water = Capabilities.FluidHandler.BLOCK
        fun tank() = checkNotNull(test.level.getCapability(water,test.absolutePos(source),Direction.WEST))
        val target = checkNotNull(test.level.getCapability(water,host.blockPos,Direction.EAST))
        val amount = 637
        check(tank().fill(FluidStack(Fluids.WATER,amount),EXECUTE) == amount)
        test.runAfterDelay(100) {
            val sent = target.getFluidInTank(0).amount
            val remaining = tank().getFluidInTank(0).amount
            val strength = test.level.getSignal(test.absolutePos(tap),Direction.EAST)
            check(sent == amount && remaining == 0 && strength == RefillSize.MEDIUM.signal(amount)) {
                "Create pump delivered $sent / $amount, source=$remaining comparator=$strength"
            }
            check(target.drain(amount,EXECUTE).amount == amount)
            test.runAfterDelay(5) {
                check(test.level.getSignal(test.absolutePos(tap),Direction.EAST) == 0)
                slide.remove()
                test.succeed()
            }
        }
    }

    @GameTest(template = "pool_test", batch = "instruments")
    @JvmStatic fun refillRaft(test: GameTestHelper) = lane(test) {
        val host = mount(RefillSize.LARGE)
        val supply = pipe(host)
        check(supply.fill(FluidStack(Fluids.WATER,73),EXECUTE) == 73)
        val boat = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_2X2.create(level))
        boat.setPos(a.center.add(2.0,1.5,.0))
        val guns = listOf(gun(993),gun(),gun(970),gun())
        for (held in guns) {
            val person = test.makeMockPlayer(GameType.ADVENTURE)
            person.setItemInHand(MAIN_HAND,held)
            check(person.startRiding(boat,true))
        }
        commit(1.0,3.0,boat)
        val amounts = guns.map(WaterBlasterItem::water)
        check(amounts == listOf(1000,22,992,22)) { "Unbalanced shares $amounts" }
        check(supply.getFluidInTank(0).isEmpty)
        boat.ejectPassengers()
    }
}
