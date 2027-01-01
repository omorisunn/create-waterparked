package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour
import com.simibubi.create.content.redstone.analogLever.AnalogLeverBlockEntity
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.PonderPalette.*
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST_REDSTONE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST_REDSTONE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH_REDSTONE
import net.minecraft.world.level.block.state.properties.RedstoneSide
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.client.ponder.scenes.FixtureBench.Station
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*

internal fun PonderLevel.displayWater(pos: BlockPos, amount: Int) {
    val be = getBlockEntity(pos) as? SmartBlockEntity ?: return
    val tank = when (be) {
        is FluidTankBlockEntity -> be.tankInventory
        is ItemDrainBlockEntity -> be.getBehaviour(SmartFluidTankBehaviour.TYPE).primaryHandler
        else -> return
    }
    if (!be.isVirtual) be.markVirtual()
    if (tank.fluidAmount != amount)
        tank.setFluid(if (amount == 0) FluidStack.EMPTY else FluidStack(Fluids.WATER,amount))
}

internal fun Story.ringLever(pos: BlockPos, power: Int) {
    world.modifyBlockEntityNBT(util.select().position(pos),AnalogLeverBlockEntity::class.java) {
        it.putInt("State",power)
    }
    scene.effects().indicateRedstone(pos)
}

