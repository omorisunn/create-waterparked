package net.omori_sunny.create_waterparked.content.attachment.station

import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext
import com.simibubi.create.content.redstone.displayLink.source.NumericSingleLineDisplaySource
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity

internal class InstrumentDisplaySource(private val kind: Instrument) : NumericSingleLineDisplaySource() {
    override fun getTranslationKey() = "${kind.id}_reading"

    override fun provideLine(context: DisplayLinkContext, stats: DisplayTargetStats): MutableComponent {
        val be = context.getSourceBlockEntity() as? SlideAttachmentBlockEntity
        val instrument = be?.attachment() as? SlideInstrument
        return Component.literal(if (instrument != null && instrument.kind == kind) instrument.display else "0")
    }

    override fun allowsLabeling(context: DisplayLinkContext) = true
    override fun getPassiveRefreshTicks() = 200
}
