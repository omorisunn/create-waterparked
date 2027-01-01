package net.omori_sunny.create_waterparked.content.food

import net.omori_sunny.create_waterparked.content.food.ShaverSlot.*
import kotlin.random.Random

object ShaverStockTest {
    private fun loaded(fruit: Flavour, n: Int = 2) = ShaverStock().apply {
        check(insert(SNOW, null, n, false) == n)
        check(insert(PAPER, null, n, false) == n)
        check(insert(FRUIT, fruit, n, false) == n)
    }

    private fun ShaverStock.snapshot() =
        ShaverSlot.entries.map { get(it) to flavour(it) } to (progress to signal)

    private fun ShaverStock.roundTrip() = ShaverStock().also {
        it.restore(get(SNOW), get(PAPER), get(FRUIT), fruit, ready, cone, progress)
        check(it.snapshot() == snapshot())
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val empty = ShaverStock()
        for (bad in listOf(Double.NaN, Double.NEGATIVE_INFINITY, -.005, 4800.0, Double.POSITIVE_INFINITY)) {
            empty.restore(-1, Int.MAX_VALUE, Int.MAX_VALUE, null, Int.MAX_VALUE, null, bad)
            check(empty[PAPER] == 16 && empty[SNOW] == 0 && empty.fruit == null && empty.ready == 0 && empty.progress == .0)
            empty.restore(16, 16, 1, Flavour.BERRY, 16, Flavour.MELON, bad)
            check(empty.signal == 15 && !empty.canWork && empty.progress == .0)
        }
        for (rpm in listOf(4, -8, 16, -32, 64, -128, 256)) {
            for (kind in Flavour.entries) {
                val stock = loaded(kind)
                check(!stock.advance(Float.NaN) && !stock.advance(Float.POSITIVE_INFINITY))
                val ticks = kotlin.math.ceil(ShaverStock.CYCLE / kotlin.math.abs(rpm)).toInt()
                repeat(ticks - 1) { check(!stock.advance(rpm.toFloat())) }
                check(stock.ready == 0 && stock[FRUIT] == 2)
                val midway = stock.snapshot()
                repeat(1000) { check(!stock.advance(0f)) }
                check(stock.snapshot() == midway)
                val resumed = stock.roundTrip()
                check(resumed.advance(-rpm.toFloat()) && resumed.cone == kind && resumed.ready == 1)
                check(resumed[SNOW] == 1 && resumed[PAPER] == 1 && resumed[FRUIT] == 1)
                check(!resumed.advance(1f) && resumed.progress > 0.0)
                check(resumed.remove(FRUIT, 1, false) == 1 && resumed.progress == 0.0)
                val other = Flavour.entries.first { it != kind }
                check(resumed.insert(FRUIT, other, 1, false) == 1)
                repeat(1000) { check(!resumed.advance(rpm.toFloat())) }
                check(resumed.remove(OUTPUT, 20, false) == 1 && resumed.canWork)
                repeat(ticks) { resumed.advance(rpm.toFloat()) }
                check(resumed.ready == 1 && resumed.cone == other && resumed.fruit == null)
            }
        }
        val full = loaded(Flavour.GLOW, 16)
        repeat(1200) { full.advance(64f) }
        check(full.ready == 16 && full.signal == 15 && !full.canWork)
        for (slot in listOf(FRUIT, PAPER, SNOW)) {
            check(full.insert(slot, if (slot == FRUIT) Flavour.GLOW else null, 20, false) == 16)
        }
        repeat(100) { check(!full.advance(128f)) }
        check(full[FRUIT] == 16 && full.progress == 0.0)

        val random = Random(42895)
        var machine = ShaverStock()
        var snow = 0
        var paper = 0
        val berries = IntArray(Flavour.entries.size)
        var served = 0
        repeat(160_000) { step ->
            val slot = ShaverSlot.entries.random(random)
            val n = random.nextInt(-2, 22)
            val preview = random.nextBoolean()
            val prior = machine.snapshot()
            val pending = random.nextInt(10)
            if (pending < 6) {
                machine.advance(random.nextInt(-2048, 2049).toFloat())
            } else if (pending < 8) {
                val kind = if (slot == FRUIT) Flavour.entries.random(random) else null
                val accepted = machine.insert(slot, kind, n, preview)
                if (!preview) when (slot) {
                    SNOW -> snow += accepted
                    PAPER -> paper += accepted
                    FRUIT -> berries[kind!!.ordinal] += accepted
                    OUTPUT -> check(accepted == 0)
                }
            } else {
                val kind = machine.flavour(slot)
                val taken = machine.remove(slot, n, preview)
                if (!preview && taken > 0) when (slot) {
                    SNOW -> snow -= taken
                    PAPER -> paper -= taken
                    FRUIT -> berries[kind!!.ordinal] -= taken
                    OUTPUT -> {
                        snow -= taken
                        paper -= taken
                        berries[kind!!.ordinal] -= taken
                        served += taken
                    }
                }
            }
            if (preview && pending >= 6) check(machine.snapshot() == prior)
            if (step % 83 == 0) machine = machine.roundTrip()
            check(snow == machine[SNOW] + machine.ready && paper == machine[PAPER] + machine.ready)
            for (kind in Flavour.entries) {
                val raw = if (kind == machine.fruit) machine[FRUIT] else 0
                val cones = if (kind == machine.cone) machine.ready else 0
                check(berries[kind.ordinal] == raw + cones)
            }
            check(machine.signal in 0..15 && machine.progress >= 0 && machine.progress < ShaverStock.CYCLE)
        }
        check(served > 1500)
        println("PASS ice shaver: 160000 transfers and speed changes, $served cones, 3 flavours, exact counts across reloads")
    }
}
