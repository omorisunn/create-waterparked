package net.omori_sunny.create_waterparked.content.park

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/** One watch owns its times. No per-player state or per-tick stack writes. */
internal data class StopwatchTime(val startedAt: Long = -1, val last: Long = 0, val best: Long = 0) {
    val running get() = startedAt >= 0

    fun start(now: Long) = if (running) this else copy(startedAt = now.coerceAtLeast(0))

    fun elapsed(now: Long) = if (running && now >= startedAt) now - startedAt else 0L

    fun stop(now: Long): StopwatchTime {
        val ticks = elapsed(now)
        // A save rollback or an item imported from a later world cannot set a zero-time record.
        if (ticks == 0L) return copy(startedAt = -1)
        return StopwatchTime(last = ticks, best = if (best <= 0) ticks else minOf(ticks, best))
    }

    companion object {
        val EMPTY = StopwatchTime()
        val CODEC: Codec<StopwatchTime> = RecordCodecBuilder.create { builder ->
            builder.group(
                Codec.LONG.fieldOf("started_at").forGetter(StopwatchTime::startedAt),
                Codec.LONG.fieldOf("last").forGetter(StopwatchTime::last),
                Codec.LONG.fieldOf("best").forGetter(StopwatchTime::best)
            ).apply(builder, ::StopwatchTime)
        }
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, StopwatchTime> = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, StopwatchTime::startedAt,
            ByteBufCodecs.VAR_LONG, StopwatchTime::last,
            ByteBufCodecs.VAR_LONG, StopwatchTime::best,
            ::StopwatchTime
        )

        fun format(ticks: Long): String {
            val minutes = ticks / 1200
            val seconds = (ticks / 20 % 60).toString().padStart(2, '0')
            val hundredths = (ticks % 20 * 5).toString().padStart(2, '0')
            return "$minutes:$seconds.$hundredths"
        }
    }
}
