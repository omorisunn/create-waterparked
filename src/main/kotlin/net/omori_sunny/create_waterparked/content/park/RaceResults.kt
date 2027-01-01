package net.omori_sunny.create_waterparked.content.park

import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.UUIDUtil
import net.minecraft.resources.ResourceLocation
import java.util.UUID

private fun ticksCodec(minimum: Long) = Codec.LONG.validate { value ->
    if (value >= minimum) DataResult.success(value) else DataResult.error { "Invalid tick count $value" }
}

/** Only a platform launch stamps a watch. Its old personal time component remains readable unchanged. */
internal data class RaceStart(
    val level: ResourceLocation, val origin: BlockPos, val facing: Direction, val owner: UUID, val tick: Long
) {
    fun distanceTo(
        dimension: ResourceLocation, pad: BlockPos, padFace: Direction, swimmer: UUID, watch: StopwatchTime
    ): Int? {
        if (!watch.running || watch.startedAt != tick || owner != swimmer || level != dimension) return null
        if (!facing.axis.isHorizontal || padFace != facing.opposite) return null
        val x = pad.x.toLong() - origin.x
        val z = pad.z.toLong() - origin.z
        if (x * facing.stepZ != z * facing.stepX) return null
        val distance = x * facing.stepX + z * facing.stepZ
        return if (distance in 1..MAX_DISTANCE.toLong()) distance.toInt() else null
    }

    companion object {
        // The largest valid horizontal distance in a vanilla world.
        const val MAX_DISTANCE = 60_000_000
        val CODEC: Codec<RaceStart> = RecordCodecBuilder.create { b ->
            b.group(
                ResourceLocation.CODEC.fieldOf("level").forGetter(RaceStart::level),
                BlockPos.CODEC.fieldOf("origin").forGetter(RaceStart::origin),
                Direction.CODEC.fieldOf("facing").forGetter(RaceStart::facing),
                UUIDUtil.CODEC.fieldOf("swimmer").forGetter(RaceStart::owner),
                ticksCodec(0).fieldOf("started_at").forGetter(RaceStart::tick)
            ).apply(b, ::RaceStart)
        }
    }
}

/** The printed and client-visible representation has no account IDs or world coordinates. */
internal data class RaceLine(val name: String, val ticks: Long) {
    init {
        require(ticks > 0 && name.isNotEmpty() && name == cleanName(name))
    }

    /** Reserve the time column first, even on small Create flap displays. */
    fun text(rank: Int, columns: Int): String {
        if (columns <= 0) return ""
        val time = StopwatchTime.format(ticks)
        if (columns < time.length) return "-".repeat(columns)
        val number = "#$rank "
        if (columns < number.length + time.length) return time
        val room = columns - number.length - time.length - 1
        return if (room <= 0) number + time else number + name.take(room) + " " + time
    }

    companion object {
        fun cleanName(value: String): String = value.take(16).filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
        val CODEC: Codec<RaceLine> = RecordCodecBuilder.create { b ->
            b.group(
                Codec.string(1, 16).fieldOf("name").forGetter(RaceLine::name),
                ticksCodec(1).fieldOf("ticks").forGetter(RaceLine::ticks)
            ).apply(b) { name, ticks -> RaceLine(cleanName(name).ifEmpty { "_" }, ticks) }
        }
    }
}

internal data class RaceCard(val length: Int, val rows: List<RaceLine>) {
    companion object {
        const val CAPACITY = 3
        val CODEC: Codec<RaceCard> = RecordCodecBuilder.create { b ->
            b.group(
                Codec.intRange(1, RaceStart.MAX_DISTANCE).fieldOf("length").forGetter(RaceCard::length),
                RaceLine.CODEC.listOf(1, CAPACITY).fieldOf("rows").forGetter(RaceCard::rows)
            ).apply(b, ::RaceCard)
        }
    }
}

/** Fastest personal result per athlete, with earlier submissions winning ties. */
internal class RaceStandings private constructor(val length: Int, val leaders: List<Entry>) {
    data class Entry(val id: UUID, val result: RaceLine)
    val card: RaceCard? = if (leaders.isEmpty()) null else RaceCard(length, leaders.map(Entry::result))

    fun record(blocks: Int, swimmer: UUID, name: String, ticks: Long): RaceStandings {
        if (blocks !in 1..RaceStart.MAX_DISTANCE || ticks <= 0L || length != 0 && length != blocks) return this
        if (leaders.size == RaceCard.CAPACITY && ticks >= leaders.last().result.ticks) return this
        if (leaders.any { it.id == swimmer && it.result.ticks <= ticks }) return this
        val clean = RaceLine.cleanName(name)
        if (clean.isEmpty()) return this
        val next = leaders.filterNotTo(ArrayList(RaceCard.CAPACITY + 1)) { it.id == swimmer }
        val before = next.indexOfFirst { it.result.ticks > ticks }
        next.add(if (before < 0) next.size else before, Entry(swimmer, RaceLine(clean, ticks)))
        if (next.size > RaceCard.CAPACITY) next.removeAt(RaceCard.CAPACITY)
        return RaceStandings(blocks, next)
    }

    companion object {
        val EMPTY = RaceStandings(0, emptyList())
    }
}
