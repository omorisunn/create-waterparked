package net.omori_sunny.create_waterparked.parkwork

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation
import com.simibubi.create.api.equipment.goggles.IProxyHoveringInformation
import com.simibubi.create.foundation.item.TooltipHelper
import net.omori_sunny.create_waterparked.content.goggleCalls
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity.Frame
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.pump.CreativePumpBlockEntity
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual

object FacilityGogglesTest {
    private fun Class<*>.calls(method: String = "addToGoggleTooltip") = goggleCalls(method).map { it.name }

    private fun createIntegration() {
        val missing = buildList {
            for (host in listOf(ParkworkBlockEntity::class.java, WheelEntity::class.java, MicroWaterparkBlockEntity::class.java)) {
                val calls = host.calls()
                if (calls.count { it == "containedFluidTooltip" } != 1) add("${host.simpleName} native tank")
                if (host == WheelEntity::class.java) {
                    if (calls.count { it == "addToGoggleTooltip" } != 1) add("one kinetic parent tooltip")
                    if ("getSpeed" !in calls || "getFormattedSpeedText" !in calls) add("actual wheel RPM")
                }
            }
            val pump = CreativePumpBlockEntity::class.java
            if (!IHaveGoggleInformation::class.java.isAssignableFrom(pump)) add("creative pump goggles")
            if (pump.calls().any { it == "containedFluidTooltip" || it == "output" }) add("unbounded source without capacity")
            val micro = MicroWaterparkBlockEntity::class.java.calls()
            if ("creativePumpGoggles" !in pump.calls() || "creativePumpGoggles" !in micro) add("shared source readout")
            if ("getCapability" in micro) add("local micro reading")
            val cell = SpillwayCell::class.java
            if (!IProxyHoveringInformation::class.java.isAssignableFrom(cell) || "root" !in cell.calls("getInformationSource"))
                add("loaded spillway owner")
            if (SpillwayRows::class.java.calls("tick").none { it.startsWith("syncSpillway") }) add("settled spillway readings")
            if (ParkworkBlockEntity::class.java.calls("writeClient").none { it.startsWith("observeClientTag") } ||
                WheelEntity::class.java.calls("write").none { it.startsWith("observeClientTag") } ||
                "observeMicroTag" !in MicroWaterparkBlockEntity::class.java.calls("getUpdateTag"))
                add("join between tank broadcasts")
        }
        check(missing.isEmpty()) { "Missing: ${missing.joinToString()}" }
    }

    private fun bucketLevels() {
        for (capacity in listOf(500, 2000, 8000, 18000)) {
            fun verify(amount: Int, phase: Phase, percent: Int) {
                val text = bucketGoggles(amount, capacity, phase).string()
                check(TooltipHelper.makeProgressBar(10, percent / 10) in text && text.endsWith("$percent%")) { text }
            }
            verify(0, Phase.FILL, 0)
            verify(capacity / 4, Phase.FILL, 50)
            verify(capacity / 2 - 1, Phase.FILL, 99)
            verify(capacity / 2, Phase.FILL, 100)
            verify(capacity, Phase.FILL, 100)
            verify(capacity / 2, Phase.TIP, 100)
            verify(1, Phase.DUMP, 100)
            check('%' !in bucketGoggles(0, capacity, Phase.RETURN).string())
        }
    }

