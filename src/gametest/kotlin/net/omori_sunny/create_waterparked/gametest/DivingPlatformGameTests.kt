package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllItems
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object DivingPlatformGameTests {
    // The six-layer basin template is roofed with barriers unless the test requests open sky.
    private val origin = BlockPos(9,2,9)
    private const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    private fun GameTestHelper.pool(first: BlockPos, face: Direction, rows: Int) {
        for (row in 0 until rows) for (side in -1..1) {
            val p = first.relative(face,row).relative(face.clockWise,side)
            for (depth in 0..1) level.setBlock(absolutePos(p.below(depth)),Blocks.WATER.defaultBlockState(),FLAGS)
        }
    }

    private fun GameTestHelper.guest(foot: Vec3) = makeMockPlayer(GameType.ADVENTURE).apply {
        abilities.mayBuild = false
        setPos(foot)
        setOnGround(true)
    }

    private fun Player.press(pos: BlockPos, mark: Vec3 = position()): InteractionResult {
        val state = level().getBlockState(pos)
        val hit = BlockHitResult(mark,Direction.UP,pos,false)
        val with = state.useItemOn(mainHandItem,level(),this,MAIN_HAND,hit)
        return if (with == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION)
            state.useWithoutItem(level(),this,hit) else with.result()
    }

    // Mock players send the same toggle and forward transitions as the client.
    private fun Player.forward(held: Boolean, age: Int = 0) {
        val now = level().gameTime-age
        if (held && DivingPlatform.session(this) == null)
            DivingPlatform.input(this,1,DivingPlatform.Action.ENTER,now)
        val action = if (held) DivingPlatform.Action.CHARGE else DivingPlatform.Action.RELEASE
        DivingPlatform.input(this,1,action,now)
    }

    private fun Player.checkImpulse(face: Direction, span: Int, ticks: Int) {
        val arc = DiveArc.charged(span,DiveAim.marker(ticks.toDouble()))
        val expected = Vec3(face.stepX*arc.forward,arc.lift,face.stepZ*arc.forward)
        check(deltaMovement == expected && hasImpulse && hurtMarked) { "$face $span $ticks got $deltaMovement" }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving")
    fun oneDischargeForTwoGuests(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        val plate = test.place(origin,WorkKind.DIVING_PLATFORM,face=Direction.SOUTH)
        val foot = Vec3.atBottomCenterOf(root.above())
        val first = test.guest(foot.add(.38,.0,.0))
        val second = test.guest(foot.add(-.38,.0,.0))
        val cycle = plate.cycle
        check(!first.press(root).consumesAction() && cycle.dive?.start == null)
        first.forward(true)
        first.forward(false)
        check(first.deltaMovement == Vec3.ZERO && cycle.phase == Phase.FILL)
        cycle.fill(cycle.capacity,true)
        plate.changed()
        check(plate.analog == 15 && plate.signal == 0)
        first.setItemInHand(MAIN_HAND,ItemStack(ModItems.BRASS_WATER_BLASTER))
        first.setItemInHand(OFF_HAND,ItemStack(Items.STICK))
        first.forward(true)
        second.forward(true)
        check(cycle.dive?.start == world.gameTime)
        test.runAfterDelay(12) {
            first.forward(true)
            check(first.deltaMovement == Vec3.ZERO && second.deltaMovement == Vec3.ZERO)
            first.forward(false)
            first.checkImpulse(Direction.SOUTH,1,12)
            second.forward(false)
            check(second.deltaMovement == Vec3.ZERO && !first.offhandItem.isEmpty)
            check(cycle.phase == Phase.DUMP && cycle.dive?.start == null)
            first.deltaMovement = Vec3.ZERO
            first.forward(false)
            check(first.deltaMovement == Vec3.ZERO)
        }
        test.runAfterDelay(15) {
            check(plate.analog in 1..14 && plate.signal == 15)
            check(plate.ends.size == 2 && plate.ends.all { it != 0 })
        }
        test.runAfterDelay(26) {
            check(plate.signal == 0 && plate.analog == 0 && cycle.water == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving")
    fun cancellationAndReload(test: GameTestHelper) {
        val root = test.absolutePos(origin)
        val machine = test.place(origin,WorkKind.DIVING_PLATFORM)
        val cycle = machine.cycle
        val foot = Vec3.atBottomCenterOf(root.above())
        val rider = test.guest(foot)
        cycle.fill(500,true)
        fun armed() = cycle.dive?.start != null
        rider.setItemInHand(MAIN_HAND,AllItems.WRENCH.asStack())
        rider.forward(true)
        check(armed())
        val save = CompoundTag()
        machine.save(save)
        check(save.getIntArray("Parkwork")[3] == 0)
        machine.load(save)
        rider.forward(false)
        check(!armed() && cycle.water == 500 && rider.deltaMovement == Vec3.ZERO)
        rider.forward(true)
        rider.setPos(foot.add(1.0,.0,.0))
        rider.forward(true)
        check(!armed())
        rider.setPos(foot)
        rider.forward(false)
        check(cycle.phase == Phase.FILL && rider.deltaMovement == Vec3.ZERO)
        rider.forward(true)
        rider.setOnGround(false)
        rider.forward(false)
        check(!armed() && cycle.water == 500 && rider.deltaMovement == Vec3.ZERO)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving", skyAccess = true)
    fun launchFromOuterFrameWithBlockedLane(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        val plate = test.place(origin,WorkKind.DIVING_PLATFORM,WorkSize.JUMBO,Direction.EAST)
        val rider = test.guest(Vec3.atBottomCenterOf(root.east().above()))
        val cell = plate.cycle
        cell.fill(cell.capacity,true)
        world.setBlock(root.east().above(3),Blocks.GLASS.defaultBlockState(),FLAGS)
        world.setBlock(root.east(2),Blocks.STONE.defaultBlockState(),FLAGS)
        val swimmer = test.spawn(EntityType.PIG,origin.east(6))
        val boat = test.spawn(EntityType.BOAT,origin.east(4).above())
        rider.forward(true,80)
        rider.forward(false)
        rider.checkImpulse(Direction.EAST,3,80)
        check(cell.phase == Phase.DUMP)
        check(world.getBlockState(root.east().above(3)).`is`(Blocks.GLASS))
        swimmer.discard()
        boat.discard()
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving", skyAccess = true)
    fun jumboFrameSurvivesPoolWater(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        val machine = test.place(origin,WorkKind.DIVING_PLATFORM,WorkSize.JUMBO,Direction.NORTH)
        val plate = world.getBlockState(root).block as FixtureBlock
        val guest = test.guest(Vec3.atBottomCenterOf(root.above()))
        test.pool(origin.north(2),Direction.NORTH,7)
        machine.cycle.fill(4500,true)
        machine.changed()
        guest.forward(true)
        test.runAfterDelay(33) {
            check(plate.intact(world,root)) { "Pool displaced a fixture frame" }
            val front = world.getBlockState(root.north())
            check(!front.canBeReplaced(Fluids.WATER) && !front.isCollisionShapeFullBlock(world,root.north()))
            guest.forward(false)
            guest.checkImpulse(Direction.NORTH,3,33)
        }
        test.runAfterDelay(48) {
            check(plate.intact(world,root) && machine.cycle.water == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving", skyAccess = true)
    fun allRegularFootprintsAndTurns(test: GameTestHelper) {
        val root = test.absolutePos(origin)
        val rider = test.guest(Vec3.atBottomCenterOf(root.above()))
        for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
            val span = size.span
            val plate = test.place(origin,WorkKind.DIVING_PLATFORM,size,face)
            val cycle = plate.cycle
            for (ticks in listOf(1,7,10,15,19,20,21,30,85)) {
                cycle.restore(cycle.capacity,0,0,0)
                rider.forward(true,ticks)
                val target = checkNotNull(DivingPlatform.target(rider))
                check(target.feet == Vec3.atBottomCenterOf(root.above()).relative(face, (span - 1) * .5))
                check(target.yaw == face.toYRot())
                rider.forward(false)
                check(DivingPlatform.target(rider) == null)
                rider.checkImpulse(face,span,ticks)
                rider.deltaMovement = Vec3.ZERO
                check(cycle.phase == Phase.DUMP)
            }
            test.level.removeBlock(root,false)
            for (x in -1..1) for (z in -1..1)
                test.level.setBlock(root.offset(x,0,z),Blocks.AIR.defaultBlockState(),FLAGS)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving", skyAccess = true)
    fun microImpulseAndUnarmedCopy(test: GameTestHelper) {
        val root = test.absolutePos(origin)
        test.setBlock(origin,MicroRegistry.block.get())
        val host = test.level.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.grid.put(22,MicroPartDef.DIVING_PLATFORM.word(MicroFace.W)))
        host.structureChanged()
        val plate = checkNotNull(host.grid[22])
        plate.water = 125
        test.pool(origin.west(),Direction.WEST,4)
        val guest = test.guest(Vec3.atBottomCenterOf(root.above()))
        guest.setItemInHand(MAIN_HAND,ItemStack(Items.STICK))
        guest.forward(true)
        check(plate.dive?.start == test.level.gameTime) { "Micro plate did not arm" }
        val target = checkNotNull(DivingPlatform.target(guest))
        check(target.feet == Vec3.atBottomCenterOf(root.above()) && target.yaw == Direction.WEST.toYRot())
        val grid = host.grid
        val saved = MicroGrid.restore(grid.occupied,grid.parts(),grid.water(),grid.aux())
        check(saved?.get(22)?.dive == null && saved?.get(22)?.water == 125)
        test.runAfterDelay(22) {
            check(test.level.getBlockEntity(root) === host && host.grid[22] === plate) { "Pool displaced the micro host" }
            check(!test.level.getBlockState(root).canBeReplaced(Fluids.WATER))
            guest.forward(false)
            guest.checkImpulse(Direction.WEST,0,22)
            check(plate.phase == BucketPhase.DUMP && plate.dive?.start == null) { "Micro plate did not discharge" }
        }
        test.runAfterDelay(27) {
            check(host.signal() == 15 && host.analog() in 1..14)
            check(plate.path.isNotEmpty() && plate.content == PlainWater)
        }
        test.runAfterDelay(39) {
            check(plate.water == 0 && host.signal() == 0 && host.analog() == 0)
            test.succeed()
        }
    }

    /** Put the collector two cells ahead within the same block. The next block
     * remains entirely water, leaving every lane of the landing pool unobstructed. */
    @JvmStatic
    @GameTest(template = "dive_loop", batch = "diving", skyAccess = true, timeoutTicks = 140)
    fun oneBalloonKeepsTwoDivesRunning(test: GameTestHelper) {
        val world = test.level
        // The structure starts one block above the GameTest marker.
        val root = test.absolutePos(BlockPos(2,3,7))
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        val drain = checkNotNull(host.grid[19])
        val pump = checkNotNull(host.grid[14])
        val plate = checkNotNull(host.grid[25])
        check(plate.part == MicroPartDef.DIVING_PLATFORM && drain.part == MicroPartDef.RETURN_DRAIN &&
            pump.part == MicroPartDef.BRASS_PUMP && host.grid.water().sum() == 0) { "Unexpected device or stored water in dive_loop" }
        val bill = ItemRequirement.of(host.blockState,host).requiredItems
        fun cost(part: MicroPartDef) = bill.single { it.stack.`is`(MicroRegistry.itemsByPart.getValue(part).get()) }.stack.count
        check(bill.size == 4 && cost(MicroPartDef.COPPER_PIPE) == 4 &&
            cost(drain.part) == 1 && cost(pump.part) == 1 && cost(plate.part) == 1) { "Unexpected material list for dive_loop" }
        val staff = test.makeMockPlayer(GameType.SURVIVAL).apply { abilities.mayBuild = true }
        fun power(on: Boolean) {
            // Power through the tile. A lever on the inner rim would wash away.
            val lever = root.east(2)
            val hit = BlockHitResult(Vec3.atCenterOf(lever),Direction.EAST,lever,false)
            check(world.getBlockState(lever).useWithoutItem(world,staff,hit).consumesAction()) {
                "Missing lever on the dry face of the wall"
            }
            check(world.getBlockState(lever).getValue(POWERED) == on) { "Lever did not switch to $on" }
        }
        fun lamp(on: Boolean) = check(world.getBlockState(root.west()).getValue(LIT) == on) {
            "Lamp did not switch to $on at ${world.gameTime}, signal=${host.signal()}, pump=${pump.power}"
        }

        val foot = Vec3.atLowerCornerOf(root).add(.5,1.0,5.0/6)
        val visitor = test.guest(foot)
        val target = foot.add(0.0,0.0,-2.0/3)
        test.runAfterDelay(4) {
            staff.setPos(target)
            staff.setOnGround(true)
            staff.xRot = 90f
            staff.setItemInHand(MAIN_HAND,ItemStack(ModItems.WATER_BALLOON))
            check(ModItems.WATER_BALLOON.use(world,staff,MAIN_HAND).result.consumesAction()) { "Failed to throw the balloon" }
            check(staff.mainHandItem.isEmpty) { "Throw did not consume the balloon" }
        }
        fun charged() = check(plate.water == 125 && plate.phase == BucketPhase.FILL) { "Pump failed to refill the plate" }
        fun arm() {
            visitor.forward(true)
            check(plate.dive?.start == world.gameTime) { "Full deck did not arm" }
        }
        fun launch() {
            visitor.forward(false)
            visitor.checkImpulse(Direction.NORTH,0,12)
            check(plate.phase == BucketPhase.DUMP) { "Deck did not start draining" }
            visitor.deltaMovement = Vec3.ZERO
        }
        for (tick in 11L..124L) test.runAfterDelay(tick) {
            check(host.grid.water().sum() == 125 && plate.spilled == 0L) { "Lost or duplicated a charge at tick $tick" }
        }
        test.runAfterDelay(9) {
            for (p in BlockPos.betweenClosed(root.offset(-1,-1,-5),root.offset(1,0,-1))) {
                val source = world.getBlockState(p)
                check(source.`is`(Blocks.WATER) && source.fluidState.isSource) { "Incomplete landing pool at $p" }
            }
            check(drain.water == 125 && drain.splashedIn == 125L && pump.throughput == 0L) {
                "Expected one balloon in the drain, ${drain.water} stored, ${drain.splashedIn} received, ${pump.throughput} pumped"
            }
            staff.setPos(Vec3.atCenterOf(root.east().south().above()))
            visitor.forward(true)
            visitor.forward(false)
            check(visitor.deltaMovement == Vec3.ZERO && plate.dive?.start == null) { "A dry plate launched a rider" }
            power(true)
        }
        test.runAfterDelay(31) {
            charged()
            power(false)
            arm()
        }
        test.runAfterDelay(43) { launch() }
        test.runAfterDelay(47) { lamp(true) }
        test.runAfterDelay(57) {
            check(host.signal() == 0) { "Stopped deck is still powered" }
            check(plate.water == 0 && drain.water == 125 && pump.throughput == 125L) {
                "Drain failed to catch the discharge while stopped"
            }
            visitor.forward(true)
            visitor.forward(false)
            check(visitor.deltaMovement == Vec3.ZERO && plate.dive?.start == null) { "A dry plate launched a rider" }
            power(true)
        }
        // Vanilla lamps turn off four ticks after losing the signal.
        test.runAfterDelay(62) { lamp(false) }
        test.runAfterDelay(83) {
            charged()
            check(pump.throughput == 250L) { "Expected two charges through the pump" }
            arm()
        }
        test.runAfterDelay(95) { launch() }
        test.runAfterDelay(99) { lamp(true) }
        test.runAfterDelay(125) {
            charged()
            lamp(false)
            check(plate.throughput == 250L && plate.spilled == 0L && pump.throughput == 375L) {
                "Two dives should recycle two full charges"
            }
            check(host.grid.water().sum() == 125 && drain.splashedIn == 125L) { "Balloon did not supply exactly one charge" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "diving", skyAccess = true)
    fun everyMicroCellCanLaunch(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(origin)
        test.setBlock(origin,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        val rider = test.guest(Vec3.atBottomCenterOf(root.above()))
        for (i in 0..26) {
            val face = MicroFace.entries[i%4]
            val foot = Vec3(root.x+(i%3+.5)/3,root.y+(i/9+1)/3.0,root.z+(i/3%3+.5)/3)
            rider.setPos(foot)
            check(host.grid.put(i,MicroPartDef.DIVING_PLATFORM.word(face)))
            host.structureChanged()
            val cell = checkNotNull(host.grid[i])
            cell.water = 125
            rider.forward(true,32)
            check(cell.dive?.start != null) { "Cannot charge cell $i" }
            rider.forward(false)
            rider.checkImpulse(face.direction,0,32)
            check(cell.phase == BucketPhase.DUMP)
            host.grid.remove(i)
            rider.deltaMovement = Vec3.ZERO
        }
        test.succeed()
    }
}
