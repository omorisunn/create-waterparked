package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WaveGameTests {
    /** Level source water from the wall to the end of the pool. Install with
     * a survival BlockItem so the shell and the displaced water are tested. */
    private class Pool(val test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(BlockPos(3,2,9))
        val builder = test.makeMockPlayer(GameType.SURVIVAL)
        val guest = test.makeMockPlayer(GameType.ADVENTURE)
        init {
            for (x in -3..15) for (z in -5..5) {
                val p = root.offset(x,0,z)
                val water = x in -2..14 && z in -4..4
                val flags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
                world.setBlock(p.below(),Blocks.STONE.defaultBlockState(),flags)
                world.setBlock(p,(if (water) Blocks.WATER else Blocks.STONE).defaultBlockState(),flags)
                world.setBlock(p.above(),Blocks.AIR.defaultBlockState(),flags)
            }
            builder.yRot = 90f
            builder.setPos(Vec3.atBottomCenterOf(root.east(3)))
            guest.setPos(Vec3.atBottomCenterOf(root.west(2)))
        }

        fun place(size: WorkSize, valid: Boolean = true) {
            val spec = WorkSpec(WorkKind.WAVE_MAKER,size)
            val stack = ItemStack(ParkworkRegistry.itemsBySpec.getValue(spec).get())
            builder.setItemInHand(MAIN_HAND,stack)
            val hit = BlockHitResult(Vec3.atBottomCenterOf(root),Direction.UP,root.below(),false)
            stack.item.useOn(UseOnContext(builder,MAIN_HAND,hit))
            val machine = world.machine(root)
            check(stack.isEmpty == valid && (machine != null) == valid) { "$size placement $machine stack $stack" }
            if (machine != null) {
                check(machine.cycle.water == 0 && machine.facing == Direction.EAST)
                check(ParkworkRegistry.facilities.getValue(spec).get().intact(world,root))
                check(spec.cells.all { world.getFluidState(root.plusCell(it)).isEmpty })
            }
        }

        fun set(pos: BlockPos, block: Block) { world.setBlockAndUpdate(pos,block.defaultBlockState()) }
        fun wave() = checkNotNull(world.machine(root)?.cycle?.wave)
        fun press(pos: BlockPos = root, offset: Double = .0) {
            val hit = BlockHitResult(Vec3.atBottomCenterOf(pos.above()).add(offset,.0,.0),Direction.UP,pos,false)
            check(world.getBlockState(pos).useWithoutItem(world,guest,hit).consumesAction())
        }
        fun ball(x: Int, z: Int = 0) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(Vec3.atBottomCenterOf(root.offset(x,0,z)).add(.0,8.0/9-.375,.0))
            check(world.addFreshEntity(it))
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun submergedPaddle(test: GameTestHelper) = with(Pool(test)) {
        val corner = root.north().east()
        set(corner,Blocks.GLASS)
        place(WorkSize.LARGE,false)
        check(world.getBlockState(corner).`is`(Blocks.GLASS) && world.getFluidState(root).isSource)
        set(corner,Blocks.WATER)
        place(WorkSize.LARGE)
        val machine = checkNotNull(world.machine(root))
        check(machine.fill(FluidStack(Fluids.LAVA,4000),EXECUTE) == 0)
        check(machine.collectFall(999) == 999)
        press(root.east())
        check(!wave().busy)
        check(machine.fill(FluidStack(Fluids.WATER,1251),EXECUTE) == 1251)
        press(root.east())
        check(wave().pending == 2000)
        // The first source disappears between the guest's click and payment.
        val first = root.east(2)
        set(first,Blocks.GLASS)
        test.runAfterDelay(4) {
            check(!wave().busy && machine.ends.isEmpty() && machine.cycle.water == 2250)
            press()
            check(!wave().busy)
            set(first,Blocks.WATER)
            set(first.above(),Blocks.GLASS)
            press()
            check(!wave().busy)
            set(first.above(),Blocks.AIR)
            press(root.east())
            press(root.east())
            check(wave().pending == 2000)
        }
        test.runAfterDelay(8) {
            check(wave().busy && machine.cycle.water == 250 && machine.signal == 0)
            press()
            check(wave().pending == 0)
        }
        test.runAfterDelay(20) {
            check(!wave().busy && machine.cycle.water == 250 && machine.ends.isEmpty())
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun glassAndOpenLanes(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.JUMBO)
        val machine = checkNotNull(world.machine(root))
        check(machine.collectFall(9000) == 9000 && machine.analog == 15)
        set(root.east(4),Blocks.GLASS)
        set(root.east(3).north(2).above(),Blocks.GLASS)
        val middle = ball(6)
        val roof = ball(6,-2)
        val open = ball(6,2)
        val x = middle.x
        test.runAfterDelay(6) {
            check(middle.x == x && roof.x == x && open.x == x)
            press(root.south())
            check(wave().pending == 9000)
        }
        test.runAfterDelay(12) {
            check(open.x == x && wave().busy && machine.cycle.water == 0)
            // Once severed, a lane cannot restart behind the obstruction.
            set(root.east(4),Blocks.WATER)
        }
        test.runAfterDelay(24) {
            check(open.x > x+.5) { "Open lane missed ${open.position()} v=${open.deltaMovement}" }
            check(middle.x == x && roof.x == x)
            check(machine.cycle.water == 0 && machine.signal == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun heldPulseAndRefill(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.MEDIUM)
        val machine = checkNotNull(world.machine(root))
        val near = ball(2)
        val far = ball(6)
        val x = near.x
        val z = far.x
        check(machine.collectFall(499) == 499)
        test.runAfterDelay(5) { set(root.west(),Blocks.REDSTONE_BLOCK) }
        test.runAfterDelay(8) {
            check(machine.cycle.water == 249)
            check(machine.collectFall(1000) == 751)
        }
        test.runAfterDelay(12) {
            // The two-block wave has ended. A held high signal is not
            // another rising edge, even though the chamber has refilled.
            check(!wave().busy && machine.cycle.water == 1000)
        }
        test.runAfterDelay(21) {
            check(near.x > x+.1 && far.x == z)
            check(machine.cycle.water == 1000 && !wave().busy && machine.analog == 15)
            near.discard()
            set(root.west(),Blocks.STONE)
        }
        test.runAfterDelay(25) { set(root.west(),Blocks.REDSTONE_BLOCK) }
        test.runAfterDelay(43) {
            check(far.x > z+.4 && machine.cycle.water == 0 && machine.analog == 0)
            check(world.getFluidState(root.east()).isSource)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun overlappingWaves(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.MEDIUM)
        val machine = checkNotNull(world.machine(root))
        val far = ball(7)
        val farX = far.x
        var second: BeachBallEntity? = null
        check(machine.collectFall(1000) == 1000)
        test.runAfterDelay(4) { press() }
        test.runAfterDelay(9) {
            check(wave().activeFronts == 1 && machine.cycle.water == 0)
            second = ball(2)
            check(machine.collectFall(250) == 250)
            press()
            press()
            check(wave().pending == 250)
        }
        test.runAfterDelay(11) {
            check(wave().activeFronts == 2 && machine.cycle.water == 0 && wave().pending == 0)
        }
        test.runAfterDelay(16) {
            check(checkNotNull(second).x > root.x+2.60 && wave().activeFronts == 1)
        }
        test.runAfterDelay(24) {
            check(far.x > farX+.4 && !wave().busy && machine.cycle.water == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun unloadWithWaves(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.MEDIUM)
        val machine = checkNotNull(world.machine(root))
        val host = world.getBlockEntity(root) as ParkworkBlockEntity
        val far = ball(7)
        val x = far.x
        check(machine.collectFall(1000) == 1000)
        test.runAfterDelay(3) { press() }
        test.runAfterDelay(6) {
            check(machine.collectFall(1000) == 1000)
            press()
        }
        test.runAfterDelay(9) {
            check(wave().activeFronts == 2 && machine.collectFall(250) == 250)
            press()
            check(wave().pending == 250)
            host.onChunkUnloaded()
            host.onLoad()
            check(!wave().busy && wave().pending == 0 && machine.cycle.water == 250)
        }
        test.runAfterDelay(24) {
            check(far.x == x && machine.cycle.water == 250)
            press()
        }
        test.runAfterDelay(32) {
            check(!wave().busy && machine.cycle.water == 0 && far.x == x)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun consecutivePulses(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.MEDIUM)
        val machine = checkNotNull(world.machine(root))
        check(machine.collectFall(1000) == 1000)
        test.runAfterDelay(4) { set(root.west(),Blocks.REDSTONE_BLOCK) }
        test.runAfterDelay(7) {
            check(wave().activeFronts == 1 && machine.collectFall(250) == 250)
            set(root.west(),Blocks.STONE)
        }
        test.runAfterDelay(9) { set(root.west(),Blocks.REDSTONE_BLOCK) }
        test.runAfterDelay(11) {
            check(wave().activeFronts == 2 && machine.cycle.water == 0)
            check(machine.collectFall(250) == 250)
        }
        test.runAfterDelay(25) {
            check(!wave().busy && machine.cycle.water == 250)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun overlappingMicroWaves(test: GameTestHelper) = with(Pool(test)) {
        set(root,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.install(mapOf(23 to MicroPartDef.WAVE_MAKER.word(MicroFace.E))))
        val cell = checkNotNull(host.grid[23])
        cell.water = 250
        MicroWaterWorld.wake(world,root)
        test.runAfterDelay(6) { press(root,1.0/3) }
        test.runAfterDelay(9) {
            check(cell.water == 0 && cell.wave?.activeFronts == 1)
            cell.water = 125
            press(root,1.0/3)
            check(cell.wave?.pending == 125)
        }
        test.runAfterDelay(12) {
            check(cell.water == 0 && cell.spilled == 375L && cell.wave?.activeFronts == 2)
        }
        test.runAfterDelay(19) {
            check(cell.wave?.busy == false && cell.water == 0 && cell.spilled == 375L)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun microWaterline(test: GameTestHelper) = with(Pool(test)) {
        set(root,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        val part = MicroPartDef.WAVE_MAKER.word(MicroFace.E)
        check(host.install(mapOf(22 to part,23 to part)))
        val side = checkNotNull(host.grid[22])
        val cell = checkNotNull(host.grid[23])
        side.water = 250
        cell.water = 249
        MicroWaterWorld.wake(world,root)
        val near = ball(1)
        val far = ball(4)
        val x = near.x
        val z = far.x
        test.runAfterDelay(6) {
            press()
            check(side.wave?.busy == false)
            press(root,1.0/3)
            check(cell.wave?.pending == 125)
        }
        test.runAfterDelay(18) {
            check(cell.water == 124 && cell.spilled == 125L && side.water == 250 && side.spilled == 0L) {
                "Wrong hand charge ${cell.water} mB, ${cell.spilled} spilled, side ${side.water} mB"
            }
            check(near.x > x+.1 && far.x == z && host.signal() == 0) {
                "Short wave from $root reached ${near.position()} and ${far.position()}, output ${host.signal()}"
            }
            near.discard()
            cell.water = 250
            MicroWaterWorld.wake(world,root)
            set(root.west(),Blocks.REDSTONE_BLOCK)
        }
        // The empty chamber did not observe a low before the refill.
        // A high held across that refill must not silently spend it.
        test.runAfterDelay(24) {
            check(cell.water == 250 && cell.spilled == 125L && far.x == z) { "Held signal released a refill" }
            set(root.west(),Blocks.STONE)
        }
        test.runAfterDelay(30) { set(root.west(),Blocks.REDSTONE_BLOCK) }
        test.runAfterDelay(45) {
            check(cell.water == 0 && cell.spilled == 375L && cell.spilled == cell.throughput) {
                "Expected two pulses. Water=${cell.water}, loss=${cell.spilled}, flow=${cell.throughput}, power=${cell.power}"
            }
            check(far.x > z+.1 && side.water == 250 && side.spilled == 0L) { "Distant ball at ${far.position()} after pulse" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "waves",skyAccess = true)
    fun waveRiders(test: GameTestHelper) = with(Pool(test)) {
        place(WorkSize.LARGE)
        val machine = checkNotNull(world.machine(root))
        check(machine.collectFall(4000) == 4000)
        val front = WaveFront(root,Direction.EAST,2,2,12,4,world.gameTime)
        val tiny = WaveFront(root,Direction.EAST,0,0,4,2,world.gameTime)
        guest.setPos(Vec3.atBottomCenterOf(root.east(4)))
        guest.baseTick()
        check(guest.isInWater && !front.carries(guest))
        guest.setItemSlot(EquipmentSlot.CHEST,ItemStack(ModItems.STRIPED_SWIM_RING))
        check(front.carries(guest) && !tiny.carries(guest))
        guest.isShiftKeyDown = true
        check(!front.carries(guest))
        guest.isShiftKeyDown = false
        set(root.east(5).above(2),Blocks.GLASS)
        check(front.push(world,guest) && guest.deltaMovement.x > .2 && guest.deltaMovement.y == .0)
        guest.deltaMovement = Vec3.ZERO
        set(root.east(5).above(),Blocks.GLASS)
        check(!front.push(world,guest) && guest.deltaMovement == Vec3.ZERO)
        set(root.east(5).above(),Blocks.AIR)
        set(root.east(5).above(2),Blocks.AIR)
        val hull = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_2X2.create(world))
        hull.setPos(Vec3.atBottomCenterOf(root.east(5)).add(.0,8.0/9-1.0/16,.0))
        check(world.addFreshEntity(hull))
        guest.setPos(hull.position())
        check(guest.startRiding(hull) && !tiny.carries(hull))
        guest.zza = 1f
        check(!front.carries(hull))
        guest.zza = 0f
        check(front.carries(hull))
        val x = hull.x
        test.runAfterDelay(6) { press() }
        test.runAfterDelay(20) {
            check(hull.x > x+.2 && hull.isVehicle) { "Raft at ${hull.position()} v=${hull.deltaMovement}" }
            guest.stopRiding()
            test.succeed()
        }
    }
}