    private fun selectedSlot() {
        val grid = MicroGrid()
        val frames = arrayOfNulls<Frame>(27)
        val custom = object : FluidKey {}
        fun read(slot: Int?) = microGoggles(grid, frames, slot)
        fun show(i: Int, state: Visual) { frames[i] = Frame(state, 1L, 0.0, 0.0) }
        val empty = Visual(0, 0, 0, BucketPhase.FILL, 0L, false, false, emptyList())
        check(MicroPartDef.entries.size == 13 + WaterFixture.entries.size)
        // A part ID is independent of its slot. Reuse the final cell once the grid is full.
        for (part in MicroPartDef.entries) {
            val i = minOf(part.ordinal,frames.lastIndex)
            if (i == frames.lastIndex) {
                grid.remove(i)
                frames[i] = null
            }
            check(grid.put(i, part.word(MicroFace.N)))
            check(read(i) == null) // No client frame yet.
            show(i, empty)
            if (part == MicroPartDef.CREATIVE_PUMP) {
                check(read(i) == MicroGauge.Source(null, false))
                for (active in listOf(false, true)) {
                    show(i, empty.copy(selected = custom, active = active))
                    check(read(i) == MicroGauge.Source(custom, active))
                }
                continue
            }
            check((read(i) as MicroGauge.Tank).amount == 0)
            show(i, empty.copy(water = part.capacity, content = custom))
            val tank = read(i) as MicroGauge.Tank
            check(tank.amount == part.capacity && tank.capacity == part.capacity && tank.fluid === custom)
            check(grid[i]!!.water == 0) // Never read or mutate the stale grid contents.
        }
        val bucket = MicroPartDef.TIPPING_BUCKET.ordinal
        for (phase in BucketPhase.entries) {
            show(bucket, empty.copy(water = 250, content = PlainWater, phase = phase))
            val tank = read(bucket) as MicroGauge.Tank
            check(tank.amount == 250 && tank.capacity == 500 && tank.phase?.name == phase.name)
        }
        val wheel = MicroPartDef.SPLASH_WHEEL.ordinal
        show(wheel, empty.copy(speed = -36000))
        check((read(wheel) as MicroGauge.Tank).rpm == -120f)
        check((read(0) as MicroGauge.Tank).fluid === custom && (read(0) as MicroGauge.Tank).rpm == null)
        grid.remove(frames.lastIndex)
        check(read(null) == null && read(26) == null && read(-1) == null && read(27) == null)
        grid.remove(0)
        check(read(0) == null)
    }

    private fun spillwayReadings() {
        val root = WorkCycle(WorkSpec(WorkKind.FLUME_SPILLWAY, WorkSize.LARGE))
        root.layout = root.layout!!.extend(1)!!
        check(root.capacity == 9000)
        var last = IntArray(5)
        val sent = mutableListOf<Pair<Long, Int>>()
        fun tick(t: Long, amount: Int) {
            root.restore(amount, 0, 0, 0)
            if (root.spillwaySyncDue(t, last)) {
                last = intArrayOf(root.water, 0, 0, 0, 0)
                sent += t to root.water
            }
        }
        tick(0, 0)
        for (t in 1L..8L) tick(t, (root.capacity - t).toInt())
        for (t in 9L..20L) tick(t, 8991) // Stopped between updates, still flush the final 1 mB change.
        for (t in 21L..25L) tick(t, 0)
        check(sent == listOf(4L to 8996, 8L to 8992, 12L to 8991, 21L to 0)) { sent }
        // A joining client saw 1 mB in its initial tag. No previous viewer saw that short-lived volume.
        tick(26, 1)
        last = root.afterClientTag(last)
        tick(27, 0)
        last = root.afterClientTag(last)
        tick(28, 0)
        check(sent.size == 5 && sent.last() == (27L to 0))
    }

    private fun joiningObservers() {
        check(WorkSpec.all.size == 21 + WaterFixture.entries.size * 3)
        for (spec in WorkSpec.all) {
            val cycle = WorkCycle(spec)
            for (amount in listOf(0, spec.capacity / 2, spec.capacity)) {
                cycle.restore(amount, 0, 0, 0)
                val previous = intArrayOf(amount, 0, 0, 0, 0)
                check(cycle.capacity == spec.capacity && cycle.afterClientTag(previous) === previous)
                cycle.restore(if (amount == 0) 1 else amount - 1, 0, 0, 0)
                val pending = cycle.afterClientTag(previous)
                cycle.restore(amount, 0, 0, 0)
                check(!cycle.afterClientTag(pending).contentEquals(previous))
            }
        }
        val old = Visual(3, 0, 0, BucketPhase.FILL, 0L, false, false, emptyList())
        val slots = arrayOfNulls<Visual>(27)
        slots[2] = old; slots[3] = old
        slots.observeMicroTag(2, old.copy())
        check(slots[2] === old)
        slots.observeMicroTag(2, old.copy(water = 4))
        slots.observeMicroTag(2, old)
        check(slots[2] == null && slots[3] === old)
        slots.observeMicroTag(3, old.copy(content = object : FluidKey {}))
        check(slots[3] == null)
    }

    @JvmStatic fun main(args: Array<String>) {
        createIntegration()
        bucketLevels()
        selectedSlot()
        spillwayReadings()
        joiningObservers()
        FlumeTest.run()
        println("PASS: ${WorkSpec.all.size} native tanks, kinetic wheel, 4 bucket sizes, ${MicroPartDef.entries.size} micro parts, infinite sources, spillway deltas and late joins")
    }
}
