package net.omori_sunny.create_waterparked.content.river

import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext
import com.simibubi.create.content.redstone.displayLink.source.NumericSingleLineDisplaySource
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent

/** The board keeps a finish through the two-second pulse, then clears as the next crew starts. */
internal class RiverSprintDisplaySource : NumericSingleLineDisplaySource() {
    override fun provideLine(context: DisplayLinkContext, stats: DisplayTargetStats): MutableComponent {
        val marker = context.getSourceBlockEntity() as? RiverSprintBlockEntity
        val label = context.sourceConfig().getString("Label")
        val width = stats.maxColumns() - if (label.isEmpty()) 0 else label.length + 1
        // A blank line actively clears both sign faces and split flaps on reload.
        return Component.literal(RiverSprint.time(marker?.lastTicks ?: 0, width))
    }

    override fun allowsLabeling(context: DisplayLinkContext) = true
    override fun getPassiveRefreshTicks() = 100
}