internal fun Story.waterFixtures() {
    val board = FixtureBench(lesson)
    at { board.reset() }
    if (lesson != H2) scene.scaleSceneView(.74f)
    // Open two more rows of the deck in both layers. Keep a full
    // rim at z=11 beyond the longest wave or ball return.
    if (lesson == H22 || lesson == H24 || lesson == H28) {
        for (p in BlockPos.betweenClosed(BlockPos(2,1,9),BlockPos(10,2,10)))
            world.setBlock(p.immutable(),Blocks.WATER.defaultBlockState(),false)
    }
    if (lesson == H32) {
        for (x in 2..10) for (z in 3..4) {
            world.setBlock(BlockPos(x,2,z),Blocks.SPRUCE_PLANKS.defaultBlockState(),false)
            world.setBlock(BlockPos(x,1,z),Blocks.STONE.defaultBlockState(),false)
        }
    }
    if (lesson != H30) show(BlockPos(1,1,1),BlockPos(11,2,11))
    waitFor(16)

    fun state(s: Station, face: Direction = s.face) = ParkworkRegistry.facilities.getValue(s.spec).get()
        .defaultBlockState().setValue(HORIZONTAL_FACING,face)
    fun install(s: Station, face: Direction = s.face) {
        if (s.spec.kind == RETURN_DRAIN && s.inlet.y > 2) place(s.inlet,AllBlocks.ANDESITE_CASING.get())
        world.setBlock(s.pos,state(s,face),false)
        if (s.pos.y > 2) show(s.pos)
    }
    fun tank(s: Station) {
        world.setBlock(s.inlet,AllBlocks.FLUID_TANK.getDefaultState(),false)
        if (s.inlet.y > 2 && s.spec.kind != RETURN_DRAIN) show(s.inlet)
    }
    fun fill(s: Station, amount: Int) = at { level ->
        s.supply += amount
        level.displayWater(s.inlet,s.supply)
    }
    fun run(ticks: Int, delay: Int = 0, circuit: FixtureBench = board, boat: (Int) -> AABB? = { null }) = animate(ticks,delay) { scene,t ->
        val level = scene.world
        val now = AnimationTickHolder.getTicks(level).toLong()
        circuit.tick(boat(t))
        for (s in circuit.stations) {
            val machine = level.machine(s.pos) ?: continue
            machine.receive(now,s.frame())
            if (s.spec.kind == ROCKING_TROUGH && s.pos.y == 4) {
                val light = level.getBlockState(s.inlet)
                if (light.`is`(Blocks.REDSTONE_LAMP) && light.getValue(LIT) != s.running)
                    level.setBlock(s.inlet,light.setValue(LIT,s.running),2)
            }
            level.displayWater(s.inlet,s.supply)
        }
    }
    fun splash(pos: Vec3) = scene.effects().emitParticles(pos,
        scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH,Vec3(.0,.1,.0)),.75f,16)

    when (lesson) {
        H0 -> {
            val bridge = board[BRIDGE_SPOUT]
            val valve = board[SWITCH_SPOUT]
            val (blue,red) = board.drains
            beat(bridge.inlet.center()) {
                tank(bridge)
                focus(bridge.inlet.center(),BLUE,1.04)
                fill(bridge,2400)
                waitFor(18)
                install(bridge)
                line(bridge.inlet.center(),bridge.pos.center())
            }
            beat(valve.pos.center()) {
                place(valve.inlet,AllBlocks.ANDESITE_CASING.get())
                install(valve)
                line(bridge.pos.center(),valve.pos.center())
                focus(valve.pos.center().add(.0,.3,.0),GREEN,.7)
            }
            beat(blue.pos.center()) {
                install(blue)
                install(red)
                focus(blue.pos.center(),BLUE,1.04)
                waitFor(14)
                run(40)
            }
            beat(red.pos.center()) {
                world.setBlock(valve.inlet,Blocks.REDSTONE_BLOCK.defaultBlockState(),false)
                at { valve.powered = true }
                scene.effects().indicateRedstone(valve.inlet)
                focus(red.pos.center(),RED,1.04)
                run(44)
            }
            beat(blue.inlet.center()) {
                for (drain in listOf(blue,red)) {
                    tank(drain)
                    line(drain.pos.center(),drain.inlet.center())
                }
                at { blue.collect = true; red.collect = true }
                waitFor(10)
                run(24)
            }
        }
        H1 -> {
            val rotor = board[INDEX_SPRINKLER]
            val drains = board.drains
            val pad = board[PULSE_GEYSER]
            val lamp = pad.pos.east()
            val foot = Vec3.atBottomCenterOf(pad.pos.above())
            beat(rotor.pos.center()) {
                tank(rotor)
                install(rotor,Direction.EAST)
                for (d in drains) {
                    install(d)
                    line(rotor.pos.center(),d.pos.center())
                }
            }
            beat(rotor.pos.center(),105) {
                click(rotor.pos.center().add(.0,.4,.0),AllItems.WRENCH.get())
                waitFor(16)
                // Recreate the Ponder block entity so its outlet pose follows the new state.
                world.setBlock(rotor.pos,Blocks.AIR.defaultBlockState(),false)
                world.setBlock(rotor.pos,state(rotor),false)
                fill(rotor,1000)
                run(42)
            }
            beat(pad.pos.center()) {
                tank(pad)
                install(pad)
                place(lamp,Blocks.REDSTONE_LAMP)
                fill(pad,750)
                run(14)
                focus(pad.pos.center(),BLUE,1.1)
            }
            val visitor = rider(foot)
            waitFor(12)
            fun burst(jump: Boolean) {
                fill(pad,if (jump) 250 else 1000)
                run(24)
                animate(24) { scene,_ ->
                    val old = scene.world.getBlockState(lamp)
                    if (old.`is`(Blocks.REDSTONE_LAMP) && old.getValue(LIT) != pad.running)
                        scene.world.setBlock(lamp,old.setValue(LIT,pad.running),2)
                }
                if (!jump) waitFor(12)
                splash(foot)
                scene.effects().indicateRedstone(lamp)
                // At .54 blocks/tick the pad reaches 1.97 blocks at tick seven.
                if (jump) move(visitor,foot,foot,14,arc=1.97)
            }
            beat(foot) { burst(true) }
            beat(foot) {
                click(foot,null,true)
                world.modifyEntity(visitor) { it.isShiftKeyDown = true }
                burst(false)
            }
        }
        H2 -> {
            val row = board.stations.filter { it.spec.kind == RAFT_ARCH }
            val drains = board.drains
            val centre = row[1]
            val power = centre.pos.north()
            for (z in listOf(2,7)) for (x in 2..10)
                world.setBlock(BlockPos(x,2,z),Blocks.SMOOTH_QUARTZ.defaultBlockState(),false)
            beat(centre.pos.center()) {
                for (arch in row) {
                    tank(arch)
                    install(arch)
                    fill(arch,4000)
                    waitFor(7)
                }
            }
            beat {
                focus(drains[1].pos.center(),GREEN,1.04)
                for ((i,drain) in drains.withIndex()) {
                    install(drain)
                    line(row[i].pos.center(),drain.pos.center())
                }
            }
            beat(centre.pos.center(),125) {
                val raft = boat(FixtureBench.start)
                move(raft,FixtureBench.start,FixtureBench.end,FixtureBench.TRAVEL)
                remove(raft,FixtureBench.TRAVEL+1)
                run(100) { t -> FixtureBench.boat(t) }
            }
            beat(power.center()) {
                place(power,Blocks.REDSTONE_BLOCK)
                scene.effects().indicateRedstone(power)
                at { centre.powered = true }
                run(43)
                waitFor(44)
                world.setBlock(power,Blocks.AIR.defaultBlockState(),false)
                at { centre.powered = false }
                run(2)
            }
            beat() {
                line(row[0].pos.center(),row[0].pos.south(7).center(),BLUE,68)
                line(row[2].pos.center(),row[2].pos.south(9).center(),GREEN,68)
            }
        }
        H3 -> {
            val box = board[DRENCH_TANK]
            val drain = board[RETURN_DRAIN]
            val gauge = box.pos.west()
            val target = box.pos.center().add(.0,1.25/16,6.5/16)
            val tap = target.add(.0,.0,3.5)
            fun comparator(on: Boolean) {
                world.setBlock(gauge,Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST)
                    .setValue(POWERED,on),false)
            }
            fun release() {
                splash(target)
                at { box.cycle.openHatch() }
                run(14)
                scene.effects().indicateRedstone(box.pos)
                comparator(false)
                waitFor(5)
                splash(drain.pos.center().add(.0,.45,.0))
            }
            fun pour() {
                click(box.inlet.center().add(.0,.35,.0),Items.WATER_BUCKET)
                waitFor(7)
                fill(box,1000)
                line(box.inlet.center(),box.pos.center())
                waitFor(12)
            }
            beat(box.inlet.center()) {
                install(drain)
                install(box)
                place(box.inlet,AllBlocks.ITEM_DRAIN.get())
                waitFor(16)
                pour()
            }
            beat(gauge.center()) {
                place(gauge.below(),AllBlocks.ANDESITE_CASING.get())
                comparator(false)
                show(gauge)
                run(16)
                waitFor(17)
                comparator(true)
                scene.effects().indicateRedstone(gauge)
            }
            beat(target) {
                click(tap,item("brass_water_blaster"))
                focus(target,RED,.7)
                waitFor(16)
                line(tap,target,BLUE,7)
                waitFor(6)
                release()
            }
            beat(box.inlet.center()) {
                pour()
                run(16)
                waitFor(17)
                comparator(true)
                scene.effects().indicateRedstone(gauge)
            }
            beat(drain.pos.center()) {
                val balloon = stack(tap,item("water_balloon"))
                move(balloon,tap,target,15,arc=.3)
                remove(balloon,15)
                waitFor(15)
                release()
            }
        }
        H6 -> {
            val (top,left,right) = board.stations
            val (first,middle,last) = board.drains
            beat(top.pos.center()) {
                tank(top)
                install(top)
                fill(top,2000)
                line(top.inlet.center(),top.pos.center())
                run(4)
            }
            beat(left.pos.center()) {
                for (s in listOf(left,right)) {
                    place(s.inlet,Blocks.REDSTONE_LAMP)
                    install(s)
                    line(top.pos.center(),s.pos.center())
                }
                for (s in board.drains) install(s)
            }
            beat(first.pos.center()) {
                focus(left.pos.center(),BLUE,1.04)
                run(20)
                waitFor(20)
                splash(first.pos.center().add(.0,.45,.0))
            }
            beat(right.pos.center()) {
                focus(right.pos.center(),BLUE,1.04)
                run(16)
                waitFor(16)
                scene.effects().indicateRedstone(right.inlet)
                splash(middle.pos.center().add(.0,.45,.0))
            }
            beat(middle.pos.center()) {
                run(36)
                waitFor(36)
                for (s in listOf(first,middle,last)) {
                    focus(s.pos.center(),if (s == middle) GREEN else BLUE,1.08)
                    tank(s)
                }
                at { board.drains.forEach { it.collect = true } }
                run(20)
            }
        }
        H8 -> {
            val (first,second) = board.stations
            val switch = first.pos.north()
            val gauge = first.pos.west()
            fun wire(powered: Boolean, mount: Boolean = false) {
                for (i in 1..4) {
                    val at = switch.east(i)
                    if (mount) place(at.below(),AllBlocks.ANDESITE_CASING.get())
                    val end = if (i == 4) SOUTH_REDSTONE else EAST_REDSTONE
                    val state = Blocks.REDSTONE_WIRE.defaultBlockState().setValue(WEST_REDSTONE,RedstoneSide.SIDE)
                        .setValue(end,RedstoneSide.SIDE).setValue(POWER,if (powered) 16-i else 0)
                    world.setBlock(at,state,false)
                    if (mount) show(at)
                }
            }
            fun trigger(pair: Boolean) {
                world.setBlock(switch,Blocks.REDSTONE_BLOCK.defaultBlockState(),false)
                if (!pair) show(switch) else wire(true)
                scene.effects().indicateRedstone(switch)
                at {
                    first.strength = 15
                    second.strength = if (pair) 12 else 0
                }
                run(74)
                animate(74) { scene,_ ->
                    val comparator = scene.world.getBlockState(gauge)
                    val on = first.cycle.countdown > 0
                    if (comparator.`is`(Blocks.COMPARATOR) && comparator.getValue(POWERED) != on)
                        scene.world.setBlock(gauge,comparator.setValue(POWERED,on),2)
                }
                waitFor(4)
                world.setBlock(switch,Blocks.AIR.defaultBlockState(),false)
                if (pair) wire(false)
                at { first.powered = false; second.powered = false }
                waitFor(44)
                if (pair) focus(second.pos.center(),GREEN,1.04,11)
                waitFor(12)
                focus(first.pos.center(),GREEN,1.04,11)
            }
            beat {
                for (s in listOf(first,second)) {
                    install(s)
                    tank(s)
                    fill(s,1000)
                    line(s.inlet.center(),s.pos.center())
                }
                for (s in board.drains) install(s)
                run(16)
            }
            beat {
                place(gauge.below(),AllBlocks.ANDESITE_CASING.get())
                world.setBlock(gauge,Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST),false)
                show(gauge)
                focus(gauge.center(),RED,1.04)
                trigger(false)
            }
            beat {
                fill(first,1000)
                run(16)
                wire(false,true)
                line(switch.center(),switch.east(4).center(),RED)
            }
            beat { trigger(true) }
        }
        H10 -> {
            val pad = board[SURF_PAD]
            val clock = board[TIMED_CURTAIN]
            val (catch,drip) = board.drains
            val foot = Vec3.atBottomCenterOf(pad.pos.above())
            val end = Vec3.atBottomCenterOf(catch.pos.above())
            beat {
                tank(pad)
                install(pad)
                fill(pad,500)
                run(16)
                line(pad.inlet.center(),foot)
            }
            beat {
                install(catch)
                line(foot,end)
                focus(catch.pos.center(),BLUE,1.04)
            }
            val guest = rider(foot)
            beat {
                world.modifyEntity(guest) { it.isShiftKeyDown = true }
                click(foot,null,true)
                focus(foot,GREEN,.7)
            }
            fun ridePad(rider: Actor, duration: Int) {
                world.modifyEntity(rider) { it.isShiftKeyDown = false }
                at { pad.cycle.stepOnPad() }
                run(duration)
                move(rider,foot,end,15,arc=.28)
                splash(foot.add(.0,.05,.4))
                scene.effects().indicateRedstone(pad.pos)
            }
            beat {
                ridePad(guest,16)
                remove(guest,45)
            }
            beat(ticks = 132) {
                install(clock)
                install(drip)
                tank(clock)
                fill(pad,500)
                fill(clock,1000)
                run(16)
                focus(clock.pos.center(),RED,1.04)
                waitFor(22)
                val next = rider(foot)
                waitFor(10)
                ridePad(next,74)
                waitFor(60)
                focus(drip.pos.center(),GREEN,1.04)
            }
        }
        H12 -> {
            val ring = board[SPRAY_RING]
            val lever = ring.pos.west()
            val middle = ring.pos.below(3)
            val foot = Vec3.atBottomCenterOf(middle.above())
            val walk = foot.add(.0,.0,2.0)
            beat {
                install(ring)
                tank(ring)
                fill(ring,4896)
                line(ring.inlet.center(),ring.pos.center())
                for (drain in board.drains) install(drain)
                for (p in listOf(middle,middle.south(2)))
                    world.setBlock(p,AllBlocks.ANDESITE_CASING.getDefaultState(),false)
                place(lever.west(),AllBlocks.ANDESITE_CASING.get())
                world.setBlock(lever,AllBlocks.ANALOG_LEVER.getDefaultState()
                    .setValue(ATTACH_FACE,AttachFace.WALL).setValue(HORIZONTAL_FACING,Direction.EAST),false)
                show(lever)
                focus(middle.center(),GREEN,1.04)
                run(84)
            }
            fun strength(power: Int) {
                ringLever(lever,power)
                at { ring.strength = power }
            }
            // Two 110-tick captions + the 10-tick transitions. Keep the
            // bench running while the guest walks in through the south gap.
            beat(ticks = 110) {
                click(lever.center())
                strength(1)
                run(296)
            }
            beat(ticks = 110) {
                strength(11)
                val guest = rider(walk)
                world.modifyEntity(guest) { it.yRot = 180f }
                line(walk,foot,GREEN,22)
                move(guest,walk,foot,18)
                remove(guest,108)
            }
            beat {
                strength(15)
                waitFor(48)
                strength(0)
                focus(middle.south().center(),BLUE,1.04)
            }
        }
        H32 -> {
            val jet = board[MOORING_JET]
            val lane = MooringScene(jet.pos)
            beat {
                tank(jet)
                install(jet)
                line(jet.inlet.center(),jet.pos.center())
                fill(jet,250)
                run(12)
            }
            for (early in listOf(false,true)) beat {
                if (early) {
                    fill(jet,250)
                    run(8)
                    waitFor(8)
                } else lane.pool(this)
                lane.cross(this,early)
                at { jet.occupied = true }
                val pause = if (early) 20 else Mooring.dwell(1)
                run(pause+Mooring.RELEASE)
                waitFor(pause)
                if (early) click(jet.pos.center())
                waitFor(Mooring.RELEASE)
                at { jet.occupied = false }
                run(6)
            }
            beat {
                val power = jet.pos.north()
                place(power,Blocks.REDSTONE_BLOCK)
                scene.effects().indicateRedstone(power)
                waitFor(10)
                lane.cross(this,bypass = true)
            }
        }
        H30 -> {
            val lift = board[BUBBLE_LIFT]
            val lane = BubbleLiftScene(lift.pos)
            beat {
                tank(lift)
                show(lift.inlet)
                install(lift)
                show(lift.pos)
                line(lift.inlet.center(),lift.pos.center())
                fill(lift,1000)
                run(40)
            }
            beat {
                lane.lane(this)
                at { lift.bubbleRpm = 32f }
                run(12)
            }
            for (reverse in listOf(false,true)) beat {
                if (reverse) {
                    val power = lift.pos.north()
                    place(power,Blocks.REDSTONE_BLOCK)
                    scene.effects().indicateRedstone(power)
                    waitFor(12)
                }
                at { lift.powered = reverse }
                run(lane.charge+18)
                lane.ride(this,reverse)
                waitFor(6)
            }
        }
        H28 -> {
            val cannon = board[WATER_CANNON]
            val lane = CannonScene(cannon.pos,1)
            beat {
                tank(cannon)
                install(cannon)
                line(cannon.inlet.center(),cannon.pos.center())
                fill(cannon,250)
                run(20)
            }
            beat {
                lane.push(this)
                at { cannon.cycle.fireCannon(false) }
                run(16)
            }
            beat {
                lane.raise(this)
                fill(cannon,250)
                run(20)
            }
            beat {
                lane.score(this)
                at { cannon.cycle.fireCannon(true) }
                run(14)
            }
        }
        H26 -> {
            val arm = board[SWEEPER_JET]
            val stone = arm.pos.west(2).below()
            val foot = Vec3.atBottomCenterOf(stone.above())
            val input = arm.pos.north()
            beat {
                WhirlpoolScene(arm.pos,1).fill(this)
                for (d in Direction.Plane.HORIZONTAL)
                    world.setBlock(arm.inlet.relative(d,2),Blocks.SMOOTH_STONE.defaultBlockState(),false)
                tank(arm)
                install(arm)
                line(arm.inlet.center(),arm.pos.center())
            }
            for (jump in listOf(false,true)) beat(ticks = 102) {
                focus(stone.center(),if (jump) GREEN else RED,1.04)
                fill(arm,960)
                stepOverJet(foot,jump)
                run(100)
                if (!jump) {
                    waitFor(28)
                    splash(foot.add(-.86,-.1,.1))
                }
            }
            beat(ticks = 106) {
                place(input,Blocks.REDSTONE_BLOCK)
                scene.effects().indicateRedstone(input)
                at { arm.powered = true }
                fill(arm,960)
                run(100)
            }
        }
        H24 -> {
            val goal = board[POLO_GOAL]
            val lane = PoloGoalScene(goal.pos,false)
            beat {
                lane.pool(this)
                tank(goal)
                install(goal)
                fill(goal,goal.spec.capacity)
                run(20)
                line(goal.inlet.center(),goal.pos.center())
            }
            beat { lane.aim(this) }
            beat {
                lane.shoot(this,1) {
                    at { goal.cycle.scoreGoal() }
                    run(16)
                }
            }
            beat {
                fill(goal,goal.spec.capacity)
                run(16)
                waitFor(20)
                lane.shoot(this,2) {
                    at { goal.cycle.scoreGoal() }
                    run(16)
                }
            }
        }
        H22 -> {
            val paddle = board[WAVE_MAKER]
            val pool = WavePoolScene(paddle.pos)
            val contact = paddle.pos.north()
            val button = paddle.pos.center().add(.0,.48,.28)
            fun power(on: Boolean) {
                world.setBlock(contact,(if (on) Blocks.REDSTONE_BLOCK else Blocks.SMOOTH_QUARTZ).defaultBlockState(),false)
                at { paddle.powered = on }
                if (on) scene.effects().indicateRedstone(contact)
            }
            beat {
                tank(paddle)
                install(paddle)
                fill(paddle,250)
                focus(paddle.inlet.center(),BLUE,1.0)
                line(paddle.inlet.center(),button)
                waitFor(22)
                run(24)
            }
            beat {
                click(button)
                waitFor(16)
                at { paddle.cycle.wave?.reserve(24,paddle.face.ordinal,paddle.cycle.water) }
                run(28)
                pool.send(this,250)
            }
            beat {
                fill(paddle,1000)
                run(24)
                waitFor(26)
                power(true)
                run(28)
                pool.send(this,1000)
            }
            beat {
                world.setBlock(pool.barrier,Blocks.GLASS.defaultBlockState(),false)
                focus(pool.barrier.center(),RED,1.04,78)
                fill(paddle,1000)
                run(24)
                waitFor(26)
                power(false)
                run(4)
                waitFor(6)
                power(true)
                run(28)
                pool.send(this,1000,blocked = true)
            }
        }
        H20 -> {
            val jet = board[WHIRLPOOL_JET]
            val pool = WhirlpoolScene(jet.pos,WorkSize.MEDIUM.span)
            beat {
                pool.fill(this)
                tank(jet)
                install(jet)
                fill(jet,1700)
                run(48)
                line(jet.inlet.center(),jet.pos.center())
            }
            beat(ticks = 132) {
                pool.launch(this)
                run(132)
                pool.ride(this,132)
            }
            beat {
                scene.effects().indicateRedstone(jet.pos)
                at { jet.powered = true }
                run(108)
                pool.ride(this,108,reverse = true)
            }
            beat(ticks = 128) {
                pool.clear(this)
                val wide = FixtureBench(H20,WorkSize.JUMBO)
                val family = wide[WHIRLPOOL_JET]
                at { wide.reset() }
                // The two sizes share a block entity type. Give the new rotor its own WorkSpec.
                world.setBlock(family.pos,Blocks.AIR.defaultBlockState(),false)
                world.setBlock(family.pos,state(family),false)
                fill(family,2100)
                val cruise = WhirlpoolScene(family.pos,WorkSize.JUMBO.span)
                cruise.launch(this)
                run(128,circuit = wide)
                cruise.ride(this,128)
            }
        }
        H18 -> {
            val decks = board.stations.filter { it.spec.kind == LIFT_PLATFORM }
            val first = decks.first()
            val foot = Vec3.atBottomCenterOf(first.pos).add(.0,LiftPlatform.REST/16.0,.0)
            beat {
                for (x in 3..9) for (z in 4..6)
                    world.setBlock(BlockPos(x,2,z),Blocks.WATER.defaultBlockState(),false)
                for (deck in decks) {
                    tank(deck)
                    install(deck)
                    line(deck.inlet.center(),deck.pos.center())
                }
            }
            fun onDeck(i: Int) = foot.add(i*2.0,decks[i].cycle.lift/16.0,.0)
            val guest = rider(foot)
            beat(ticks = 105) {
                // Span the captions without pausing the one-second hold.
                fill(first,500)
                line(first.inlet.center(),foot)
                run(52,96)
                animate(52,96) { scene,_ ->
                    scene.resolve(guest)?.ifPresent { it.setPos(onDeck(0)) }
                }
            }
            beat {
                for (drain in board.drains) install(drain)
                focus(board.drains.first().pos.center(),BLUE,.9)
                remove(guest,38)
            }
            beat(ticks = 112) {
                val walker = rider(foot)
                world.modifyEntity(walker) { it.yRot = -90f }
                run(108)
                animate(108) { scene,t ->
                    // A two-block jump between the tops of consecutive decks.
                    val i = ((t-5)/22).coerceIn(0,2)
                    val u = (t-27-(i-1)*22)/12.0
                    val p = if (i > 0 && u in .0..1.0) foot.add(2*(i-1+u),.625+4.8*u*(1-u),.0)
                        else onDeck(i)
                    scene.resolve(walker)?.ifPresent { it.setPos(p) }
                }
                for (deck in decks) {
                    fill(deck,500)
                    focus(deck.pos.center(),BLUE,.75,18)
                    waitFor(22)
                }
            }
        }
        H16 -> {
            val spout = board[BALL_SPOUT]
            val lane = BallSpoutScene(spout.pos,spout.face,false)
            beat {
                tank(spout)
                install(spout)
                fill(spout,spout.spec.capacity)
                run(16)
                line(spout.inlet.center(),spout.pos.center())
                lane.pool(this)
            }
            lateinit var ball: Actor
            beat { ball = lane.ball(this) }
            fun shoot(high: Boolean) {
                lane.aim(this,high)
                at { spout.cycle.serveBall() }
                run(16)
                scene.effects().indicateRedstone(spout.pos)
                lane.pass(this,ball,high)
            }
            beat { shoot(false) }
            beat {
                lane.net(this)
                fill(spout,spout.spec.capacity)
                run(16)
                ball = lane.ball(this)
                waitFor(20)
                shoot(true)
            }
            beat {
                fill(spout,spout.spec.capacity)
                run(16)
                waitFor(20)
                lane.aim(this,false)
                focus(spout.pos.south().center(),BLUE,.98)
            }
        }
        H14 -> {
            val pad = board[DIVING_PLATFORM]
            val foot = Vec3.atBottomCenterOf(pad.pos.above())
            val lever = pad.pos.east()
            beat {
                tank(pad)
                install(pad)
                place(lever,Blocks.REDSTONE_LAMP)
                fill(pad,pad.spec.capacity)
                run(16)
                line(pad.inlet.center(),foot)
            }
            beat {
                divePool(pad.pos,pad.face,DiveArc.of(1,3).rows)
                line(foot,foot.add(.0,6.0,.0))
            }
            fun aim() {
                at { level ->
                    level.machine(pad.pos)?.fixtureMotion?.aim(AnimationTickHolder.getTicks(level).toLong(),DiveAim.LIMIT)
                }
            }
            fun launch(ticks: Int) {
                val actor = rider(foot)
                waitFor(12)
                aim()
                chargeJump(actor,foot,ticks)
                at { level ->
                    level.machine(pad.pos)?.fixtureMotion?.aim(0L,0)
                    pad.cycle.launchDive()
                }
                run(16)
                scene.effects().indicateRedstone(pad.pos)
                world.setBlock(lever,Blocks.REDSTONE_LAMP.defaultBlockState().setValue(LIT,true),false)
                animate(1,10) { current,_ ->
                    current.world.setBlock(lever,Blocks.REDSTONE_LAMP.defaultBlockState(),2)
                }
                dive(actor,foot,pad.face,DiveArc.charged(1,DiveAim.marker(ticks.toDouble())))
            }
            beat { launch(6) }
            beat {
                fill(pad,pad.spec.capacity)
                run(16)
                waitFor(20)
                launch(DiveAim.FULL)
            }
            beat {
                fill(pad,pad.spec.capacity)
                run(16)
                waitFor(20)
                val actor = rider(foot)
                aim()
                move(actor,foot,foot.add(1.25,.0,.0),12,delay=8)
                chargeJump(actor,foot,20)
                at { level -> level.machine(pad.pos)?.fixtureMotion?.aim(0L,0) }
                focus(foot,GREEN,.9)
                remove(actor,38)
            }
        }
        else -> error(lesson)
    }
}
