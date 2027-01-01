package net.omori_sunny.create_waterparked.client.creative

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillSize
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.parkwork.WorkSize
import net.omori_sunny.create_waterparked.content.pool.PoolArchitecture
import java.util.IdentityHashMap

/** A screen-local view. Search, Ponder, JEI and the original creative tab keep all stacks. */
class CreativeVariants<T : Any> internal constructor(
    val visible: List<T>,
    val groups: Map<T, List<T>>
) {
    companion object {
        // Only known siblings. A name containing "red" or "micro" alone is not a family.
        internal val families = buildList {
            for (kind in WorkKind.entries) {
                val path = kind.name.lowercase()
                add(listOf(MicroPartDef.valueOf(kind.name).itemId) + WorkSize.entries.map { "${path}_${it.name.lowercase()}" })
            }
            add(RefillSize.entries.map { "${it.id}_attachment" })
            add(listOf("creative_pump", "micro_creative_pump"))
            add(listOf("inflatable_boat_1x2", "inflatable_boat_2x2"))
            add(listOf("brass_skylight", "smoked_brass_skylight"))
            for (shape in listOf("pool_tiles", "pool_tile_slab", "pool_tile_stairs"))
                add(DyeColor.entries.map { "${it.serializedName}_$shape" })
            for (part in listOf("beach_target", "pool_awning", "queue_post", "sun_lounger", "changing_curtain"))
                add(PoolArchitecture.awningColors.map { "${it.serializedName}_$part" })
        }
        private val familyByPath = buildMap {
            for ((index, family) in families.withIndex()) for (id in family) {
                check(put(id, index) == null) { "Repeated creative variant $id" }
            }
        }

        internal fun <T : Any> collect(stacks: Collection<T>, path: (T) -> String?): CreativeVariants<T> {
            val available = HashMap<Int, MutableList<T>>()
            val visible = ArrayList<T>(stacks.size)
            for (stack in stacks) {
                val family = familyByPath[path(stack)]
                if (family == null) {
                    visible.add(stack)
                    continue
                }
                val group = available.getOrPut(family) { ArrayList() }
                if (group.isEmpty() || group.size >= VariantGrid.CAPACITY) visible.add(stack)
                // Preserve additional component variants, even in a full 16-colour family.
                if (group.size < VariantGrid.CAPACITY) group.add(stack)
            }
            val groups = IdentityHashMap<T, List<T>>()
            for (members in available.values) if (members.size > 1) groups[members.first()] = members
            return CreativeVariants(visible, groups)
        }

        @JvmStatic fun compact(stacks: Collection<ItemStack>): CreativeVariants<ItemStack> =
            collect(stacks) {
                val id = BuiltInRegistries.ITEM.getKey(it.item)
                if (id.namespace == CreateWaterparked.ID) id.path else null
            }
    }
}
