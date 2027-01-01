package net.omori_sunny.create_waterparked.content.park

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import java.util.UUID
import kotlin.random.Random

object RaceResultsTest {
    @JvmStatic
    fun main(args: Array<String>) {
        lanes()
        records()
        cards()
        println("PASS: straight lanes, stamped starts, 20000 podium transitions, bounded printing and display widths")
    }

    private fun lanes() {
        val id = UUID(7, 9)
        val level = ResourceLocation.withDefaultNamespace("overworld")
        val base = BlockPos(12, 68, -14)
        val running = StopwatchTime.EMPTY.start(101)
        for (direction in Direction.entries) {
            val start = RaceStart(level, base, direction, id, 101)
            val json = RaceStart.CODEC.encodeStart(JsonOps.INSTANCE, start).getOrThrow()
            check(RaceStart.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow() == start)
            val far = base.relative(direction, 25).below()
            fun distance(pos: BlockPos, facing: Direction = direction.opposite) =
                start.distanceTo(level, pos, facing, id, running)
            if (direction.axis.isVertical) {
                check(distance(far) == null)
                continue
            }
            check(distance(far) == 25)
            check(distance(base) == null && distance(base.above()) == null)
            check(distance(far, direction) == null)
            check(distance(far.relative(direction.clockWise)) == null)
            check(distance(base.relative(direction.opposite, 5)) == null)
            check(start.distanceTo(level, far, direction.opposite, UUID(2, 5), running) == null)
            check(start.distanceTo(level, far, direction.opposite, id, running.stop(300)) == null)
            check(start.distanceTo(level, far, direction.opposite, id, StopwatchTime(105)) == null)
            check(start.distanceTo(ResourceLocation.withDefaultNamespace("the_end"), far, direction.opposite, id, running) == null)
        }
        val east = RaceStart(level, BlockPos(Int.MIN_VALUE, 0, 0), Direction.EAST, id, 101)
        check(east.distanceTo(level, BlockPos(Int.MAX_VALUE, 0, 0), Direction.WEST, id, running) == null)
    }

    private fun records() {
        val people = List(13) { UUID(0L, it.toLong()) }
        val empty = RaceStandings.EMPTY
        check(empty.card == null)
        for (length in listOf(-1, 0, 60_000_001)) check(empty.record(length, people[1], "One", 100) === empty)
        check(empty.record(25, people[0], "", 99) === empty)
        check(empty.record(25, people[1], "One", 0) === empty)
        val first = empty.record(25, people[1], "One", 100)
        val second = first.record(25, people[2], "Two", 100)
        check(second.leaders.first().id == people[1])
        check(second.record(25, people[1], "Updated", 100) === second)
        check(second.record(15, people[1], "Updated", 1) === second)
        check(second.record(25, people[2], "Faster", 99).leaders.first().result == RaceLine("Faster", 99))
        check(first.card?.rows == listOf(RaceLine("One", 100)))
        data class Best(val id: UUID, val result: RaceLine, val order: Int)
        val random = Random(3045)
        repeat(250) {
            val all = mutableMapOf<UUID, Best>()
            var board = empty
            repeat(80) { order ->
                val id = people.random(random)
                val ticks = random.nextLong(1, 36)
                val name = "swimmer_$order"
                if (ticks < (all[id]?.result?.ticks ?: Long.MAX_VALUE))
                    all[id] = Best(id, RaceLine(name, ticks), order)
                board = board.record(25, id, name, ticks)
                val podium = all.values.sortedWith(compareBy({ it.result.ticks }, Best::order)).take(3)
                check(board.leaders == podium.map { RaceStandings.Entry(it.id, it.result) })
            }
        }
    }

    private fun cards() {
        val card = RaceCard(15, listOf(RaceLine("Mei", 1), RaceLine("LongPlayerName12", 60), RaceLine("Diver", Long.MAX_VALUE)))
        val json = RaceCard.CODEC.encodeStart(JsonOps.INSTANCE, card).getOrThrow()
        check(RaceCard.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow() == card)
        for ((i, row) in card.rows.withIndex()) {
            val time = StopwatchTime.format(row.ticks)
            for (columns in 0..78) {
                val text = row.text(i + 1, columns)
                check(text.length <= columns && (text.endsWith(time) || text.all { it == '-' }))
            }
        }
        for (bad in listOf(
            """{"length":0,"rows":[]}""", """{"length":15,"rows":[]}""",
            """{"length":15,"rows":[{"name":"Bad","ticks":-1}]}""",
            """{"length":15,"rows":[{"name":"12345678912345678","ticks":12}]}"""
        )) check(RaceCard.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(bad)).error().isPresent)
        json.asJsonObject.getAsJsonArray("rows").apply { add(get(0)) }
        check(RaceCard.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent)
        check(RaceLine.cleanName("A§\nB.-_1 ") == "AB.-_1")
    }
}
