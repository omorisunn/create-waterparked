package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import kotlin.math.abs
import kotlin.math.ceil

/** Published values are immutable so Flywheel and the fallback renderer can share a sample. */
internal class RollerTargets(private val speeds: FloatArray) {
    operator fun get(slot: Int) = speeds[slot]
    fun matches(values: FloatArray) = speeds.contentEquals(values)
}

/** Collect the strongest load on each face and the strongest rider in a single pass along the run. */
internal class RollerTargetSampler {
    internal class Cell {
        private val upper = FloatArray(RollerConveyorSpin.ROLLER_COUNT)
        private val lower = FloatArray(upper.size)
        private val riders = FloatArray(upper.size)
        var targets = RollerTargets(upper.copyOf())
            private set

        fun clear() {
            upper.fill(0f)
            lower.fill(0f)
            riders.fill(0f)
        }

        fun publish(drive: Float) {
            for (slot in upper.indices) {
                val load = upper[slot] + lower[slot]
                val rider = riders[slot]
                val contact = if (abs(rider) > abs(load)) rider else load
                // Follow a faster load or a contact on the opposing face. Otherwise the shaft sets the pace.
                val driven = drive * contact >= 0f && abs(drive) > abs(contact)
                upper[slot] = (if (driven) drive else contact) * RollerConveyorSpin.ROLL_SPEED_PER_BLOCK
            }
            if (!targets.matches(upper)) targets = RollerTargets(upper.copyOf())
        }

        fun load(position: Float, speed: Float, underside: Boolean) =
            add(if (underside) lower else upper, position, if (underside) -speed else speed)

        fun rider(position: Float, speed: Float) = add(riders, position, speed)

        private fun add(slots: FloatArray, position: Float, speed: Float) {
            for (slot in slots.indices) {
                val gap = abs(position - RollerConveyorSpin.rollerSlice(slot))
                if (gap >= 1f) continue
                val value = speed * (1f - .75f * gap)
                if (abs(value) > abs(slots[slot])) slots[slot] = value
            }
        }
    }

    private var cells = arrayOf(Cell())
    private var lastTick = Int.MIN_VALUE
    private var lastOwner = 0
    private var lastInventory = 0
    private var lastVersion = 0
    private var lastLayout = 0
    private var lastRate = Float.NaN
    private var lastDrive = Float.NaN

    // Synchronized by the caller. Cache only numbers, never references to a level, entity or its loads.
    inline fun sample(
        tick: Int, owner: Any, inventory: Any?, version: Int, layout: Int, rate: Float, drive: Float = 0f,
        length: Int = 1, selected: Int = 0, collect: () -> Unit
    ): RollerTargets {
        val ownerId = System.identityHashCode(owner)
        val inventoryId = System.identityHashCode(inventory)
        if (tick == lastTick && ownerId == lastOwner && inventoryId == lastInventory &&
            version == lastVersion && layout == lastLayout && rate == lastRate &&
            drive == lastDrive && length == cells.size) return cells[selected].targets

        if (length != cells.size) cells = Array(length) { Cell() }
        else for (cell in cells) cell.clear()
        collect()
        for (cell in cells) cell.publish(drive)
        lastTick = tick
        lastOwner = ownerId
        lastInventory = inventoryId
        lastVersion = version
        lastLayout = layout
        lastRate = rate
        lastDrive = drive
        return cells[selected].targets
    }

    // A contact reaches less than one block from its centre, even on a long two-lane deck.
    fun load(position: Float, speed: Float, underside: Boolean) {
        if (speed == 0f || position <= -1f || position >= cells.size + 1f) return
        val centre = position.toInt()
        for (i in maxOf(0, centre - 1)..minOf(cells.lastIndex, centre + 1))
            cells[i].load(position - i, speed, underside)
    }

    // The local origin is the lower corner of cell zero. For a negative heading its entry plane is 1.
    fun rider(facing: Direction, bounds: AABB, centre: Double, speed: Float) {
        val alongX = facing.axis == Direction.Axis.X
        val lateralMin = if (alongX) bounds.minZ else bounds.minX
        val lateralMax = if (alongX) bounds.maxZ else bounds.maxX
        if (lateralMax <= 0.0 || lateralMin >= 1.0) return
        val min = if (alongX) bounds.minX else bounds.minZ
        val max = if (alongX) bounds.maxX else bounds.maxZ
        val positive = facing.axisDirection == Direction.AxisDirection.POSITIVE
        val first = maxOf(0.0, if (positive) min else 1 - max).toInt()
        val end = minOf(cells.size, ceil(if (positive) max else 1 - min).toInt())
        for (i in first until end)
            cells[i].rider((centre - i).toFloat().coerceIn(0f, 1f), speed)
    }
}
