package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.roundToInt

/** A finite set of fixtures in an isolated Ponder scene. Only the
 * inlet and the unobstructed landing surfaces are scripted. The tanks, gate
 * timing, pressure cycle and flight curves are the ones used in the park. */
internal class FixtureBench(lesson: Lesson, whirlpoolSize: WorkSize = WorkSize.MEDIUM) {
    class Station(kind: WorkKind, val pos: BlockPos, val face: Direction, size: WorkSize = WorkSize.MEDIUM) {
        val cycle = WorkCycle(WorkSpec(kind,size))
        val spec get() = cycle.spec
        val inlet = if (kind.fixture?.topInlet == true) pos.above() else pos.below()
        var supply = 0
        var collect = false
        var occupied = false
        var bubbleRpm = 0f
        var strength = 0
        var sensor: Station? = null
        var powered: Boolean
            get() = strength > 0
            set(value) { strength = if (value) 15 else 0 }
        val ends = IntArray(spec.jets.size)
        val running get() = ends.any { it != 0 }

        fun frame(): IntArray {
            val snapshot = IntArray(if (running) 5+ends.size else 5)
            snapshot[0] = cycle.water
            snapshot[1] = cycle.phase.ordinal
            snapshot[2] = cycle.elapsed
            snapshot[3] = cycle.driveCode
            if (spec.kind == BUBBLE_LIFT && running) snapshot[4] = (bubbleRpm*64).roundToInt()
            if (running) ends.copyInto(snapshot,5)
            return snapshot
        }
    }

    val stations = buildList {
        fun mount(kind: WorkKind, pos: BlockPos) { add(Station(kind,pos,Direction.SOUTH)) }
        when (lesson) {
            H0 -> {
                val valve = BlockPos(6,4,7)
                mount(BRIDGE_SPOUT,valve.north(3))
                mount(SWITCH_SPOUT,valve)
                mount(RETURN_DRAIN,valve.east(2))
                mount(RETURN_DRAIN,valve.west(2))
            }
            H1 -> {
                val rotor = BlockPos(4,4,5)
                mount(INDEX_SPRINKLER,rotor)
                for (direction in Direction.Plane.HORIZONTAL) mount(RETURN_DRAIN,rotor.relative(direction,2))
                mount(PULSE_GEYSER,BlockPos(8,4,6))
            }
            H2 -> {
                for (x in listOf(4,6,8)) {
                    mount(RAFT_ARCH,BlockPos(x,3,2))
                    mount(RETURN_DRAIN,BlockPos(x,3,7))
                }
            }
            H3 -> {
                mount(DRENCH_TANK,BlockPos(6,5,5))
                mount(RETURN_DRAIN,BlockPos(6,2,5))
            }
            H6 -> {
                mount(ROCKING_TROUGH,BlockPos(6,6,5))
                for (x in listOf(7,5)) mount(ROCKING_TROUGH,BlockPos(x,4,5))
                for (x in listOf(8,6,4)) mount(RETURN_DRAIN,BlockPos(x,2,5))
            }
            H8 -> {
                for (x in listOf(4,8)) mount(TIMED_CURTAIN,BlockPos(x,5,5))
                for (x in listOf(4,8)) mount(RETURN_DRAIN,BlockPos(x,2,5))
            }
            H10 -> {
                mount(SURF_PAD,BlockPos(6,4,4))
                mount(TIMED_CURTAIN,BlockPos(5,4,4))
                last().sensor = first()
                mount(RETURN_DRAIN,BlockPos(6,4,7))
                mount(RETURN_DRAIN,BlockPos(5,2,4))
            }
            H14 -> mount(DIVING_PLATFORM,BlockPos(6,3,3))
            H16 -> mount(BALL_SPOUT,BlockPos(6,3,2))
            H26 -> mount(SWEEPER_JET,BlockPos(6,3,6))
            H24 -> add(Station(POLO_GOAL,BlockPos(6,3,3),Direction.SOUTH,WorkSize.LARGE))
            H28 -> mount(WATER_CANNON,BlockPos(6,3,3))
            H30 -> add(Station(BUBBLE_LIFT,BlockPos(6,2,6),Direction.EAST))
            H32 -> mount(MOORING_JET,BlockPos(6,3,4))
            H22 -> mount(WAVE_MAKER,BlockPos(6,2,2))
            H20 -> add(Station(WHIRLPOOL_JET,BlockPos(6,3,6),Direction.SOUTH,whirlpoolSize))
            H18 -> for (x in listOf(4,6,8)) {
                mount(LIFT_PLATFORM,BlockPos(x,3,5))
                mount(RETURN_DRAIN,BlockPos(x,3,6))
            }
            H12 -> {
                val top = BlockPos(6,5,5)
                mount(SPRAY_RING,top)
                for (x in -1..1) for (z in -1..1) if (x != 0 || z != 0)
                    mount(RETURN_DRAIN,top.offset(x,-3,z))
            }
            else -> error(lesson)
        }
    }
    operator fun get(kind: WorkKind) = stations.single { it.spec.kind == kind }
    val drains = stations.filter { it.spec.kind == RETURN_DRAIN }
    private var clock = 0L

    companion object {
        val start = Vec3(2.1,2.84,5.0)
        val end = Vec3(10.9,2.84,5.0)
        const val TRAVEL = 76
        fun boat(t: Int) = if (t > TRAVEL) null else
            AABB.ofSize(start.lerp(end,t.toDouble()/TRAVEL),1.0,.1875,1.0)
    }

    fun reset() {
        clock = 0L
        for (s in stations) {
            s.cycle.restore(0,0,0,0)
            s.supply = 0
            s.collect = false
            s.occupied = false
            s.bubbleRpm = 0f
            s.powered = false
            s.ends.fill(0)
        }
    }

