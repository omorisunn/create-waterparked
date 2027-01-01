package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.behaviour.display.DisplaySource
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.omori_sunny.create_waterparked.content.park.RaceCard

/** Always blank freed rows when a scoreboard has been cleared. */
internal class RaceDisplaySource : DisplaySource() {
    override fun getPassiveRefreshTicks() = 200

    override fun provideText(context: DisplayLinkContext, stats: DisplayTargetStats): List<MutableComponent> =
        lines((context.getSourceBlockEntity() as? BrassScoreboardBlockEntity)?.card, stats.maxRows(), stats.maxColumns())

    internal fun lines(card: RaceCard?, rows: Int, columns: Int) =
        List(rows.coerceIn(0, RaceCard.CAPACITY)) { i ->
            val line = card?.rows?.getOrNull(i)?.text(i + 1, columns)
            Component.literal(line.orEmpty())
        }
}
