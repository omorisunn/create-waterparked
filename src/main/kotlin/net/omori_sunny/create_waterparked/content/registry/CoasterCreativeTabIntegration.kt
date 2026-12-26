package net.omori_sunny.create_waterparked.content.registry

import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.CreativeModeTab.TabVisibility.*
import net.neoforged.fml.loading.FMLEnvironment
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeRules
import java.time.LocalDate
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item

object CoasterCreativeTabIntegration {
    @Volatile private var dirty = true
    private var checkedAt = 0L
    private var cachedDate: LocalDate = LocalDate.now()
    private var built: Boolean? = null

    fun isCrossBladeVisible(date: LocalDate = LocalDate.now()) =
        BladeRules.visible(date, ModClientConfig.showCrossBladeInCreativeTab())

    @JvmStatic fun invalidateVisibility() { dirty = true }

    private fun visible(): Boolean {
        val now = System.nanoTime()
        if (dirty || now - checkedAt >= 1_000_000_000L) {
            dirty = false
            cachedDate = LocalDate.now()
            checkedAt = now
        }
        return isCrossBladeVisible(cachedDate)
    }

    @JvmStatic fun needsRebuild() = built != visible()
    @JvmStatic fun builtWithBlade() = built == true

    @JvmStatic
    fun onBuildCreativeModeTabContents(event: BuildCreativeModeTabContentsEvent) {
        if (!WaterparkedCreativeTabLayout.isSimulatedCoastersTab(event.tab)) return
        val show = FMLEnvironment.dist.isClient && visible()
        if (!show) {
            event.parentEntries.filter(WaterparkedCreativeTabLayout::isBlade).forEach { event.remove(it, PARENT_TAB_ONLY) }
            event.searchEntries.filter(WaterparkedCreativeTabLayout::isBlade).forEach { event.remove(it, SEARCH_TAB_ONLY) }
        }
        for (item in WaterparkedCreativeTabLayout.creativeItems(show)) {
            val stack = ItemStack(item)
            if (item is InflatableBoat1x2Item) stack.set(DataComponents.DYED_COLOR, DyedItemColor(DyeColor.RED.textureDiffuseColor, true))
            val parent = stack in event.parentEntries
            val search = stack in event.searchEntries
            when {
                !parent && !search -> event.accept(stack, PARENT_AND_SEARCH_TABS)
                !parent -> event.accept(stack, PARENT_TAB_ONLY)
                !search -> event.accept(stack, SEARCH_TAB_ONLY)
            }
        }
        built = show
    }
}
