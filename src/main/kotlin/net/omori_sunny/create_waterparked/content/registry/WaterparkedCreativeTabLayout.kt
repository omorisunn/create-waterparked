package net.omori_sunny.create_waterparked.content.registry

import dev.silvergold.simulatedcoasters.SimulatedCoasters
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeRules
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.micro.MicroRegistry
import net.omori_sunny.create_waterparked.content.pump.CreativePumpRegistry

internal class CreativeCatalog<T : Any>(val building: List<T>, val gear: List<T>) {
    val ordered = (building + gear).toSet()
    val ranks = ordered.withIndex().associate { it.value to it.index }
    init { check(ordered.size == building.size + gear.size) }

    fun <S> arrange(stacks: Collection<S>, empty: S, blade: T?, itemOf: (S) -> T): List<S> {
        val result = ArrayList<S>(stacks.size + 36)
        val blocks = ArrayList<S>()
        val tools = ArrayList<S>()
        for (stack in stacks) {
            val item = itemOf(stack)
            val rank = ranks[item]
            when {
                rank == null -> if (item != blade) result.add(stack)
                rank < building.size -> blocks.add(stack)
                else -> tools.add(stack)
            }
        }
        for (group in listOf(blocks, tools)) {
            if (group.isEmpty()) continue
            repeat((9 - result.size % 9) % 9 + 9) { result.add(empty) }
            group.sortBy { ranks.getValue(itemOf(it)) } // Stable: keep component variants.
            result.addAll(group)
        }
        return result
    }
}

object WaterparkedCreativeTabLayout {
    enum class Section(val sprite: String, val label: String) {
        BUILDING("banner_building", "create_waterparked.simulated_section.waterparked_building"),
        ITEMS("banner_items", "create_waterparked.simulated_section.waterparked_items")
    }

    // Rebuild if another attachment was registered after the first lookup.
    private class Catalogs(val attachmentCount: Int, val regular: CreativeCatalog<Item>, val full: CreativeCatalog<Item>, val blade: Item?)
    @Volatile private var cached: Catalogs? = null
    private fun catalogs(): Catalogs {
        val attachments = SlideAttachmentTypes.all()
        cached?.takeIf { it.attachmentCount == attachments.size }?.let { return it }
        val blade = attachments.firstOrNull { it.id.namespace == CreateWaterparked.ID && it.id.path == BladeRules.PATH }
        val building = buildList<Item> {
            addAll(listOf(ModItems.WATERSLIDE_TRACK, ModItems.WATERSLIDE_ANCHOR, ModItems.ROLLER_CONVEYOR,
                ModItems.SLIDE_DRAFTING_TABLE, CreativePumpRegistry.item.get()))
            attachments.forEach { if (it !== blade) add(it.item.get()) }
            addAll(MicroRegistry.orderedCreativeItems())
            addAll(net.omori_sunny.create_waterparked.content.parkwork.ParkworkRegistry.orderedCreativeItems())
            ModItems.poolArchitecture.mapTo(this) { it.get() }
        }.distinct()
        val gear = listOf(ModItems.SLIDE_SKETCH, ModItems.BRASS_PLIER, ModItems.INFLATABLE_BOAT_1X2,
            ModItems.INFLATABLE_BOAT_2X2, ModItems.COKE_TUBE_DRINK) + ModItems.parkGear
        val regular = CreativeCatalog(building, gear.distinct())
        val item = blade?.item?.get()
        val full = if (item == null) regular else CreativeCatalog(building + item, regular.gear)
        return Catalogs(attachments.size, regular, full, item).also { cached = it }
    }

    // Ponder registers its tags once: it must never see the seasonal catalog.
    val buildingItems get() = catalogs().regular.building
    val gearAndToolItems get() = catalogs().regular.gear
    val orderedItems get() = catalogs().regular.ordered
    internal fun creativeItems(showBlade: Boolean) = if (showBlade) catalogs().full.ordered else orderedItems
    internal fun isBlade(stack: ItemStack) = stack.item === catalogs().blade

    @JvmStatic fun isSimulatedCoastersTab(tab: CreativeModeTab) = tab === SimulatedCoasters.MAIN_CREATIVE_TAB.get()
    @JvmStatic fun sectionOf(stack: ItemStack): Section? = sectionOf(stack, catalogs().full)

    private fun sectionOf(stack: ItemStack, data: CreativeCatalog<Item>): Section? {
        if (stack.isEmpty) return null
        val rank = data.ranks[stack.item] ?: return null
        return if (rank < data.building.size) Section.BUILDING else Section.ITEMS
    }
    @JvmStatic fun isWaterparkedItem(stack: ItemStack) = sectionOf(stack) != null

    @JvmStatic @JvmOverloads fun arrange(stacks: Collection<ItemStack>, showBlade: Boolean = false): List<ItemStack> {
        val pair = catalogs()
        val data = if (showBlade) pair.full else pair.regular
        return data.arrange(stacks,ItemStack.EMPTY,pair.blade) { it.item }
    }

    /** Locate each first member in the actual menu, not the tab's original item collection. */
    @JvmStatic fun bannerRows(stacks: List<ItemStack>): Map<Section,Int> {
        val rows = java.util.EnumMap<Section,Int>(Section::class.java)
        val data = catalogs().full
        for (i in stacks.indices) {
            val section = sectionOf(stacks[i], data) ?: continue
            if (section in rows) continue
            rows[section] = if (i >= 9 && i % 9 == 0 && (i-9 until i).all { stacks[it].isEmpty }) i/9-1 else -1
            if (rows.size == Section.entries.size) break
        }
        return rows
    }
}
