package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.redstone.analogLever.AnalogLeverBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST_REDSTONE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST_REDSTONE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH_REDSTONE
import net.minecraft.world.level.block.state.properties.RedstoneSide
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FixtureGameTests {
    private val centre = BlockPos(9,1,9)

    internal fun GameTestHelper.place(pos: BlockPos, kind: WorkKind, size: WorkSize = WorkSize.MEDIUM,
                                     face: Direction = Direction.NORTH): ParkworkMachine {
        val holder = ParkworkRegistry.facilities.getValue(WorkSpec(kind,size))
        val block = holder.get()
        val state = block.defaultBlockState().setValue(HORIZONTAL_FACING,face)
        val at = absolutePos(pos)
        if (block.spec.expandable) {
            // Expanded drains include per-tile receivers created by the BlockItem.
            check(SpillwayTransaction.place(level,at) { level.setBlockAndUpdate(at,state) }) { "No $kind $size at $pos" }
        } else check(level.setBlockAndUpdate(at,state)) { "No $kind $size at $pos" }
        block.setPlacedBy(level,at,state,null,ItemStack(block))
        check(block.intact(level,at))
        return checkNotNull(level.machine(at))
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun fixtureCatalog(test: GameTestHelper) {
        val level = test.level
        fun craft(id: ResourceLocation,item: Item) {
            val r = level.recipeManager.byKey(id).orElseThrow().value()
            val ingredients = r.ingredients.map { it.items.firstOrNull() ?: ItemStack.EMPTY }.toMutableList()
            // Medium recipes are 3x3. Shapeless micro recipes may occupy any free cells.
            while (ingredients.size < 9) ingredients.add(ItemStack.EMPTY)
            val grid = CraftingInput.of(3,3,ingredients)
            val selected = level.recipeManager.getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow()
            check(selected.id == id) { "Recipe collision at $id with ${selected.id}" }
            val crafted = selected.value().assemble(grid,level.registryAccess())
            check(crafted.`is`(item) && crafted.count == 1)
        }
        for (part in MicroPartDef.entries.filter { it.fixture != null }) {
            val holder = MicroRegistry.itemsByPart.getValue(part)
            craft(holder.id,holder.get())
        }
        for (spec in WorkSpec.all.filter { it.kind.fixture != null }) {
            val holder = ParkworkRegistry.itemsBySpec.getValue(spec)
            craft(holder.id,holder.get())
            val root = test.absolutePos(centre)
            val machine = test.place(centre,spec.kind,spec.size)
            val inlet = if (spec.kind.fixture?.topInlet == true) Direction.UP else Direction.DOWN
            val port = checkNotNull(level.getCapability(Capabilities.FluidHandler.BLOCK,root,inlet))
            check(port === machine && level.getCapability(Capabilities.FluidHandler.BLOCK,root,inlet.opposite) == null)
            check(port.fill(FluidStack(Fluids.LAVA,600),FluidAction.EXECUTE) == 0)
            val accepted = minOf(600,spec.capacity)
            check(port.fill(FluidStack(Fluids.WATER,600),FluidAction.SIMULATE) == accepted && machine.cycle.water == 0)
            check(port.fill(FluidStack(Fluids.WATER,600),FluidAction.EXECUTE) == accepted)
            level.removeBlock(root,false)
            check(spec.cells.all { level.isEmptyBlock(root.plusCell(it)) })
            check(port.fill(FluidStack(Fluids.WATER,10),FluidAction.EXECUTE) == 0)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun fixtureFrames(test: GameTestHelper) {
        val level = test.level
        val root = test.absolutePos(centre)
        val source = test.place(centre,SWITCH_SPOUT,WorkSize.JUMBO)
        val host = level.getBlockState(root)
        val block = host.block as ParkworkBlock
        val frame = root.south()
        val frameState = level.getBlockState(frame)
        check(frameState.block is FixtureFrame && frameState.getCollisionShape(level,frame).isEmpty)
        check(!level.getBlockState(root.west()).getCollisionShape(level,root.west()).isEmpty)
        check(!frameState.isSuffocating(level,frame))
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        val hit = BlockHitResult(Vec3.atCenterOf(root),Direction.UP,root,false)
        val action = UseOnContext(guest,InteractionHand.MAIN_HAND,hit)
        val rider = checkNotNull(EntityType.PIG.create(level))
        rider.setPos(Vec3.atBottomCenterOf(frame))
        check(level.addFreshEntity(rider))
        try {
            check(block.onWrenched(host,action) == InteractionResult.FAIL)
            check(level.getBlockState(root) === host && source.spec.size == WorkSize.JUMBO)
        } finally { rider.discard() }
        check(block.onWrenched(host,action).consumesAction())
        check(level.getBlockState(root).getValue(HORIZONTAL_FACING) == Direction.EAST)
        check(!frameState.getCollisionShape(level,frame).isEmpty)
        check(level.getBlockState(root.west()).getCollisionShape(level,root.west()).isEmpty)
        check(level.removeBlock(frame,false) && level.isEmptyBlock(root))
        check(source.spec.cells.all { level.isEmptyBlock(root.plusCell(it)) })
        test.place(centre,TIPPING_BUCKET,WorkSize.JUMBO)
        check(level.getBlockState(frame).block === ParkworkRegistry.proxy.get())
        check(!level.getBlockState(frame).getCollisionShape(level,frame).isEmpty)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun fixtureWalkways(test: GameTestHelper) {
        val world = test.level
        val top = centre.above(2)
        val root = test.absolutePos(top)
        val axis = Vec3.atBottomCenterOf(root)
        for (size in WorkSize.entries) {
            test.place(top,DRENCH_TANK,size)
            // A visitor on a raised deck can clear the latched door. The
            // old swing envelope blocked the head before it touched the lid.
            val visitor = AABB.ofSize(axis.add(.0,-.82,.0),.6,1.8,.6)
            check(world.noCollision(visitor)) { "Air wall beneath $size tank" }
            check(!world.noCollision(visitor.move(.0,.12,.0)))
            world.removeBlock(root,false)
            val n = size.span
            test.place(top,ROCKING_TROUGH,size)
            val passage = AABB.ofSize(axis.add(.0,.25,3*n/16.0),.1,.1,.08)
            check(world.noCollision(passage)) { "Filled gap between $size bearings" }
            check(!world.noCollision(passage.move(.0,.0,2*n/16.0)))
            world.removeBlock(root,false)
            test.place(top,PULSE_GEYSER,size)
            val recess = AABB.ofSize(axis.add((7.5*n-.4)/16,.375,.0),.025,.2,.5)
            check(world.noCollision(recess)) { "Blocked casing recess on $size geyser" }
            check(!world.noCollision(recess.move(-.06,.0,.0)))
            world.removeBlock(root,false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microFixtureClearance(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(centre)
        test.setBlock(centre,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.install(mapOf(13 to MicroPartDef.TIMED_CURTAIN.word(MicroFace.N))))
        val origin = Vec3.atLowerCornerOf(root)
        val outline = host.shape()
        val before = host.collisionShape()
        check(before === host.collisionShape())
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        guest.setPos(Vec3.atBottomCenterOf(root.south(2)))
        val wrench = AllItems.WRENCH.asStack()
        guest.setItemInHand(InteractionHand.MAIN_HAND,wrench)
        val hit = BlockHitResult(origin.add(.5,.5,2.0/3),Direction.SOUTH,root,false)
        check(MicroEdit.selected(hit,host) == 13)
        val bird = checkNotNull(EntityType.CHICKEN.create(world))
        bird.setPos(origin.add(.5,.47,.81))
        val gap = bird.boundingBox
        check(world.noCollision(gap)) { "Empty micro space blocked before turning" }
        check(world.addFreshEntity(bird))
        try {
            check(MicroEdit.tryEdit(guest,hit,wrench,true,false) == InteractionResult.FAIL) { "Turned through a living entity" }
            check(host.grid[13]?.face == MicroFace.N && host.collisionShape() === before)
        } finally { bird.discard() }
        check(MicroEdit.tryEdit(guest,hit,wrench,true,false).consumesAction())
        check(host.grid[13]?.face == MicroFace.E && host.collisionShape() !== before)
        check(!world.noCollision(gap) && host.shape() === outline)
        check(MicroEdit.selected(hit,host) == 13)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun catchFromAnySide(test: GameTestHelper) {
        val level = test.level
        // All four approaches to both new receiving profiles, with no
        // imaginary full cube under the actual hopper or selector.
        for (size in WorkSize.entries) for (kind in listOf(BRIDGE_SPOUT,SWITCH_SPOUT)) {
            val src = test.place(centre,BRIDGE_SPOUT,size)
            val end = centre.north(2+size.span)
            for (facing in Direction.Plane.HORIZONTAL) {
                val receiver = test.place(end,kind,size,facing)
                val q = src.spec.rate
                check(src.collectFall(q) == q)
                src.tick(level)
                check(receiver.cycle.water == q && src.cycle.water == 0) { "Missed $kind $size $facing" }
                level.removeBlock(test.absolutePos(end),false)
            }
            level.removeBlock(test.absolutePos(centre),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun bridgeArcs(test: GameTestHelper) {
        val level = test.level
        for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
            val src = test.place(centre,BRIDGE_SPOUT,size,face)
            val end = centre.relative(face,2+size.span)
            val receiver = test.place(end,TIPPING_BUCKET)
            val q = src.spec.rate
            check(src.collectFall(q*2) == q*2)
            src.tick(level)
            check(receiver.cycle.water == q && src.cycle.water == q) { "Missed receiver at $size $face: ${src.ends.toList()}" }
            val wall = end.above()
            test.setBlock(wall,Blocks.STONE)
            src.tick(level)
            check(receiver.cycle.water == q && src.cycle.water == 0)
            for (pos in listOf(wall,end,centre)) level.removeBlock(test.absolutePos(pos),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun fixtureStartsAtChunkEdge(test: GameTestHelper) {
        val level = test.level
        val base = test.absolutePos(BlockPos(2, 2, 2))
        val z = base.z shr 4
        fun loaded(x: Int) = level.chunkSource.hasChunk(x, z)
        val start = base.x shr 4
        val edge = (start downTo start - 256).first { loaded(it) && !loaded(it - 1) }
        val pos = BlockPos(edge shl 4, base.y, base.z)
        // The nozzle is exactly on the western boundary and points east.
        // Vanilla begins its clip in the still-unloaded chunk behind it.
        val jet = Jet(-8.0, 13.0, 0.0, 3.0, 2.0, 0.0, 1.5)
        val rays = ParkworkFlow.Flights(pos, Direction.NORTH, level.minBuildHeight, listOf(jet))
        repeat(2) {
            val path = rays.trace(level, 0)
            check(path.unloaded && path.stop == 0 && path.hit == null)
            check(!loaded(edge - 1))
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun fixtureLiveObstacles(test: GameTestHelper) {
        val level = test.level
        val face = Direction.NORTH
        val top = centre.above(4)
        val pos = test.absolutePos(top)
        val jets = WorkSpec(TIMED_CURTAIN,WorkSize.MEDIUM).jets
        val rays = ParkworkFlow.Flights(pos,face,level.minBuildHeight,jets)
        val trough = test.place(centre,FLUME)
        fun sample(): Int {
            val cold = ParkworkFlow.trace(level,pos,face,jets[1])
            val live = rays.trace(level,1)
            check(live.stop == cold.stop && live.stop < 0)
            check(live.hit?.location == cold.hit?.location && live.hit?.blockPos == cold.hit?.blockPos)
            return -live.stop
        }
        val empty = sample()
        val amount = trough.cycle.capacity
        check(trough.collectFall(amount) == amount)
        val full = sample()
        check(full < empty)
        test.setBlock(top.below(),Blocks.STONE)
        check(sample() < full)
        test.setBlock(top.below(),Blocks.AIR)
        check(sample() == full)
        test.setBlock(top.below(2),Blocks.WATER)
        check(sample() < full)
        test.setBlock(top.below(2),Blocks.AIR)
        check(sample() == full)
        check(trough.cycle.take(amount,true) == amount && sample() == empty)

        // Turning a live spout changes the world path without replacing
        // the tank. A wall on its previous approach cannot mask the turn.
        val start = centre.south(4)
        val source = test.place(start,BRIDGE_SPOUT)
        val before = test.place(start.north(3),RETURN_DRAIN)
        val after = test.place(start.east(3),RETURN_DRAIN)
        val q = source.spec.rate
        check(source.collectFall(q*2) == q*2)
        source.tick(level)
        check(before.cycle.water == q && after.cycle.water == 0)
        test.setBlock(start.north(3).above(),Blocks.STONE)
        val root = test.absolutePos(start)
        val turned = level.getBlockState(root).setValue(HORIZONTAL_FACING,Direction.EAST)
        check(level.setBlockAndUpdate(root,turned) && level.machine(root) === source)
        source.tick(level)
        check(before.cycle.water == q && after.cycle.water == q && source.cycle.water == 0)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun switchRedstone(test: GameTestHelper) {
        for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
            val src = test.place(centre,SWITCH_SPOUT,size,face)
            val left = centre.relative(face.counterClockWise,size.span+1)
            val right = centre.relative(face.clockWise,size.span+1)
            val power = centre.relative(face.opposite,if (size.span == 1) 1 else 2)
            val blue = test.place(left,TIPPING_BUCKET)
            val red = test.place(right,TIPPING_BUCKET)
            val q = src.spec.rate
            check(src.collectFall(q*3) == q*3)
            src.tick(test.level)
            check(blue.cycle.water == q && red.cycle.water == 0 && src.signal == 0)
            test.setBlock(power,Blocks.REDSTONE_BLOCK)
            src.tick(test.level)
            check(src.ends[0] == 0 && src.ends[1] < 0 && red.cycle.water == q && blue.cycle.water == q)
            test.setBlock(power,Blocks.AIR)
            src.tick(test.level)
            check(src.ends[0] < 0 && src.ends[1] == 0)
            check(blue.cycle.water == q*2 && red.cycle.water == q)
            for (pos in listOf(left,right,centre)) test.level.removeBlock(test.absolutePos(pos),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun geyserLaunch(test: GameTestHelper) {
        val world = test.level
        val source = test.place(centre,PULSE_GEYSER)
        val rider = checkNotNull(EntityType.PIG.create(world))
        rider.setPos(Vec3.atBottomCenterOf(test.absolutePos(centre.above())))
        check(world.addFreshEntity(rider))
        try {
            source.cycle.fill(999,true)
            source.tick(world)
            check(source.signal == 0 && source.cycle.water == 999 && rider.deltaMovement.y == 0.0)
            source.cycle.fill(1,true)
            source.tick(world)
            check(source.signal == 15 && rider.deltaMovement.y > .5)
            rider.deltaMovement = Vec3.ZERO
            repeat(5) { source.tick(world) }
            check(source.signal == 15 && source.cycle.water == 0 && rider.deltaMovement == Vec3.ZERO)
            source.tick(world)
            check(source.signal == 0 && source.ends.isEmpty())
            rider.isShiftKeyDown = true
            source.cycle.fill(1000,true)
            source.tick(world)
            check(source.signal == 15 && rider.deltaMovement == Vec3.ZERO)
        } finally { rider.discard() }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun sprinklerMeter(test: GameTestHelper) {
        val source = test.place(centre,INDEX_SPRINKLER)
        val cups = Direction.Plane.HORIZONTAL.map { test.place(centre.relative(it,2),TIPPING_BUCKET) }
        check(source.fill(FluidStack(Fluids.WATER,1000),FluidAction.EXECUTE) == 1000)
        test.runAfterDelay(43) {
            check(cups.all { it.cycle.water == 250 } && source.cycle.water == 0) { cups.map { it.cycle.water } }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun drenchTanks(test: GameTestHelper) {
        val level = test.level
        val at = centre.above(4)
        val target = Vec3.atCenterOf(test.absolutePos(at)).add(.0,1.25/16,.0)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        fun impact(face: Direction, side: Double = 0.0) {
            val aim = target.relative(face.clockWise,side)
            val hit = level.clip(ClipContext(aim.relative(face,3.0),aim,
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(hit.type == net.minecraft.world.phys.HitResult.Type.BLOCK)
            ParkSplash.burst(level,guest,hit.location,hit)
        }
        for (size in WorkSize.entries) for (f in Direction.Plane.HORIZONTAL) {
            val tank = test.place(at,DRENCH_TANK,size,f)
            val receiver = test.place(centre,TIPPING_BUCKET,size)
            val capacity = tank.spec.capacity
            tank.cycle.fill(capacity-1,true)
            impact(f)
            tank.tick(level)
            check(tank.cycle.water == capacity-1 && tank.ends.isEmpty())
            tank.cycle.fill(1,true)
            impact(f.opposite)
            impact(f,.375)
            tank.tick(level)
            check(tank.cycle.water == capacity && tank.analog == 15 && tank.signal == 0)
            impact(f)
            check(tank.cycle.phase == Phase.DUMP) { "Did not open $size hatch facing $f" }
            repeat(12) { tick ->
                if (tick == 3) impact(f)
                check(tank.cycle.fill(999,true) == 0)
                tank.tick(level)
                check(tank.signal == 15 && tank.ends.size == 2*size.span+1 && tank.ends.all { it < 0 })
                check(tank.cycle.water+receiver.cycle.water == capacity)
            }
            tank.tick(level)
            check(tank.signal == 0 && tank.ends.isEmpty() && receiver.cycle.water == capacity)
            check(tank.cycle.fill(1,true) == 1 && tank.cycle.phase == Phase.FILL)
            for (p in listOf(at,centre)) level.removeBlock(test.absolutePos(p),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun drenchBlaster(test: GameTestHelper) {
        val level = test.level
        val pos = centre.above(2)
        val target = test.place(pos,DRENCH_TANK,WorkSize.LARGE)
        val block = test.absolutePos(pos)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(block.x+.5,block.y+.55-eyeHeight,block.z-4.0)
            yRot = 0f
            xRot = 0f
        }
        target.cycle.fill(4000,true)
        val wall = pos.north(2)
        test.setBlock(wall,Blocks.GLASS)
        ParkSplash.shoot(level,guest,1.0,25)
        check(target.cycle.phase == Phase.FILL)
        test.setBlock(wall,Blocks.AIR)
        ParkSplash.shoot(level,guest,1.0,25)
        check(target.cycle.phase == Phase.DUMP && target.cycle.water == 4000)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microDrenchTank(test: GameTestHelper) {
        fun host(pos: BlockPos): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            return test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        }
        val at = centre.above()
        val upper = host(at)
        val lower = host(centre)
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        for (slot in listOf(13,14)) {
            check(upper.grid.put(slot,MicroPartDef.DRENCH_TANK.word(MicroFace.N)))
            upper.grid[slot]!!.water = 250
        }
        check(lower.grid.put(13,MicroPartDef.RETURN_DRAIN.word(MicroFace.N)))
        lower.structureChanged()
        upper.structureChanged()
        val tank = upper.grid[13]!!
        val water = lower.grid[13]!!
        test.runAfterDelay(5) {
            check(tank.water == 250 && tank.phase == BucketPhase.FILL && upper.analog() == 15)
            val aim = Vec3.atCenterOf(test.absolutePos(at))
            val hit = test.level.clip(ClipContext(aim.relative(Direction.NORTH,2.0),aim,
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            ParkSplash.burst(test.level,guest,hit.location,hit)
            check(tank.phase == BucketPhase.DUMP && upper.grid[14]!!.phase == BucketPhase.FILL)
        }
        test.runAfterDelay(10) {
            check(water.water in 1..249 && upper.signal() == 15 && tank.water+water.water == 250)
        }
        test.runAfterDelay(20) {
            check(tank.phase == BucketPhase.FILL && tank.water == 0 && water.water == 250)
            check(upper.signal() == 0 && upper.grid[14]!!.water == 250)
            val centre = Vec3.atCenterOf(test.absolutePos(at)).add(1.0/3,.0,.0)
            val hit = test.level.clip(ClipContext(centre.relative(Direction.NORTH,2.0),centre,
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,guest))
            check(hit.blockPos == upper.blockPos && hit.location.z > centre.z-1.0/6)
            ParkSplash.burst(test.level,guest,hit.location,hit)
            check(upper.grid[14]!!.phase == BucketPhase.DUMP && tank.phase == BucketPhase.FILL)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun surfLaunch(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(centre)
        val rider = checkNotNull(EntityType.PIG.create(world))
        rider.setPos(Vec3.atBottomCenterOf(root.above()))
        rider.setOnGround(true)
        check(world.addFreshEntity(rider))
        fun step() {
            val state = world.getBlockState(root)
            state.block.stepOn(world,root,state,rider)
        }
        try {
            for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
                val pad = test.place(centre,SURF_PAD,size,face)
                val drainPos = centre.relative(face,2+size.span)
                val drain = test.place(drainPos,TIPPING_BUCKET,size)
                val capacity = pad.cycle.capacity
                rider.deltaMovement = Vec3.ZERO
                pad.cycle.fill(capacity,true)
                pad.tick(world)
                check(pad.signal == 0 && pad.cycle.water == capacity)
                rider.isShiftKeyDown = true
                step()
                check(pad.cycle.phase == Phase.FILL)
                rider.isShiftKeyDown = false
                step()
                check(pad.cycle.phase == Phase.DUMP && rider.deltaMovement == Vec3.ZERO)
                pad.tick(world)
                val motion = rider.deltaMovement
                check(motion.x*face.stepX+motion.z*face.stepZ > .5 && motion.y in .1.. .21) {
                    "No wave at $size $face, motion $motion"
                }
                check(pad.signal == 15 && pad.cycle.surfPress == null)
                rider.deltaMovement = Vec3.ZERO
                repeat(9) { pad.tick(world) }
                check(rider.deltaMovement == Vec3.ZERO && drain.cycle.water == capacity)
                val obstruction = centre.above().relative(face)
                test.setBlock(obstruction,Blocks.STONE)
                pad.cycle.fill(capacity,true)
                step()
                pad.tick(world)
                check(rider.deltaMovement == Vec3.ZERO) { "Pushed through a wall at $size $face" }
                for (p in listOf(obstruction,drainPos,centre)) world.removeBlock(test.absolutePos(p),false)
            }
        } finally { rider.discard() }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microSurfLaunch(test: GameTestHelper) {
        val world = test.level
        fun host(pos: BlockPos, part: MicroPartDef): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            val be = world.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
            check(be.grid.put(22,part.word(MicroFace.S)))
            be.structureChanged()
            return be
        }
        val at = test.absolutePos(centre)
        val pad = host(centre,MicroPartDef.SURF_PAD).grid[22]!!
        val drain = host(centre.south(),MicroPartDef.RETURN_DRAIN).grid[22]!!
        val rider = checkNotNull(EntityType.PIG.create(world))
        rider.setPos(Vec3.atBottomCenterOf(at.above()))
        rider.setOnGround(true)
        check(world.addFreshEntity(rider))
        pad.water = 125
        val state = world.getBlockState(at)
        state.block.stepOn(world,at,state,rider)
        check(pad.phase == BucketPhase.DUMP && pad.surfPress?.rider == rider.uuid)
        // Another visitor cannot inherit a launch after its initiator leaves.
        rider.discard()
        test.runAfterDelay(15) {
            check(pad.surfPress == null && pad.water == 0 && drain.water == 125)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun sprayRingDistribution(test: GameTestHelper) {
        val level = test.level
        val top = centre.above(2)
        for (size in WorkSize.entries) {
            val n = size.span
            val trays = buildMap {
                for (x in -1..1) for (z in -1..1) {
                    val pos = centre.offset(x*n,0,z*n)
                    put(pos,test.place(pos,RETURN_DRAIN))
                }
            }
            val control = top.west(if (n == 1) 1 else 2)
            test.setBlock(control.west(),Blocks.STONE)
            for (face in Direction.Plane.HORIZONTAL) {
                val ring = test.place(top,SPRAY_RING,size,face)
                test.setBlock(control,AllBlocks.ANALOG_LEVER.getDefaultState()
                    .setValue(ATTACH_FACE,AttachFace.WALL).setValue(HORIZONTAL_FACING,Direction.EAST))
                val lever = level.getBlockEntity(test.absolutePos(control)) as AnalogLeverBlockEntity
                val volume = ring.cycle.capacity
                check(ring.fill(FluidStack(Fluids.WATER,volume),FluidAction.EXECUTE) == volume)
                for (power in 0..15) {
                    if (power > 0) lever.changeState(false)
                    val before = trays.mapValues { it.value.cycle.water }
                    val charged = ring.cycle.water
                    ring.tick(level)
                    val count = (power+1)/2
                    check(ring.cycle.water == charged-count*4*n && ring.signal == 0) { "Bad charge at $size $face $power" }
                    val expected = mutableSetOf<BlockPos>()
                    for (i in 0 until count) {
                        val slot = (level.gameTime.floorDiv(12L).toInt()+i) and 7
                        val jet = ring.spec.jets[slot]
                        val hit = ParkworkFlow.point(jet,3.0,face)
                        expected.add(centre.offset(BlockPos.containing(hit.x,0.0,hit.z)))
                        check(ring.ends[slot] < 0) { "Missed $size $face $slot" }
                    }
                    check(centre !in expected && expected.size == count && ring.ends.count { it != 0 } == count)
                    for ((pos,tray) in trays) {
                        val extra = tray.cycle.water-before.getValue(pos)
                        check(extra == if (pos in expected) 4*n else 0) { "$size $face at $power sent $extra to $pos" }
                    }
                }
                val wall = centre.north(n).above()
                test.setBlock(wall,Blocks.STONE)
                val before = trays.values.sumOf { it.cycle.water }
                ring.tick(level)
                check(trays.values.sumOf { it.cycle.water }-before == 7*4*n) { "Wall did not stop exactly one $size jet" }
                for (pos in listOf(wall,control,top)) level.removeBlock(test.absolutePos(pos),false)
            }
            for (pos in trays.keys+control.west()) level.removeBlock(test.absolutePos(pos),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun sprayRingWalkway(test: GameTestHelper) {
        val level = test.level
        val top = centre.above(3)
        val ring = test.place(top,SPRAY_RING)
        val trays = buildList {
            for (x in -1..1) for (z in -1..1) if (x != 0 || z != 0) add(test.place(centre.offset(x,0,z),RETURN_DRAIN))
        }
        test.setBlock(centre,Blocks.STONE)
        test.setBlock(top.above(),Blocks.REDSTONE_BLOCK)
        val walker = Vec3.atBottomCenterOf(test.absolutePos(centre.above()))
        val body = AABB.ofSize(walker.add(.0,.9,.0),.6,1.8,.6)
        check(level.noCollision(body)) { "Dry centre has an invisible barrier" }
        check(ring.fill(FluidStack(Fluids.WATER,34),FluidAction.EXECUTE) == 34)
        ring.tick(level)
        check(trays.all { it.cycle.water == 4 }) { "Missed the walkway drains: ${trays.map { it.cycle.water }}" }
        ring.tick(level)
        check(ring.ends.count { it < 0 } == 2 && trays.sumOf { it.cycle.water } == 34)
        ring.tick(level)
        check(ring.ends.isEmpty())
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microSprayRing(test: GameTestHelper) {
        test.setBlock(centre,MicroRegistry.block.get())
        val host = test.level.getBlockEntity(test.absolutePos(centre)) as MicroWaterparkBlockEntity
        for (i in 0..8) check(host.grid.put(i,MicroPartDef.RETURN_DRAIN.word(MicroFace.S)))
        check(host.grid.put(22,MicroPartDef.SPRAY_RING.word(MicroFace.W)))
        val ring = checkNotNull(host.grid[22])
        ring.water = 96
        host.structureChanged()
        test.runAfterDelay(6) {
            check(ring.flow == 0 && ring.water == 96 && host.analog() > 0)
            test.setBlock(centre.east(),Blocks.REDSTONE_BLOCK)
        }
        test.runAfterDelay(20) {
            check(host.signal() == 0 && ring.power == 15 && ring.water == 0)
            check(ring.throughput == 96L && ring.spilled == 0L)
            for (i in 0..8) check(host.grid[i]!!.water == if (i == 4) 0 else 12) { "Missed tap $i" }
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun timedCurtain(test: GameTestHelper) {
        val level = test.level
        val upper = centre.above(3)
        for (size in WorkSize.entries) {
            val gate = test.place(upper,TIMED_CURTAIN,size)
            val basin = test.place(centre,RETURN_DRAIN,size)
            val switch = upper.east(if (size == WorkSize.MEDIUM) 1 else 2)
            val volume = gate.cycle.capacity
            val water = FluidStack(Fluids.WATER,volume)
            test.setBlock(switch,Blocks.REDSTONE_BLOCK)
            check(gate.fill(water,FluidAction.EXECUTE) == volume) { "$size did not fill" }
            gate.tick(level)
            check(gate.analog == 0 && gate.cycle.countdown == 0) { "$size fired before low" }
            test.setBlock(switch,Blocks.AIR)
            gate.tick(level)
            test.setBlock(switch,Blocks.REDSTONE_BLOCK)
            gate.tick(level)
            test.setBlock(switch,Blocks.AIR)
            repeat(60) { tick ->
                check(gate.cycle.water == volume && basin.cycle.water == 0 && gate.signal == 0) { "$size leaked at $tick" }
                check(gate.analog == 15-tick/4) { "$size at $tick gives ${gate.analog}" }
                val tag = net.minecraft.nbt.CompoundTag()
                gate.save(tag)
                gate.cycle.restore(0,0,0,0)
                gate.load(tag)
                gate.tick(level)
            }
            repeat(10) { tick ->
                if (tick > 0) gate.tick(level)
                check(gate.ends.size == 2*size.span+1 && gate.ends.all { it < 0 } && gate.analog == 0 && gate.signal == 0) {
                    "$size at $tick missed a receiver ${gate.ends.toList()}"
                }
                check(basin.cycle.water == (tick+1)*volume/10 && basin.cycle.water+gate.cycle.water == volume) {
                    "$size at $tick collected ${basin.cycle.water}, remaining ${gate.cycle.water}"
                }
            }
            for (p in listOf(upper,centre)) level.removeBlock(test.absolutePos(p),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 120)
    fun timedCurtainLine(test: GameTestHelper) {
        val first = centre.above(3).west(2)
        val switch = first.north()
        val stations = listOf(first,first.east(4)).map {
            test.setBlock(it.above(),AllBlocks.FLUID_TANK.get())
            val gate = test.place(it,TIMED_CURTAIN,face=Direction.SOUTH)
            val drain = test.place(it.below(3),RETURN_DRAIN)
            gate to drain
        }
        for (i in 1..4) {
            val pos = switch.east(i)
            test.setBlock(pos.below(),Blocks.STONE)
            val end = if (i == 4) SOUTH_REDSTONE else EAST_REDSTONE
            test.setBlock(pos,Blocks.REDSTONE_WIRE.defaultBlockState()
                .setValue(WEST_REDSTONE,RedstoneSide.SIDE).setValue(end,RedstoneSide.SIDE))
        }
        test.runAfterDelay(5) {
            for (p in listOf(first,first.east(4))) {
                val supply = checkNotNull(test.level.getCapability(Capabilities.FluidHandler.BLOCK,
                    test.absolutePos(p.above()),Direction.DOWN))
                check(supply.fill(FluidStack(Fluids.WATER,1000),FluidAction.EXECUTE) == 1000)
            }
        }
        test.runAfterDelay(26) {
            check(stations.all { it.first.cycle.water == 1000 && it.first.cycle.driveCode == 1 })
            test.setBlock(switch,Blocks.REDSTONE_BLOCK)
        }
        test.runAfterDelay(29) {
            check(stations.map { it.first.analog } == listOf(15,12))
            test.setBlock(switch,Blocks.AIR)
        }
        test.runAfterDelay(81) {
            check(stations[1].second.cycle.water in 1..999 && stations[0].second.cycle.water == 0)
        }
        test.runAfterDelay(90) {
            check(stations[1].second.cycle.water == 1000 && stations[0].second.cycle.water in 1..999)
        }
        test.runAfterDelay(98) {
            check(stations.all { it.first.cycle.water == 0 && it.second.cycle.water == 1000 })
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 120)
    fun microTimedCurtain(test: GameTestHelper) {
        fun host(pos: BlockPos, part: MicroPartDef): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            val be = test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
            check(be.grid.put(13,part.word(MicroFace.N)))
            be.structureChanged()
            return be
        }
        val upper = host(centre.above(),MicroPartDef.TIMED_CURTAIN)
        val lower = host(centre,MicroPartDef.RETURN_DRAIN)
        val gate = upper.grid[13]!!
        val drain = lower.grid[13]!!
        gate.water = 250
        val pulse = centre.above().east()
        test.runAfterDelay(8) {
            check(gate.countdown == 0 && upper.analog() == 0)
            test.setBlock(pulse,Blocks.REDSTONE_BLOCK)
        }
        test.runAfterDelay(14) {
            check(upper.analog() in 13..15 && upper.signal() == 0)
            test.setBlock(pulse,Blocks.AIR)
        }
        test.runAfterDelay(65) { check(gate.water == 250 && drain.water == 0 && upper.analog() in 1..2) }
        test.runAfterDelay(73) {
            check(gate.water in 1..249 && gate.water+drain.water == 250)
            check(upper.analog() == 0 && upper.signal() == 0)
        }
        test.runAfterDelay(85) {
            check(gate.water == 0 && drain.water == 250)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rockingTroughs(test: GameTestHelper) {
        val level = test.level
        val upper = centre.above(2)
        val root = test.absolutePos(upper)
        // A solid block at the inlet must not intercept either outlet.
        test.setBlock(upper.below(),Blocks.STONE)
        for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
            val top = test.place(upper,ROCKING_TROUGH,size,face)
            val positions = listOf(face.counterClockWise,face.clockWise).map { centre.relative(it,size.span) }
            val catchers = positions.map { test.place(it,ROCKING_TROUGH,size,face) }
            val volume = top.cycle.capacity
            for (side in 0..1) {
                check(top.collectFall(volume-1) == volume-1)
                top.tick(level)
                check(top.signal == 0 && top.cycle.water == volume-1)
                check(top.collectFall(10) == 1)
                repeat(10) { age ->
                    val tag = net.minecraft.nbt.CompoundTag()
                    top.save(tag)
                    top.cycle.restore(0,0,0,0)
                    top.load(tag)
                    check(top.cycle.tipRight == (side == 1))
                    top.tick(level)
                    check(top.signal == 15 && top.ends[side] < 0 && top.ends[1-side] == 0)
                    check(catchers[side].cycle.water == (age+1)*volume/10) { "Lost water at $size $face $age" }
                    check(top.cycle.water + catchers[side].cycle.water == volume)
                    if (age < 9) check(top.collectFall(1) == 0)
                }
                top.tick(level)
                check(top.signal == 0 && top.cycle.water == 0)
                check(top.cycle.tipRight == (side == 0))
            }
            check(catchers.all { it.cycle.water == volume })
            for (p in positions) level.removeBlock(test.absolutePos(p),false)
            level.removeBlock(root,false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun troughCascade(test: GameTestHelper) {
        val top = test.place(centre.above(4),ROCKING_TROUGH)
        val lower = listOf(-1,1).map { test.place(centre.above(2).east(it),ROCKING_TROUGH) }
        val drains = listOf(-2,0,2).map { test.place(centre.east(it),RETURN_DRAIN) }
        repeat(4) { cycle ->
            check(top.collectFall(500) == 500)
            repeat(10) {
                top.tick(test.level)
                lower.forEach { it.tick(test.level) }
                val stored = top.cycle.water + lower.sumOf { it.cycle.water } + drains.sumOf { it.cycle.water }
                check(stored == (cycle+1)*500)
            }
        }
        repeat(10) { lower.forEach { it.tick(test.level) } }
        check(drains.map { it.cycle.water } == listOf(500,1000,500))
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microTroughRelay(test: GameTestHelper) {
        fun host(pos: BlockPos): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            return test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        }
        val upper = host(centre.above())
        val lower = host(centre)
        val part = MicroPartDef.ROCKING_TROUGH.word(MicroFace.N)
        // x=1, y=4 in the two-block stack. Feed from a bottom port.
        check(upper.grid.put(13,part))
        check(upper.grid.put(4,MicroPartDef.COPPER_PIPE.word(MicroFace.U)))
        for (slot in listOf(21,23)) check(lower.grid.put(slot,part))
        check(lower.grid.put(4,MicroPartDef.RETURN_DRAIN.word(MicroFace.N)))
        val left = host(centre.west())
        val right = host(centre.east())
        check(left.grid.put(5,MicroPartDef.RETURN_DRAIN.word(MicroFace.N)))
        check(right.grid.put(3,MicroPartDef.RETURN_DRAIN.word(MicroFace.N)))
        val top = upper.grid[13]!!
        top.water = 125
        listOf(upper,lower,left,right).forEach { it.structureChanged() }
        test.runAfterDelay(7) {
            check(top.water in 1..124 && upper.signal() == 15 && lower.grid[21]!!.water > 0)
        }
        test.runAfterDelay(26) {
            check(left.grid[5]!!.water == 125 && top.tipRight && lower.grid[21]!!.tipRight)
            check(upper.signal() == 0 && lower.signal() == 0)
            top.water = 125
            upper.structureChanged()
        }
        test.runAfterDelay(54) {
            check(!top.tipRight && lower.grid[23]!!.tipRight)
            check(lower.grid[4]!!.water == 125 && right.grid[3]!!.water == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun raftArchBanks(test: GameTestHelper) {
        val level = test.level
        val at = centre.south(3)
        for (size in WorkSize.entries) {
            val src = test.place(at,RAFT_ARCH,size)
            val bank = at.north(2*size.span+3)
            val target = test.place(bank,TIPPING_BUCKET,size)
            val power = at.south(if (size == WorkSize.MEDIUM) 1 else 2)
            val q = src.spec.rate
            check(src.fill(FluidStack(Fluids.WATER,q+1),FluidAction.EXECUTE) == q+1)
            src.tick(level)
            check(src.cycle.water == q+1 && src.ends.isEmpty())
            test.setBlock(power,Blocks.REDSTONE_BLOCK)
            src.tick(level)
            check(src.signal == 0 && src.cycle.water == 1 && target.cycle.water == q)
            check(src.ends.size == size.span+1 && src.ends.all { it < 0 })
            src.tick(level)
            check(src.cycle.water == 0 && target.cycle.water == q+1)
            check(src.ends[0] < 0 && src.ends.count { it != 0 } == 1)
            test.setBlock(power,Blocks.AIR)
            for (p in listOf(at,bank)) level.removeBlock(test.absolutePos(p),false)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun raftArchSensor(test: GameTestHelper) {
        val level = test.level
        val crossing = Vec3.atBottomCenterOf(test.absolutePos(centre.north(3)))
        val boats = listOf(EntityType.BOAT,ModEntityTypes.INFLATABLE_BOAT_1X2,ModEntityTypes.INFLATABLE_BOAT_2X2)
        for (type in boats) {
            val src = test.place(centre,RAFT_ARCH)
            val boat = checkNotNull(type.create(level))
            boat.setPos(crossing)
            check(level.addFreshEntity(boat))
            try {
                src.cycle.fill(80,true)
                val motion = boat.deltaMovement
                src.tick(level)
                check(src.ends.size == 2 && src.cycle.water == 40 && src.signal == 0)
                check(boat.deltaMovement == motion)
            } finally { boat.discard() }
            level.removeBlock(test.absolutePos(centre),false)
        }
        val src = test.place(centre,RAFT_ARCH,WorkSize.LARGE)
        src.cycle.fill(4000,true)
        val pig = checkNotNull(EntityType.PIG.create(level))
        val boat = checkNotNull(EntityType.BOAT.create(level))
        pig.setPos(crossing)
        boat.setPos(crossing.add(5.0,0.0,0.0))
        boat.isNoGravity = true
        check(level.addFreshEntity(boat) && level.addFreshEntity(pig))
        test.runAfterDelay(5) {
            check(src.cycle.water == 4000 && src.ends.isEmpty())
            pig.discard()
            boat.setPos(crossing)
        }
        test.runAfterDelay(12) {
            check(src.cycle.water < 4000 && src.ends.size == 3)
            boat.discard()
        }
        test.runAfterDelay(16) { check(src.ends.size == 3) }
        test.runAfterDelay(35) {
            check(src.cycle.water > 0 && src.ends.isEmpty() && src.signal == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun microRaftArch(test: GameTestHelper) {
        fun host(p: BlockPos, index: Int, part: MicroPartDef): MicroCell {
            test.setBlock(p,MicroRegistry.block.get())
            val be = test.level.getBlockEntity(test.absolutePos(p)) as MicroWaterparkBlockEntity
            check(be.grid.put(index,part.word(MicroFace.N)))
            be.structureChanged()
            return checkNotNull(be.grid[index])
        }
        val source = host(centre,13,MicroPartDef.RAFT_ARCH)
        val drain = host(centre.north(2),16,MicroPartDef.RETURN_DRAIN)
        source.water = 100
        test.runAfterDelay(6) {
            check(source.water == 100 && source.path.isEmpty())
            val boat = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_1X2.create(test.level))
            boat.setPos(Vec3.atCenterOf(test.absolutePos(centre.north())))
            boat.isNoGravity = true
            check(test.level.addFreshEntity(boat))
            test.runAfterDelay(8) {
                check(drain.water > 0 && source.power == 15)
                boat.discard()
            }
        }
        test.runAfterDelay(24) {
            check(drain.water == 100 && source.water == 0 && source.path.isEmpty())
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun microSwitchDrive(test: GameTestHelper) {
        val at = BlockPos(2,1,2)
        fun host(pos: BlockPos): MicroWaterparkBlockEntity {
            test.setBlock(pos,MicroRegistry.block.get())
            return test.level.getBlockEntity(test.absolutePos(pos)) as MicroWaterparkBlockEntity
        }
        fun receiver(pos: BlockPos,index: Int): MicroCell {
            val be = host(pos)
            check(be.grid.put(index,MicroPartDef.RETURN_DRAIN.word(MicroFace.N)))
            be.structureChanged()
            return be.grid[index]!!
        }
        val west = receiver(at.west(),14)
        val east = receiver(at.east(),12)
        val grid = host(at)
        check(grid.grid.put(4,MicroPartDef.CREATIVE_PUMP.word(MicroFace.U)))
        grid.grid[4]!!.selected = PlainWater
        check(grid.grid.put(13,MicroPartDef.SWITCH_SPOUT.word(MicroFace.N)))
        grid.structureChanged()
        test.runAfterDelay(10) {
            check(west.water > 0 && east.water == 0) { "Bad initial outlet: ${west.water} / ${east.water}" }
            test.setBlock(at.south(),Blocks.REDSTONE_BLOCK)
        }
        test.runAfterDelay(21) {
            check(east.water > 0 && grid.grid[13]!!.power > 0)
            check(grid.grid[13]!!.throughput == west.water.toLong()+east.water)
            test.succeed()
        }
    }
}
