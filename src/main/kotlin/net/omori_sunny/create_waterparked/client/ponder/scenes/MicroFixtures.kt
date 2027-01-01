package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.PonderPalette.*
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.omori_sunny.create_waterparked.content.parkwork.Mooring
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import net.omori_sunny.create_waterparked.content.parkwork.DiveArc
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual

private fun MicroCoord.centre() = Vec3((x+.5)/3,(y+.5)/3,(z+.5)/3)

/** Use the same visual deltas and motion interpolation as a placed host.
 * Only structural changes need a new tag and a model rebuild. */
private class MicroDisplay(val bench: MicroFixtureBench) {
    val sent = bench.hosts.associateWith { arrayOfNulls<Visual>(27) }

    fun draw(level: PonderLevel, rebuild: Boolean = false) {
        val now = AnimationTickHolder.getTicks(level).toLong()
        if (!bench.loop) level.displayWater(bench.tank,bench.supply)
        for ((pos,grid) in bench.grids) {
            val host = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: continue
            val last = sent.getValue(pos)
            if (rebuild) {
                val links = IntArray(27)
                grid.each { i,c -> links[i] = c.connectionMask(MicroCoord(pos.asLong(),i),bench.cells::get) }
                val tag = CompoundTag().apply {
                    putInt("MicroVersion",1)
                    putInt("Revision",host.revision+1)
                    putLong("Clock",now)
                    putInt("Occupied",grid.occupied)
                    putIntArray("Parts",grid.parts())
                    putIntArray("Water",grid.water())
                    putIntArray("Aux",grid.aux())
                    putIntArray("Links",links)
                }
                host.handleUpdateTag(tag,level.registryAccess())
                last.fill(null)
            }
            grid.visualDelta(pos,host.revision,now,last)?.let(host::receive)
        }
    }
}

/** The tank, micro grid and return drains occupy just five by three tiles
 * of the shared showcase. Keep the full-size supply behind the moving parts. */
internal fun Story.microFixturePlate() {
    scene.configureBasePlate(0,0,when (lesson) { H17, H23, H25, H29 -> 7; H15 -> 6; else -> 5 })
    scene.scaleSceneView(when (lesson) { H17, H23, H25, H29 -> 1.30f; H15 -> 1.42f; H19 -> 2.4f; H21, H27 -> 1.4f; else -> 1.85f })
    scene.setSceneOffsetY(-.54f)
    scene.removeShadow()
    val bench = util.select().fromTo(BlockPos(0,0,1),BlockPos(when (lesson) { H15, H17 -> 2; H23, H25, H29 -> 6; else -> 4 },0,3))
    world.showSection(bench,Direction.UP)
}

