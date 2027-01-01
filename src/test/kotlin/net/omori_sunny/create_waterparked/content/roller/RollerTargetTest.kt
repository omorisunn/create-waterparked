package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorSpin
import net.omori_sunny.create_waterparked.client.flywheel.RollerTargetSampler
import kotlin.math.abs
import kotlin.random.Random

internal object RollerTargetTest {
    private data class Load(val position: Float, val speed: Float, val underside: Boolean)

    fun run() {
        val random = Random(0x517)
        val sampler = RollerTargetSampler()
        val owner = Any()
        val inventory = Any()
        val unit = AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)
        for (heading in Direction.Plane.HORIZONTAL) for (rpm in listOf(-128f, 0f, 128f)) {
            val drive = RollerMotion.shaftSpeed(heading, rpm, assembled = true, virtual = false)
            repeat(100) { version ->
                val rate = if (version % 3 == 0) .7f else 1f
                val loads = List(version % 32) {
                    Load(random.nextFloat() * 5 - 2, drive + random.nextFloat() - .5f, random.nextBoolean())
                }
                val riders = List(version % 5) { Load(random.nextFloat(), drive, random.nextBoolean()) }
                val actual = sampler.sample(rpm.toInt(), owner, inventory, version, heading.ordinal, rate) {
                    for (load in loads) sampler.load(load.position, load.speed * rate, load.underside)
                    for (rider in riders) sampler.rider(heading, unit, rider.position.toDouble(),
                        rider.speed * rate * if (rider.underside) -1f else 1f)
                }
                for (slot in 0 until RollerConveyorSpin.ROLLER_COUNT) {
                    val expected = reference(loads, riders, slot, rate)
                    check(actual[slot] == expected) { "Mismatch at $heading, $rpm rpm, slot $slot: ${actual[slot]} vs $expected" }
                }
            }
        }
        sharedRun()
        powered()
        reuse()
        interpolation()
        instances()
    }

    // Original per-slot algorithm. The two lane winners are added before competing with riders.
    private fun reference(loads: List<Load>, riders: List<Load>, slot: Int, rate: Float): Float {
        val byLane = FloatArray(2)
        val slice = RollerConveyorSpin.rollerSlice(slot)
        fun contribution(load: Load): Float {
            val gap = abs(load.position - slice)
            if (gap >= 1f) return 0f
            val signed = if (load.underside) -load.speed else load.speed
            return signed * rate * (1f - .75f * gap)
        }
        for (load in loads) {
            val lane = if (load.underside) 1 else 0
            val speed = contribution(load)
            if (abs(speed) > abs(byLane[lane])) byLane[lane] = speed
        }
        var total = byLane.sum()
        for (rider in riders) {
            val speed = contribution(rider)
            if (abs(speed) > abs(total)) total = speed
        }
        return total * RollerConveyorSpin.ROLL_SPEED_PER_BLOCK
    }

    private fun sharedRun() {
        val random = Random(103)
        val sampler = RollerTargetSampler()
        val inventory = Any()
        for (heading in Direction.Plane.HORIZONTAL) for (length in listOf(2, 3, 17, 64, 256)) {
            val contacts = List(length * 2) {
                Load(random.nextFloat() * (length + 2) - 1, random.nextFloat() - .5f, random.nextBoolean())
            }
            // Include exact end boundaries, straddling hulls and a rider touching only the side of the strip.
            val riders = List(24) { i ->
                val p = when (i) { 0 -> 0.0; 1 -> length.toDouble(); else -> random.nextDouble(-1.0, length + 1.0) }
                val side = if (i == 2) 1.0 else .0
                val x = .5 + (p - .5) * heading.stepX + side * heading.stepZ
                val z = .5 + (p - .5) * heading.stepZ + side * heading.stepX
                val reach = if (i < 3) .5 else random.nextDouble(.1, 1.2)
                val bounds = AABB(x - reach, 0.0, z - reach, x + reach, 1.0, z + reach)
                Triple(bounds, p, random.nextFloat() - .5f)
            }
            var scans = 0
            val rate = .625f
            for (i in (0 until length).shuffled(random)) {
                val actual = sampler.sample(4, this, inventory, 8, heading.ordinal, rate, length = length, selected = i) {
                    scans++
                    for (load in contacts) sampler.load(load.position, load.speed * rate, load.underside)
                    for ((box, centre, speed) in riders) sampler.rider(heading, box, centre, speed * rate)
                }
                val x = i.toDouble() * heading.stepX
                val z = i.toDouble() * heading.stepZ
                val cell = AABB(x, 0.0, z, x + 1, 1.0, z + 1)
                val localRiders = riders.filter { it.first.intersects(cell) }.map { (_, centre, speed) ->
                    Load((centre - i).toFloat().coerceIn(0f, 1f), speed, false)
                }
                val localLoads = contacts.map { it.copy(position = it.position - i) }
                for (slot in 0 until RollerConveyorSpin.ROLLER_COUNT) {
                    val expected = reference(localLoads, localRiders, slot, rate)
                    check(actual[slot] == expected) { "Run mismatch at $heading cell $i/$length slot $slot" }
                }
            }
            check(scans == 1)
        }
    }

    private fun powered() {
        val sampler = RollerTargetSampler()
        val factor = RollerConveyorSpin.ROLL_SPEED_PER_BLOCK
        val circumference = RollerConveyorSpin.SPINDLE_FACES * RollerConveyorSpin.SPINDLE_SIDE
        check(circumference == 7.0)
        check(abs(factor * circumference / 16 / 20 - 360) < .001)
        fun sample(drive: Float, version: Int = 0, collect: () -> Unit = {}) =
            sampler.sample(0, this, null, version, 0, 1f, drive, collect = collect)
        for (drive in listOf(.125f, -.125f, 0f)) {
            val empty = sample(drive)
            for (slot in 0 until RollerConveyorSpin.ROLLER_COUNT) check(empty[slot] == drive * factor)
        }
        val location = RollerConveyorSpin.rollerSlice(2)
        val slower = sample(.125f, 1) { sampler.load(location, .0625f, false) }
        val faster = sample(.125f, 2) { sampler.load(location, .25f, false) }
        val under = sample(.125f, 3) { sampler.load(location, .125f, true) }
        check(slower[2] == .125f * factor && faster[2] == .25f * factor && under[2] == -.125f * factor)
    }

    private fun reuse() {
        val sampler = RollerTargetSampler()
        val owner = Any()
        val inventory = Any()
        var scans = 0
        fun read(tick: Int = 0, segment: Any = owner, loads: Any? = inventory, version: Int = 0,
                 index: Int = 0, rate: Float = 1f, speed: Float = .2f) =
            sampler.sample(tick, segment, loads, version, index, rate) {
                scans++
                if (loads != null) sampler.load(.5f, speed * rate, false)
            }

        val first = read()
        val before = first[0]
        repeat(100) { check(read() === first) }
        check(scans == 1)
        val changed = read(version = 1, speed = -.2f)
        check(changed[0] == -before && first[0] == before)
        check(read(version = 2, speed = -.2f) === changed) // identical values reuse immutable storage
        check(read(version = 2, loads = null)[0] == 0f)
        read(version = 2)
        read(version = 2, index = 3)
        read(version = 2, index = 3, tick = 2)
        read(version = 2, index = 3, tick = 2, rate = .5f)
        read(version = 2, index = 3, tick = 2, rate = .5f, segment = Any())
        check(scans == 9)
    }

    private fun instances() {
        // The fallback renderer yaws a local X shaft. Flywheel uses the same yawed axis directly.
        for (heading in Direction.Plane.HORIZONTAL) {
            val axis = Vec3(1.0, 0.0, 0.0).yRot(-heading.toYRot() * net.minecraft.util.Mth.DEG_TO_RAD)
            check(abs(axis.x - heading.stepZ) < 1e-6 && abs(axis.z + heading.stepX) < 1e-6)
            val angle = RollerConveyorSpin.localHingeAngle(heading, -23.5f)
            val rotation = axis.scale(angle.toDouble())
            check(abs(rotation.x + 23.5 * abs(heading.stepZ)) < 1e-5)
            check(abs(rotation.z + 23.5 * abs(heading.stepX)) < 1e-5)
        }

        val key = BlockPos(-301, 41, 322)
        val cursor = key.mutable()
        val initial = RollerConveyorSpin.frame(cursor, 0.0)
        cursor.move(Direction.SOUTH)
        check(RollerConveyorSpin.frame(cursor, 0.0) !== initial)
        check(RollerConveyorSpin.frame(key, 0.0) === initial)
        val applied = Array(RollerConveyorSpin.ROLLER_COUNT) { initial.advance(it, 0f, 0.0) }
        for (i in 1..100) {
            val time = i.toDouble()
            val frame = RollerConveyorSpin.frame(key, time)
            check(frame === initial)
            for (slot in applied.indices) {
                val spin = frame.advance(slot, if (slot == 2) 100f else 0f, time)
                if (slot != 2 || i > 50) check(spin === applied[slot])
                else if (i == 1) check(spin !== applied[slot])
                applied[slot] = spin
            }
        }
        // A sweep also releases old animation state after the render clock rolls back.
        val later = RollerConveyorSpin.frame(BlockPos.ZERO, 1000.0)
        check(RollerConveyorSpin.frame(key, 1020.0) !== initial)
        RollerConveyorSpin.frame(key.above(), 0.0)
        check(RollerConveyorSpin.frame(BlockPos.ZERO, 0.0) !== later)
        RollerConveyorSpin.clear()
    }

    private fun interpolation() {
        val key = BlockPos(442, 46, 0)
        val target = 100f
        fun advance(goal: Float, ticks: Double) = RollerConveyorSpin.frame(key, ticks).advance(0, goal, ticks)
        var spin = advance(target, 0.0)
        var angle = 0f
        repeat(9) { frame ->
            val ticks = (frame + 1) / 3.0
            val next = advance(target, ticks)
            check(next.speed > spin.speed && next.speed < target)
            angle += (spin.speed + next.speed) * .5f / 60f
            val rendered = next.angleAt(ticks)
            check(abs((rendered - angle + 180f).mod(360f) - 180f) < .001f)
            spin = next
        }
        val rebased = advance(target, 1.0)
        check(rebased.speed == spin.speed)
        check(abs((rebased.angleAt(1.0) - angle + 180f).mod(360f) - 180f) < .001f)
        check(advance(-target, 1.0) === rebased)
        val braking = advance(-target, 2.0)
        check(braking.speed < rebased.speed)
        RollerConveyorSpin.clear()
        val replacement = advance(target, 0.0)
        check(replacement.speed == 0f && replacement.offset == 0f)
        RollerConveyorSpin.clear()
    }
}
