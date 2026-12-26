package net.omori_sunny.create_waterparked.ponder

import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import java.util.WeakHashMap

class PonderSlideEditUiElement {
    companion object {
        private val editing = WeakHashMap<PonderLevel,BlockPos>()
        @JvmStatic fun setPonderEdit(level: Level, anchor: BlockPos, enabled: Boolean) {
            if (level !is PonderLevel) return
            if (enabled) editing[level] = anchor.immutable() else editing.remove(level)
        }
        @JvmStatic fun ponderEditAnchorFor(level: Level): BlockPos? = if (level is PonderLevel) editing[level] else null
        internal fun clear() = editing.clear()
    }
}
