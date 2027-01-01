package net.omori_sunny.create_waterparked.client.creative

import net.omori_sunny.create_waterparked.content.parkwork.WorkKind
import net.omori_sunny.create_waterparked.content.registry.CreativeCatalog

object CreativeVariantsTest {
    private data class Stack(val id: String, val dye: String? = null)

    @JvmStatic fun main(args: Array<String>) {
        val families = CreativeVariants.families
        check(families.size == WorkKind.entries.size + 12)
        val names = families.flatten()
        check(names.size == names.distinct().size)
        check(families.count { it.size == 4 } == WorkKind.entries.size + 1)
        check(families.filter { it.size == 16 }.map { it.first() } ==
            listOf("white_pool_tiles", "white_pool_tile_slab", "white_pool_tile_stairs"))
        check(families.count { it.size == 3 } == 5)
        check(listOf("micro_flume","flume_medium","flume_large","flume_jumbo") in families)
        check(listOf("slide_refill_micro_attachment", "slide_refill_medium_attachment",
            "slide_refill_large_attachment", "slide_refill_jumbo_attachment") in families)
        val blue = Stack("inflatable_boat_1x2", "blue")
        val red = Stack("inflatable_boat_1x2", "red")
        val input = listOf(Stack("other:micro_flume"), Stack("tool"), blue, red) +
            names.filterNot { it == blue.id }.map { Stack(it) } + Stack("end")
        val original = input.toList()
        val folded = CreativeVariants.collect(input) { it.id }
        check(input == original && folded.groups.size == families.size)
        check(folded.visible.first().id == "other:micro_flume" && folded.visible.last().id == "end")
        check(folded.visible.size == families.size + 3)
        check(folded.groups.getValue(blue)[1] === red)
        check(folded.groups[blue.copy()] == null)
        val unfolded = folded.visible.flatMap { folded.groups[it] ?: listOf(it) }
        check(unfolded.size == original.size && unfolded.toSet() == original.toSet())
        check(CreativeVariants.collect(listOf("flume_jumbo")) { it }.groups.isEmpty())
        val withExtra = families.first { it.size == 16 }.map { Stack(it) } + Stack("red_pool_tiles", "named")
        val full = CreativeVariants.collect(withExtra) { it.id }
        check(full.visible.size == 2 && full.visible.last() === withExtra.last())
        val catalog = CreativeCatalog(names.filterNot { it.startsWith("inflatable_boat") },
            names.filter { it.startsWith("inflatable_boat") })
        val rows = catalog.arrange(folded.visible, Stack(""), null) { it.id }
        check(rows.indexOf(blue) % 9 == 0 && rows[rows.indexOf(blue) - 9].id.isEmpty())

        var checked = 0
        for (height in listOf(180, 181, 202, 270, 360, 540, 1080)) {
            val top = (height - 136) / 2
            for (size in 2..16) for (slot in 0 until 45) {
                val anchorX = 8 + 18 * (slot % 9)
                val anchorY = 17 + 18 * (slot / 9)
                val grid = VariantGrid(anchorX, anchorY, top, size)
                check(grid.y + top >= 0 && grid.y + grid.height == anchorY)
                check(grid.x >= 8 && grid.x + grid.width <= 170)
                for (x in anchorX until anchorX + 18) {
                    check(grid.onSource(x, anchorY))
                    check(grid.covers(x, anchorY - 1) && !grid.covers(x, anchorY))
                }
                for (i in 0 until size) for (d in listOf(0, 9, 17))
                    check(grid.indexAt(grid.cellX(i) + d, grid.cellY(i) + d) == i)
                check(grid.indexAt(grid.x - 1, grid.y) < 0 && grid.indexAt(grid.x + grid.width, grid.y) < 0)
                check(grid.indexAt(anchorX, anchorY) < 0)
                if (size in 9..15) check(grid.indexAt(grid.cellX(size), grid.cellY(size)) < 0)
                checked++
            }
        }
        println("PASS: ${families.size} creative groups, ${names.size} item paths, stacks preserved, $checked tray layouts")
    }
}