internal fun Story.microFixtures() {
    val shown = mutableSetOf<BlockPos>()
    var previous = emptyList<BlockPos>()
    fun setup(part: MicroPartDef, amount: Int): MicroDisplay {
        val bench = MicroFixtureBench(part)
        val display = MicroDisplay(bench)
        for (p in previous) if (p !in bench.hosts) world.setBlock(p,Blocks.AIR.defaultBlockState(),false)
        for (p in bench.hosts) {
            world.setBlock(p,MicroRegistry.block.get().defaultBlockState(),false)
            if (shown.add(p)) show(p)
        }
        if (!bench.loop && shown.add(bench.tank)) {
            show(bench.tank)
            place(bench.drive,Blocks.REDSTONE_TORCH)
        }
        previous = bench.hosts
        at { level ->
            bench.reset(amount)
            display.draw(level,true)
        }
        waitFor(14)
        return display
    }
    fun MicroDisplay.run(ticks: Int) = animate(ticks) { scene,t ->
        if (t%2 == 0) {
            bench.feed()
            draw(scene.world)
        }
    }
    fun power(display: MicroDisplay, cell: MicroCoord) {
        val pos = display.bench.control
        place(pos,Blocks.REDSTONE_TORCH)
        scene.effects().indicateRedstone(pos)
        at { display.bench.cells.getValue(cell).power = 15 }
    }

    when (lesson) {
        H4 -> {
            val relay = setup(BRIDGE_SPOUT,800)
            val input = relay.bench.nozzle.centre()
            val valve = relay.bench.selector
            // Caption boxes sit above the apparatus. Highlight the actual parts
            // in the scene so the text never covers the pump or a landing point.
            beat {
                focus(relay.bench.pump.centre(),GREEN,.38)
                line(relay.bench.tank.center(),input.add(.0,-1.0/3,.0))
                line(input.add(.0,-1.0/3,.0),input)
                scene.effects().indicateRedstone(relay.bench.drive)
            }
            beat {
                focus(input,GREEN,.38)
                focus(valve.centre(),BLUE,.38)
                relay.run(52)
            }
            beat {
                focus(valve.centre(),RED,.38)
                focus(valve.next(MicroFace.S).next(MicroFace.S).centre(),GREEN,.38)
                power(relay,valve)
                relay.run(64)
            }
            world.setBlock(relay.bench.control,Blocks.AIR.defaultBlockState(),false)
            val rotor = setup(INDEX_SPRINKLER,800)
            beat(ticks = 106) {
                focus(input,BLUE,.42)
                rotor.run(100)
            }
            val pad = setup(PULSE_GEYSER,200)
            beat {
                focus(input,GREEN,.38)
                line(input,input.add(.0,1.8,.0))
                pad.run(58)
            }
        }
        H5 -> {
            val arch = setup(RAFT_ARCH,400)
            val input = arch.bench.nozzle.centre()
            beat {
                focus(input,GREEN,.38)
                focus(input.add(5.0/3,.0,.0),BLUE,.38)
                line(input,input.add(5.0/3,.0,.0))
                arch.run(30)
            }
            beat {
                focus(input,RED,.38)
                power(arch,arch.bench.nozzle)
                arch.run(64)
            }
            world.setBlock(arch.bench.control,Blocks.AIR.defaultBlockState(),false)
            val box = setup(DRENCH_TANK,250)
            beat {
                focus(input,BLUE,.38)
                line(input.add(.0,1.0/3,.0),input)
                box.run(56)
            }
            val target = input.add(.0,.02,.14)
            beat {
                click(target,item("brass_water_blaster"))
                focus(target,RED,.22)
                waitFor(12)
                line(target.add(.0,.0,1.25),target,BLUE,5)
                waitFor(5)
                at { box.bench.cells.getValue(box.bench.nozzle).openHatch() }
                box.run(16)
                waitFor(15)
                focus(input.add(.0,-2.0/3,.0),GREEN,.36)
            }
        }
        H7 -> {
            val stack = setup(ROCKING_TROUGH,500)
            val input = stack.bench.nozzle.centre()
            val middle = input.add(.0,-4.0/3,.0)
            val left = input.add(1.0/3,-2.0/3,.0)
            val right = input.add(-1.0/3,-2.0/3,.0)
            beat {
                val back = input.add(.0,-1.0/3,-1.0/3)
                line(back,back.add(.0,.0,1.0/3))
                line(back.add(.0,.0,1.0/3),input)
                scene.effects().indicateRedstone(stack.bench.drive)
            }
            beat {
                line(input,left)
                line(input,right)
                focus(left,GREEN,.36)
                focus(right,GREEN,.36)
            }
            beat(ticks = 144) {
                stack.run(140)
            }
            beat {
                line(left,middle)
                line(right,middle)
                focus(middle,BLUE,.38)
            }
        }
        H9 -> {
            val clock = setup(TIMED_CURTAIN,250)
            val input = clock.bench.nozzle.centre()
            val drain = input.add(.0,-2.0/3,.0)
            beat {
                focus(input,BLUE,.38)
                line(input.add(.0,1.0/3,.0),input)
                clock.run(56)
            }
            beat(ticks = 88) {
                power(clock,clock.bench.nozzle)
                focus(input,RED,.38)
                clock.run(80)
                waitFor(8)
                world.setBlock(clock.bench.control,Blocks.AIR.defaultBlockState(),false)
                at { clock.bench.cells.getValue(clock.bench.nozzle).power = 0 }
                waitFor(52)
                focus(drain,GREEN,.38)
            }
            beat {
                line(input,drain)
                focus(drain,GREEN,.38)
            }
        }
        H11 -> {
            val pad = setup(SURF_PAD,125)
            val input = pad.bench.nozzle.centre()
            val foot = input.add(.0,1.0/6,.0)
            val end = foot.add(1.0,.0,.0)
            beat {
                line(input.add(.0,-1.0/3,.0),input)
                focus(input,GREEN,.38)
                pad.run(48)
            }
            beat {
                line(foot,end)
                focus(end.add(.0,-1.0/6,.0),BLUE,.38)
            }
            beat {
                val guest = rider(foot)
                world.modifyEntity(guest) {
                    (it as? LivingEntity)?.getAttribute(Attributes.SCALE)?.baseValue = .6
                    it.yRot = -90f
                }
                waitFor(15)
                at { pad.bench.cells.getValue(pad.bench.nozzle).stepOnPad() }
                pad.run(20)
                move(guest,foot,end,10,arc=.11)
            }
        }
        H13 -> {
            val ring = setup(SPRAY_RING,1080)
            val lever = ring.bench.control
            val input = ring.bench.nozzle.centre()
            fun strength(power: Int) {
                ringLever(lever,power)
                at { ring.bench.cells.getValue(ring.bench.nozzle).power = power }
            }
            beat {
                world.setBlock(lever,AllBlocks.ANALOG_LEVER.getDefaultState().setValue(ATTACH_FACE,AttachFace.FLOOR),false)
                show(lever)
                line(input.add(.0,1.0/3,.0),input)
                focus(input,GREEN,.38)
                ring.run(52)
            }
            beat(ticks = 100) {
                click(lever.center())
                strength(7)
                ring.run(100)
            }
            beat {
                strength(15)
                ring.run(60)
                waitFor(42)
                strength(0)
                focus(input.add(.0,-2.0/3,.0),BLUE,1.03)
            }
        }
        H33 -> {
            val display = setup(MOORING_JET,80)
            val bench = display.bench
            val lane = MooringScene(BlockPos.of(bench.nozzle.host),true)
            beat {
                lane.pool(this)
                line(bench.pump.centre(),bench.nozzle.centre())
                focus(bench.nozzle.centre(),GREEN,.38)
                display.run(80)
            }
            for (early in listOf(false,true)) beat {
                lane.cross(this,early)
                at { bench.occupied = true }
                val pause = if (early) 20 else Mooring.dwell(0)
                display.run(pause+Mooring.RELEASE)
                waitFor(pause)
                if (early) click(bench.nozzle.centre())
                waitFor(Mooring.RELEASE)
                at { bench.occupied = false }
                display.run(6)
            }
        }
        H31 -> {
            val display = setup(BUBBLE_LIFT,40)
            val bench = display.bench
            val lane = BubbleLiftScene(BlockPos.of(bench.nozzle.host),true)
            beat {
                focus(bench.nozzle.centre(),GREEN,.38)
                line(bench.pump.centre(),bench.nozzle.centre())
                display.run(64)
            }
            beat {
                lane.lane(this)
                at { bench.cells.getValue(bench.nozzle).shaft = BubbleRise.microDrive(32f) }
                display.run(8)
            }
            beat {
                for (reverse in listOf(false,true)) {
                    if (reverse) {
                        waitFor(32)
                        power(display,bench.nozzle)
                        waitFor(8)
                    }
                    display.run(lane.charge+8)
                    lane.ride(this,reverse)
                    waitFor(lane.charge)
                }
            }
        }
        H29 -> {
            val display = setup(WATER_CANNON,200)
            val bench = display.bench
            val lane = CannonScene(BlockPos.of(bench.nozzle.host),0)
            beat {
                lane.pool(this)
                line(bench.pump.centre(),bench.nozzle.centre())
                focus(bench.nozzle.centre(),GREEN,.36)
                display.run(64)
            }
            beat {
                lane.push(this)
                at { bench.cells.getValue(bench.nozzle).fireCannon(false) }
                display.run(56)
            }
            beat {
                lane.raise(this)
                waitFor(12)
                lane.score(this)
                at { bench.cells.getValue(bench.nozzle).fireCannon(true) }
                display.run(20)
            }
        }
        H27 -> {
            val display = setup(SWEEPER_JET,160)
            val bench = display.bench
            val root = BlockPos.of(bench.nozzle.host)
            beat {
                line(bench.pump.centre(),bench.nozzle.centre())
                focus(bench.nozzle.centre(),GREEN,.38)
                waitFor(24)
                WhirlpoolScene(root,0).fill(this)
                for (x in 0..1) place(root.offset(x,-1,3),Blocks.GLASS)
            }
            beat(ticks = 98) {
                display.run(92)
                sweepBall(root,bench)
            }
            beat(ticks = 110) {
                scene.effects().indicateRedstone(root)
                at { bench.cells.getValue(bench.nozzle).power = 15 }
                display.run(108)
            }
        }
        H25 -> {
            val display = setup(POLO_GOAL,100)
            val nozzle = display.bench.nozzle
            val lane = PoloGoalScene(BlockPos.of(nozzle.host),true)
            beat {
                lane.pool(this)
                line(nozzle.next(MicroFace.U).centre(),nozzle.centre())
                focus(nozzle.centre(),GREEN,.36)
                display.run(64)
            }
            beat { lane.aim(this) }
            beat {
                lane.shoot(this,1) {
                    at { display.bench.cells.getValue(nozzle).scoreGoal() }
                    display.run(18)
                }
            }
        }
        H23 -> {
            val display = setup(WAVE_MAKER,250)
            val bench = display.bench
            val tip = bench.nozzle.centre()
            val pool = WavePoolScene(BlockPos.of(bench.nozzle.host),micro = true)
            beat {
                line(bench.pump.centre(),tip.add(.0,-1.0/3,.0))
                line(tip.add(.0,-1.0/3,.0),tip)
                focus(tip,GREEN,.36)
                scene.effects().indicateRedstone(bench.drive)
                display.run(64)
            }
            beat {
                pool.fill(this)
                focus(tip.add(2.0/3,.0,.0),BLUE,.94)
            }
            beat {
                click(tip)
                waitFor(16)
                at {
                    val cell = bench.cells.getValue(bench.nozzle)
                    cell.wave?.reserve(64,cell.face.ordinal,cell.water)
                }
                display.run(24)
                pool.send(this,250)
            }
        }
        H21 -> {
            val display = setup(WHIRLPOOL_JET,100)
            val nozzle = display.bench.nozzle
            val pool = WhirlpoolScene(BlockPos.of(nozzle.host),0)
            beat {
                line(display.bench.pump.centre(),nozzle.centre())
                focus(nozzle.centre(),GREEN,.38)
                waitFor(28)
                pool.fill(this)
                display.run(24)
            }
            beat {
                pool.launch(this)
                display.run(88)
                pool.ride(this,88)
            }
            beat {
                scene.effects().indicateRedstone(BlockPos.of(nozzle.host))
                at { display.bench.cells.getValue(nozzle).power = 15 }
                display.run(80)
                pool.ride(this,80,reverse = true)
            }
        }
        H19 -> {
            val display = setup(LIFT_PLATFORM,125)
            val bench = display.bench
            val deck = bench.nozzle.centre()
            val drain = bench.intake.centre()
            beat {
                line(bench.pump.centre(),deck)
                focus(deck,GREEN,.36)
                focus(drain,BLUE,.36)
            }
            beat {
                val route = listOf(13,14,5,8,7,16).map { MicroCoord(bench.nozzle.host,it).centre() }
                for (i in 1 until route.size) line(route[i-1],route[i])
                waitFor(24)
                click(drain,item("water_balloon"))
                at { bench.prime() }
                display.run(10)
            }
            beat(ticks = 160) {
                power(display,bench.pump)
                display.run(154)
            }
        }
        H17 -> {
            val display = setup(BALL_SPOUT,125)
            val nozzle = display.bench.nozzle
            val station = BlockPos.of(nozzle.host)
            val lane = BallSpoutScene(station,Direction.EAST,true)
            beat {
                line(nozzle.centre().add(.0,-1.0/3,.0),nozzle.centre())
                focus(nozzle.centre(),GREEN,.36)
                lane.pool(this)
            }
            lateinit var ball: Actor
            beat {
                display.run(48)
                ball = lane.ball(this)
            }
            beat {
                lane.aim(this,false)
                at { display.bench.cells.getValue(nozzle).serveBall() }
                display.run(20)
                lane.pass(this,ball,false)
            }
        }
        H15 -> {
            val pad = setup(DIVING_PLATFORM,125)
            val nozzle = pad.bench.nozzle
            val pos = BlockPos.of(nozzle.host)
            val input = nozzle.centre()
            val foot = input.add(.0,1.0/6,.0)
            beat {
                line(input.add(.0,-1.0/3,.0),input)
                focus(input,GREEN,.38)
                pad.run(48)
            }
            beat {
                divePool(pos,Direction.EAST,DiveArc.of(0,1).rows)
                focus(input,GREEN,.38)
                line(foot,foot.add(2.0,.0,.0))
            }
            beat {
                val guest = rider(foot)
                world.modifyEntity(guest) { it.yRot = -90f }
                waitFor(16)
                at { level ->
                    val host = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity
                    host?.frames?.get(nozzle.index)?.fixtureMotion?.aim(AnimationTickHolder.getTicks(level).toLong(),DiveAim.LIMIT)
                }
                chargeJump(guest,foot,6)
                at { level ->
                    val host = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity
                    host?.frames?.get(nozzle.index)?.fixtureMotion?.aim(0L,0)
                    pad.bench.cells.getValue(nozzle).launchDive()
                }
                pad.run(20)
                dive(guest,foot,Direction.EAST,DiveArc.charged(0,DiveAim.marker(6.0)))
            }
        }
        else -> error(lesson)
    }
}
