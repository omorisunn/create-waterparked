package net.omori_sunny.create_waterparked.ponder

import com.google.gson.JsonParser
import net.minecraft.core.BlockPos
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import net.omori_sunny.create_waterparked.client.ponder.catalog.*
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.client.ponder.scenes.FixtureBench
import net.omori_sunny.create_waterparked.client.ponder.scenes.MicroFixtureBench
import net.omori_sunny.create_waterparked.client.ponder.scenes.PoloGoalScene
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.BubbleRise
import net.omori_sunny.create_waterparked.content.parkwork.CannonJet
import net.omori_sunny.create_waterparked.content.parkwork.PoloMouth
import net.omori_sunny.create_waterparked.content.parkwork.WaveMaker
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import java.io.File

internal object FixturePonderTest {
    fun run() {
        val routes = fixtureRoutes()
        val lessons = Lesson.entries.filter { it.name.first() == 'H' }
        val (micro,full) = lessons.partition { it.set == SetPiece.V }
        for (spec in WorkSpec.all.filter { it.kind.fixture != null || it.kind == WorkKind.RETURN_DRAIN }) {
            val route = routes.getValue(spec.id)
            check(route == net.omori_sunny.create_waterparked.client.ponder.catalog.routes[spec.id])
            check(route.lessons.first() in full && Topic.H in route.topics)
        }
        for (part in MicroPartDef.entries.filter { it.fixture != null }) {
            val route = routes.getValue(part.itemId)
            check(route.lessons.first() in micro && M1 in route.lessons && M3 in route.lessons)
            check(Topic.M in route.topics && Topic.H in route.topics)
        }
        for (locale in listOf("en_us","zh_cn")) {
            val file = File("src/main/resources/assets/create_waterparked/lang/$locale.json")
            val data = JsonParser.parseString(file.readText()).asJsonObject
            fun text(key: String, english: String) {
                val value = data.get("create_waterparked.ponder.$key").asString
                check(if (locale == "en_us") value == english else value.any { it.code in 0x4e00..0x9fff })
            }
            text("tag.${Topic.H.slug}",Topic.H.title)
            text("tag.${Topic.H.slug}.description",Topic.H.description)
            for (lesson in lessons) {
                text("${lesson.key}.header",lesson.title)
                for ((i,line) in lesson.captions.withIndex()) text("${lesson.key}.text_${i+1}",line)
            }
        }
        for (lesson in full) {
            val board = FixtureBench(lesson)
            repeat(2) {
                board.reset()
                check(board.stations.all { it.frame().contentEquals(IntArray(5)) && it.supply == 0 })
                exercise(lesson,board)
            }
        }
        val schematic = checkNotNull(javaClass.getResourceAsStream("/assets/create_waterparked/ponder/${SetPiece.V.path}.nbt"))
            .use { NbtIo.readCompressed(it,NbtAccounter.create(2L*1024*1024)) }
        val blocks = schematic.getList("blocks",Tag.TAG_COMPOUND.toInt())
        val palette = schematic.getList("palette",Tag.TAG_COMPOUND.toInt())
        val tanks = (0 until blocks.size).mapNotNull {
            val block = blocks.getCompound(it)
            if (palette.getCompound(block.getInt("state")).getString("Name") != "create:fluid_tank") return@mapNotNull null
            val pos = block.getList("pos",Tag.TAG_INT.toInt())
            BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2))
        }
        for (type in MicroPartDef.entries.filter { it.fixture != null && it != SWITCH_SPOUT }) {
            val bench = MicroFixtureBench(type)
            check(bench.tank in tanks)
            if (type == BRIDGE_SPOUT || type.fixture?.redstone == true) check(bench.control !in bench.hosts)
            check(bench.hosts.all { it.x in 0 until SetPiece.V.width && it.z in 0 until SetPiece.V.width && it.y in 1..3 })
            repeat(2) { exercise(type,bench) }
        }
        println("PASS: ${lessons.size} bilingual fixture lessons, replay, live flights, micro deltas and measured water")
    }

    private fun exercise(lesson: Lesson, board: FixtureBench) {
        fun ticks(n: Int, crossing: Boolean = false) {
            repeat(n) { t ->
                board.tick(if (crossing) FixtureBench.boat(t+1) else null)
                for (node in board.stations) {
                    check(node.pos.x in 0 until lesson.set.width && node.pos.z in 0 until lesson.set.width)
                    val data = node.frame()
                    check(data[3] == node.cycle.driveCode)
                    check(data[0] == node.cycle.water && data.size == 5+(if (node.running) node.spec.jets.size else 0))
                    if (node.spec.kind != WorkKind.PULSE_GEYSER && node.spec.kind != WorkKind.DIVING_PLATFORM &&
                        node.spec.kind != WorkKind.BALL_SPOUT)
                        check(node.ends.all { it <= 0 }) { "$lesson has a missed receiver" }
                }
            }
        }
        val drains = board.drains
        when (lesson) {
            H0 -> {
                board[WorkKind.BRIDGE_SPOUT].supply = 2400
                ticks(40)
                check(drains.map { it.cycle.water } == listOf(1200,0))
                board[WorkKind.SWITCH_SPOUT].powered = true
                ticks(44)
                check(drains.all { it.cycle.water == 1200 })
                drains.forEach { it.collect = true }
                ticks(24)
                check(drains.all { it.cycle.water == 0 && it.supply == 1200 })
            }
            H1 -> {
                board[WorkKind.INDEX_SPRINKLER].supply = 1000
                ticks(42)
                check(drains.all { it.cycle.water == 250 })
                val pad = board[WorkKind.PULSE_GEYSER]
                pad.supply = 750
                ticks(14)
                check(pad.cycle.water == 750 && !pad.running)
                pad.supply = 250
                ticks(1)
                check(pad.running)
                ticks(23)
                pad.supply = 1000
                ticks(12)
                check(!pad.running)
                ticks(1)
                check(pad.running)
                ticks(11)
            }
            H2 -> {
                val arches = board.stations.filter { it.spec.kind == WorkKind.RAFT_ARCH }
                arches.forEach { it.supply = 4000 }
                ticks(100,true)
                check(arches.none { it.running } && drains.all { it.cycle.water == 1600 })
                arches[1].powered = true
                ticks(43)
                check(drains.map { it.cycle.water } == listOf(1600,3320,1600))
                arches[1].powered = false
                ticks(2)
            }
            H3 -> {
                val tank = board[WorkKind.DRENCH_TANK]
                repeat(2) {
                    tank.supply = 1000
                    ticks(16)
                    check(tank.cycle.openHatch())
                    ticks(14)
                    check(drains.single().cycle.water == (it+1)*1000)
                }
            }
            H6 -> {
                val top = board.stations.first()
                top.supply = 2000
                ticks(4)
                check(top.cycle.water == 250 && !top.running)
                ticks(20)
                check(top.cycle.tipRight && drains.map { it.cycle.water } == listOf(500,0,0))
                ticks(16)
                check(!top.cycle.tipRight && drains.map { it.cycle.water } == listOf(500,500,0))
                ticks(36)
                check(top.supply == 0 && board.stations.take(3).all { it.cycle.water == 0 })
                check(drains.map { it.cycle.water } == listOf(500,1000,500))
                drains.forEach { it.collect = true }
                ticks(20)
                check(drains.map { it.supply } == listOf(500,1000,500))
            }
            H8 -> {
                val (left,right) = board.stations
                left.supply = 1000
                right.supply = 1000
                ticks(16)
                left.powered = true
                ticks(4)
                left.powered = false
                ticks(70)
                check(drains.map { it.cycle.water } == listOf(1000,0))
                left.supply = 1000
                ticks(16)
                left.strength = 15
                right.strength = 12
                ticks(4)
                left.powered = false
                right.powered = false
                ticks(44)
                check(!left.running && !right.running && left.cycle.countdown == 13 && right.cycle.countdown == 1)
                ticks(1)
                check(right.running && !left.running)
                ticks(11)
                check(!left.running && !right.running)
                ticks(1)
                check(left.running && !right.running)
                ticks(13)
                check(drains.map { it.cycle.water } == listOf(2000,1000))
            }
            H10 -> {
                val pad = board[WorkKind.SURF_PAD]
                val clock = board[WorkKind.TIMED_CURTAIN]
                pad.supply = 500
                ticks(16)
                check(pad.cycle.stepOnPad())
                ticks(16)
                check(drains.map { it.cycle.water } == listOf(500,0))
                pad.supply = 500
                clock.supply = 1000
                ticks(16)
                check(pad.cycle.stepOnPad())
                ticks(1)
                check(clock.cycle.countdown == 60)
                ticks(73)
                check(drains.map { it.cycle.water } == listOf(1000,1000))
            }
            H32 -> {
                val jet = board[WorkKind.MOORING_JET]
                jet.supply = 250
                ticks(12)
                check(!jet.running && jet.cycle.water == 250)
                jet.occupied = true
                ticks(49)
                check(jet.running && jet.ends.single() < 0 && jet.cycle.water == 5)
                ticks(2)
                check(!jet.running && jet.cycle.water == 0)
                jet.occupied = false
                jet.supply = 250
                ticks(8)
                jet.occupied = true
                ticks(30)
                jet.occupied = false
                ticks(20)
                check(!jet.running && jet.cycle.water == 100)
            }
            H30 -> {
                val lift = board[WorkKind.BUBBLE_LIFT]
                lift.supply = 1000
                ticks(40)
                check(!lift.running && lift.cycle.water == 1000)
                lift.bubbleRpm = 32f
                ticks(12)
                check(!lift.occupied && lift.running && lift.frame()[4] == 32*64)
                for (mode in 0..1) {
                    lift.powered = mode != 0
                    ticks(36)
                    check(lift.ends[mode] == -512 && lift.ends[1-mode] == 0)
                    check(lift.cycle.water == 1000-96-288*(mode+1))
                }
                lift.bubbleRpm = 0f
                ticks(1)
                check(!lift.running && lift.cycle.water == 328)
            }
            H28 -> {
                val gun = board[WorkKind.WATER_CANNON]
                check(gun.pos.z + 8 == 11 && gun.pos.z + CannonJet.high(gun.spec.size.span) < 11)
                for (mode in 0..1) {
                    gun.supply = 250
                    ticks(20)
                    check(!gun.running && gun.cycle.fireCannon(mode == 1))
                    repeat(10) {
                        ticks(1)
                        check(gun.ends[mode] < 0 && gun.ends[1-mode] == 0)
                    }
                    ticks(1)
                    check(!gun.running && gun.cycle.water == 0)
                }
            }
            H26 -> {
                val arm = board[WorkKind.SWEEPER_JET]
                repeat(3) { turn ->
                    arm.supply = 960
                    arm.powered = turn == 2
                    ticks(48)
                    check(arm.cycle.driveCode == 48 && arm.cycle.water+arm.supply == 480)
                    val end = -arm.ends.single()
                    check(if (arm.powered) end in 1..200 else end > 3000)
                    ticks(52)
                    check(arm.cycle.driveCode == 0 && arm.cycle.water+arm.supply == 0 && !arm.running)
                }
            }
            H24 -> {
                val goal = board[WorkKind.POLO_GOAL]
                val lane = PoloGoalScene(goal.pos,false)
                check(lane.mouth == PoloMouth.entries[goal.spec.size.span])
                check(lane.counter == goal.pos.east(2))
                val small = PoloGoalScene(BlockPos(1,2,2),true).flight(false)
                check(small.outgoing.size == 68 && small.outgoing.all { it.x + BeachBallMotion.RADIUS < 6.0 })
                val missed = PoloGoalScene(goal.pos,false)
                check(missed.flight(false).outgoing.isNotEmpty())
                check(missed.flight(false).outgoing.isEmpty()) // no whistle on a short second shot
                repeat(2) { point ->
                    val flight = lane.flight(point > 0)
                    check(flight.incoming.size in 1..40 && flight.outgoing.size == 68)
                    check(flight.incoming.last().z <= goal.pos.z+1-BeachBallMotion.RADIUS)
                    check(flight.outgoing.last().z-goal.pos.z-.5 in 6.6..7.2)
                    check(flight.outgoing.all { it.z + BeachBallMotion.RADIUS <= 11.0 })
                    goal.supply = goal.spec.capacity
                    ticks(20)
                    check(!goal.running && goal.cycle.scoreGoal())
                    repeat(10) {
                        ticks(1)
                        check(goal.ends.single() < 0 && !goal.cycle.scoreGoal())
                    }
                    ticks(1)
                    check(!goal.running && goal.cycle.water == 0)
                }
            }
            H22 -> {
                val paddle = board[WorkKind.WAVE_MAKER]
                check(paddle.pos.z + WaveMaker(paddle.spec.size.span).reach(1000) == 10)
                paddle.supply = 250
                ticks(24)
                val wave = checkNotNull(paddle.cycle.wave)
                check(wave.reserve(24,paddle.face.ordinal,paddle.cycle.water))
                ticks(1)
                check(paddle.ends.single() < 0 && paddle.cycle.water == 0)
                paddle.supply = 1000
                ticks(28)
                check(!paddle.running && paddle.cycle.water == 1000)
                paddle.powered = true
                ticks(1)
                check(paddle.running && paddle.cycle.water == 0)
                paddle.supply = 1000
                ticks(24)
                check(!paddle.running && paddle.cycle.water == 1000)
                paddle.powered = false
                ticks(4)
                paddle.powered = true
                ticks(1)
                check(paddle.running && paddle.cycle.water == 0)
                ticks(1)
            }
            H20 -> {
                val jet = board[WorkKind.WHIRLPOOL_JET]
                jet.supply = 1000
                ticks(100)
                check(jet.ends[0] < 0 && jet.ends[1] == 0 && jet.cycle.water == 500)
                jet.powered = true
                ticks(100)
                check(jet.ends[1] < 0 && jet.ends[0] == 0 && jet.cycle.water == 0)
                ticks(1)
            }
            H18 -> {
                val decks = board.stations.filter { it.spec.kind == WorkKind.LIFT_PLATFORM }
                check(decks.size == 3)
                for (deck in decks) {
                    deck.supply = 500
                    ticks(22)
                    check(deck.cycle.lift == 10 && deck.cycle.water == 500)
                }
                ticks(42)
                check(decks.all { it.cycle.lift == 0 && it.cycle.water == 0 })
                check(drains.size == 3 && drains.all { it.cycle.water == 500 })
            }
            H16 -> {
                val spout = board[WorkKind.BALL_SPOUT]
                repeat(2) {
                    spout.supply = 500
                    ticks(16)
                    check(spout.cycle.water == 500 && !spout.running && spout.cycle.serveBall())
                    ticks(1)
                    check(spout.ends.single() > 0)
                    ticks(15)
                    check(spout.cycle.water == 0 && !spout.running)
                }
            }
            H14 -> {
                val pad = board[WorkKind.DIVING_PLATFORM]
                repeat(2) {
                    pad.supply = 500
                    ticks(16)
                    check(pad.cycle.water == 500 && !pad.running && pad.cycle.launchDive())
                    ticks(1)
                    check(pad.ends.size == 2 && pad.ends.all { it > 0 })
                    ticks(15)
                    check(pad.cycle.water == 0 && !pad.running)
                }
            }
            H12 -> {
                val ring = board[WorkKind.SPRAY_RING]
                ring.supply = 4896
                ticks(84)
                check(!ring.running && ring.cycle.water == 1000)
                ring.strength = 1
                ticks(120)
                check(ring.ends.count { it < 0 } == 1 && drains.sumOf { it.cycle.water } == 480)
                ring.strength = 11
                repeat(18) {
                    ticks(1)
                    check(ring.ends[0] == 0 && ring.ends.count { it < 0 } == 6)
                }
                ticks(102)
                check(drains.sumOf { it.cycle.water } == 3360)
                ring.strength = 15
                ticks(48)
                check(ring.ends.all { it < 0 } && ring.supply == 0 && ring.cycle.water == 0)
                check(drains.all { it.cycle.water > 0 } && drains.sumOf { it.cycle.water } == 4896)
                ring.strength = 0
                ticks(8)
            }
            else -> error(lesson)
        }
        check(board.stations.none { it.running })
    }

    private fun exercise(type: MicroPartDef, bench: MicroFixtureBench) {
        val amount = when (type) {
            RAFT_ARCH -> 400
            PULSE_GEYSER, WATER_CANNON -> 200
            DRENCH_TANK, TIMED_CURTAIN -> 250
            ROCKING_TROUGH -> 500
            SURF_PAD, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM -> 125
            SPRAY_RING -> 1080
            WHIRLPOOL_JET, POLO_GOAL -> 100
            SWEEPER_JET -> 160
            BUBBLE_LIFT -> 40
            MOORING_JET -> 80
            WAVE_MAKER -> 250
            else -> 800
        }
        bench.reset(amount)
        if (!bench.loop) check(bench.intake.aligned(MicroFace.W))
        check(bench.hosts.none { it == bench.drive || it == bench.tank })
        val nozzle = bench.cells.getValue(bench.nozzle)
        val sent = bench.hosts.associateWith { arrayOfNulls<Visual>(27) }
        val drains = bench.cells.values.filter { it.part == RETURN_DRAIN }
        var t = 0L
        fun step(n: Int) {
            repeat(n) {
                bench.feed()
                t += 2
                for ((pos,grid) in bench.grids) {
                    val packet = grid.visualDelta(pos,1,t,sent.getValue(pos)) ?: continue
                    for (state in packet.states) if (state.path.isNotEmpty()) {
                        check(state.pathFluid == PlainWater && state.paid)
                        check(Visual.unpack(state.packed()).path.size == state.path.size)
                    }
                }
                check(bench.supply+bench.cells.values.sumOf { it.water }+nozzle.spilled == amount.toLong())
            }
        }
        when (type) {
            MOORING_JET -> {
                check(bench.nozzle.index == 22 && nozzle.face == MicroFace.E)
                step(40)
                check(nozzle.flow == 0 && nozzle.water == 80)
                for (frames in listOf(20,15)) {
                    bench.occupied = true
                    step(frames)
                    check(nozzle.flow == 2 && kotlin.math.abs(nozzle.path.last().y-8.0/3) < .001)
                    bench.occupied = false
                    step(3)
                    check(nozzle.flow == 0 && nozzle.path.isEmpty())
                }
                check(nozzle.spilled == 70L && nozzle.water == 10)
            }
            BUBBLE_LIFT -> {
                check(bench.nozzle.index == 22 && nozzle.face == MicroFace.E)
                step(32)
                check(nozzle.water == 40 && nozzle.flow == 0)
                nozzle.shaft = BubbleRise.microDrive(32f)
                step(4)
                check(!bench.occupied && nozzle.water == 32 && nozzle.flow == 2)
                for (power in listOf(0,15)) {
                    nozzle.power = power
                    step(8)
                    check(nozzle.flow == 2 && nozzle.path.last().y == 6.0)
                    check((nozzle.path.first().x < 7.5) == (power > 0))
                }
                step(1)
                check(nozzle.spilled == 40L && nozzle.flow == 0 && nozzle.path.isEmpty())
            }
            WATER_CANNON -> {
                check(bench.nozzle.index == 22 && nozzle.face == MicroFace.E)
                for (high in listOf(false,true)) {
                    step(32)
                    check(nozzle.fireCannon(high))
                    step(1)
                    val last = nozzle.path.last()
                    if (high) check(kotlin.math.abs(last.x-15) < .01)
                    else check(kotlin.math.abs(last.y-8.0/3) < .01)
                    step(5)
                }
                check(nozzle.spilled == 200L)
            }
            SWEEPER_JET -> {
                check(bench.nozzle.index == 4 && nozzle.face == MicroFace.E)
                step(46)
                val travelled = nozzle.control
                check(travelled in 24..92 && travelled.toLong() == nozzle.spilled)
                check(kotlin.math.abs(nozzle.path.last().y-26.0/3) < .001)
                nozzle.power = 15
                step(54)
                check(nozzle.path.isEmpty() && nozzle.water == 0 && nozzle.spilled == 160L)
                check(nozzle.control == (2*travelled-160).mod(96))
            }
            POLO_GOAL -> {
                check(bench.nozzle.index == 22 && nozzle.face == MicroFace.E)
                step(32)
                check(nozzle.water == 100 && nozzle.scoreGoal())
                step(1)
                check(kotlin.math.abs(nozzle.path.last().y-17.0/3) < .001)
                step(5)
                check(nozzle.water == 0 && nozzle.spilled == 100L)
            }
            WAVE_MAKER -> {
                check(bench.nozzle.index == 23)
                step(32)
                check(nozzle.water == 250 && nozzle.spilled == 0L)
                val wave = checkNotNull(nozzle.wave)
                check(wave.reserve(t,nozzle.face.ordinal,nozzle.water))
                step(1)
                check(kotlin.math.abs(nozzle.path.last().y-17.0/3) < .001)
                check(nozzle.spilled == 250L)
                step(5)
                check(nozzle.spilled == 250L && nozzle.water == 0)
            }
            WHIRLPOOL_JET -> {
                step(36)
                check(nozzle.path.last().z > nozzle.path.first().z)
                nozzle.power = 15
                step(32)
                check(nozzle.path.last().z < nozzle.path.first().z)
                step(50)
                check(nozzle.spilled == 100L && nozzle.water == 0)
            }
            BRIDGE_SPOUT -> {
                step(26)
                check(drains.map { it.water } == listOf(400,0))
                bench.cells.getValue(bench.selector).power = 15
                step(32)
                check(drains.all { it.water == 400 })
            }
            INDEX_SPRINKLER -> { step(50); check(drains.all { it.water == 200 }) }
            PULSE_GEYSER -> { step(29); check(nozzle.spilled == 200L) }
            RAFT_ARCH -> {
                step(15)
                check(nozzle.water == 100 && drains.single().water == 0)
                nozzle.power = 15
                step(32)
                check(drains.single().water == 400)
            }
            DRENCH_TANK -> {
                step(28)
                check(nozzle.openHatch())
                step(8)
                check(drains.single().water == 250)
            }
            ROCKING_TROUGH -> {
                step(70)
                check(drains.map { it.water } == listOf(125,250,125)) { drains.map { it.water } }
                check(bench.cells.values.filter { it.part == ROCKING_TROUGH }.all { !it.tipRight && it.water == 0 })
            }
            TIMED_CURTAIN -> {
                step(28)
                check(nozzle.water == 250 && nozzle.countdown == 0)
                nozzle.power = 15
                step(4)
                val pos = BlockPos.of(bench.nozzle.host)
                val frame = nozzle.visualAt(pos,t,null)
                check(frame.phase == BucketPhase.TIP && frame.since+60 == t+54)
                nozzle.power = 0
                step(26)
                check(nozzle.visualAt(pos,t,frame) === frame && nozzle.countdown == 2)
                step(1)
                check(nozzle.flow == 50 && nozzle.countdown == 0)
                step(9)
                check(drains.single().water == 250)
            }
            SURF_PAD -> {
                step(24)
                check(nozzle.water == 125 && nozzle.stepOnPad())
                step(10)
                check(drains.single().water == 125)
            }
            LIFT_PLATFORM -> {
                check(bench.loop && bench.hosts.size == 1)
                bench.prime()
                step(5)
                check(drains.single().water == 125 && nozzle.water == 0)
                bench.cells.getValue(bench.pump).power = 15
                step(77)
                check(nozzle.spilled == 0L && nozzle.throughput >= 250L)
                return
            }
            BALL_SPOUT -> {
                step(24)
                check(nozzle.water == 125 && nozzle.serveBall())
                step(1)
                check(nozzle.path.last().y in 2.66..3.1 && nozzle.flow == 25)
                step(9)
                check(nozzle.water == 0 && nozzle.spilled == 125L)
            }
            DIVING_PLATFORM -> {
                step(24)
                check(nozzle.water == 125 && nozzle.launchDive())
                step(10)
                check(nozzle.water == 0 && nozzle.spilled == 125L)
            }
            SPRAY_RING -> {
                step(26)
                check(nozzle.water == 100 && nozzle.flow == 0)
                nozzle.power = 7
                step(50)
                check(nozzle.path.ringStreams().size == 4 && drains.sumOf { it.water } == 600)
                nozzle.power = 15
                step(20)
                check(nozzle.path.ringStreams().size == 8 && drains.sumOf { it.water } == 1080)
                check(nozzle.spilled == 0L && drains.all { it.water > 0 })
                step(10)
            }
            else -> error(type)
        }
        // The second micro stop was released ten ticks early.
        val remainder = if (type == MOORING_JET) 10 else 0
        check(nozzle.path.isEmpty() && nozzle.throughput == (amount-remainder).toLong())
    }
}