    fun tick(boat: AABB? = null) {
        for (s in stations) {
            if (s.collect && clock%4L == 0L) s.supply += s.cycle.take(250,true)
            val fixture = s.spec.kind.fixture ?: continue
            s.ends.fill(0)
            if (s.supply > 0 && clock%4L == 0L)
                s.supply -= s.cycle.fill(minOf(s.supply,250),true)
            if (s.cycle.water == 0) continue
            if (s.spec.kind == MOORING_JET) {
                if (s.occupied && s.cycle.tick() > 0) {
                    val time = s.spec.jets.single().fallingTime(16*Mooring.WATERLINE)
                    s.ends[0] = -(time*ParkworkFlow.STEPS).roundToInt()
                }
                continue
            }
            if (s.spec.kind == BUBBLE_LIFT) {
                if (s.bubbleRpm != 0f && s.cycle.tick() > 0) {
                    val outlet = if (BubbleRise.reverse(s.bubbleRpm,s.strength)) 1 else 0
                    s.ends[outlet] = -(BubbleRise.CONTACT*ParkworkFlow.STEPS).toInt()
                }
                continue
            }
            if (s.spec.kind == LIFT_PLATFORM) s.cycle.advanceLift { _,_ -> true }
            s.cycle.wave?.let {
                if (it.rising(s.strength)) it.reserve(clock,s.face.ordinal,s.cycle.water)
            }
            val gate = s.cycle.raftGate
            if (gate != null && !s.powered && !gate.open(clock,s.face.ordinal) {
                boat != null && FixtureFlow.lane(s.pos.x+.5,s.pos.y.toDouble(),s.pos.z+.5,
                    s.face.stepX,s.face.stepZ,1).intersects(boat)
            }) continue
            // The final paid tick switches the next load to the opposite side.
            if (s.cycle.needsTrigger) s.cycle.advanceCurtain(if (s.sensor?.running == true) 15 else s.strength)
            val slot = if (s.spec.kind == WATER_CANNON) s.cycle.driveCode else fixture.outlet(s.strength,clock,s.cycle.tipRight)
            val ring = s.spec.kind == SPRAY_RING
            val parallel = s.spec.kind == RAFT_ARCH || s.spec.kind == SURF_PAD ||
                s.spec.kind == DIVING_PLATFORM || fixture.overhead
            val count = if (ring) SprayRing.open(s.strength) else if (parallel) s.spec.jets.size else 1
            val flow = if (ring) s.cycle.take(SprayRing.amount(count,1,s.cycle.water),true) else s.cycle.tick()
            if (flow == 0) continue
            if (s.cycle.sweep != null) {
                val angle = SweeperJet.advance(s.cycle.driveCode,s.powered,1)
                s.cycle.rotateTo(angle)
                val jet = SweeperJet.jets(1,angle)[0]
                // The pool is one block below. A redstone block touching
                // the north side also blocks the northward sweep.
                val pool = jet.fallingTime(-16.0/9)
                val lip = ParkworkFlow.point(jet,.0,s.face)
                val end = ParkworkFlow.point(jet,pool,s.face)
                val t = if (s.powered && end.z <= .0 && kotlin.math.abs(end.x-.5) <= .5-end.z)
                    pool*lip.z/(lip.z-end.z) else pool
                s.ends[0] = -(t*ParkworkFlow.STEPS).roundToInt()
                continue
            }
            for (index in 0 until count) {
                val i = (slot+index)%s.spec.jets.size
                val jet = s.spec.jets[i]
                val q = portion(flow,index,count)
                if (q == 0) continue
                val target = destination(s,jet)
                val end = if (s.spec.kind == WATER_CANNON && slot == 1) (16*4.5+jet.z)/-jet.dz
                else if (s.spec.kind == WATER_CANNON || s.spec.kind == POLO_GOAL || s.spec.kind == BALL_SPOUT || s.spec.kind == WHIRLPOOL_JET) jet.fallingTime(-16.0/9)
                else if (s.spec.kind == WAVE_MAKER) jet.fallingTime(128.0/9)
                else if (s.spec.kind == DIVING_PLATFORM) jet.fallingTime(14.0)
                else if (target == null) jet.end else {
                    target.cycle.fill(q,true)
                    val height = when (target.spec.kind) {
                        SWITCH_SPOUT -> 12.5
                        ROCKING_TROUGH -> 13.0
                        else -> 15.0
                    }
                    jet.fallingTime(height+16*(target.pos.y-s.pos.y))
                }
                s.ends[i] = (end*ParkworkFlow.STEPS).roundToInt() * if (target == null && s.spec.kind != WHIRLPOOL_JET &&
                    s.spec.kind != WATER_CANNON && s.spec.kind != POLO_GOAL && s.spec.kind != WAVE_MAKER) 1 else -1
            }
        }
        clock++
    }

    private fun destination(s: Station, jet: Jet): Station? {
        if (jet.straightUp || s.spec.kind == WATER_CANNON || s.spec.kind == POLO_GOAL || s.spec.kind == BALL_SPOUT || s.spec.kind == WHIRLPOOL_JET || s.spec.kind == WAVE_MAKER) return null
        if (jet.vertical) return stations.singleOrNull {
            it.pos.x == s.pos.x && it.pos.z == s.pos.z && it.pos.y < s.pos.y
        }
        val level = when (s.spec.kind) {
            ROCKING_TROUGH -> -2
            SPRAY_RING -> -3
            else -> 0
        }
        val landing = ParkworkFlow.point(jet,jet.fallingTime(16.0*(level+1)),s.face)
        val cell = s.pos.offset(BlockPos.containing(landing.x,level.toDouble(),landing.z))
        return stations.singleOrNull { it.pos == cell }
    }
}
