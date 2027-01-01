package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import java.nio.file.Path

/** Read the exact distributed structures. Offsets are measured from the northwest corner of Driftwater. */
internal object ParkRouteTest {
    private data class Cell(val x: Int, val y: Int, val z: Int) {
        fun up(by: Int) = copy(y = y + by)
    }

    private fun overlay(world: MutableMap<Cell, CompoundTag>, file: String, dx: Int, dz: Int) {
        val structure = NbtIo.readCompressed(Path.of("examples", file), NbtAccounter.create(8L * 1024 * 1024))
        val palette = structure.getList("palette", Tag.TAG_COMPOUND.toInt())
        val size = structure.getList("size", Tag.TAG_INT.toInt())
        check(structure.getList("entities", Tag.TAG_COMPOUND.toInt()).isEmpty())
        for (entry in structure.getList("blocks", Tag.TAG_COMPOUND.toInt())) {
            val tag = entry as CompoundTag
            check(!tag.contains("nbt")) { "Unexpected block entity data in $file" }
            val pos = tag.getList("pos", Tag.TAG_INT.toInt())
            check((0..2).all { pos.getInt(it) in 0 until size.getInt(it) })
            val cell = Cell(pos.getInt(0) + dx, pos.getInt(1), pos.getInt(2) + dz)
            val state = palette.getCompound(tag.getInt("state"))
            val block = state.getString("Name").substringAfter(':')
            check(block.isNotEmpty() && block !in listOf("air", "structure_void"))
            check(world.put(cell, state) == null) { "$file overlaps an existing structure at $cell" }
        }
    }

    fun verify() {
        val sections = mutableMapOf<Cell, CompoundTag>()
        overlay(sections, "driftwater/driftwater.nbt", 0, 0)
        overlay(sections, "sun-terrace/sundeck.nbt", 47, 14)
        overlay(sections, "changing-rooms/pavilion.nbt", 47, 23)
        val combined = mutableMapOf<Cell, CompoundTag>()
        overlay(combined, "driftwater-plus/waterfront.nbt", 0, 0)
        for (z in listOf(9, 13)) {
            val display = checkNotNull(combined.remove(Cell(40, 4, z)))
            check(display.getString("Name") == "create_waterparked:brass_scoreboard")
            val props = display.getCompound("Properties")
            check(props.getString("facing") == "west" && props.getString("waterlogged") == "false")
            check(sections.getValue(Cell(40, 3, z)).getString("Name") == "create_waterparked:brass_signal_lamp")
        }
        check(combined == sections) { "Waterfront and the three component schematics differ" }
        overlay(sections, "beach-court/crosswind.nbt", -24, 14)
        overlay(sections, "rinse-bay/seabreeze.nbt", 60, 23)
        // Strand extends 24 blocks west of Waterfront. One addition and a
        // stair-to-seat swap are the only changes to the eight original buildings.
        val strand = mutableMapOf<Cell, CompoundTag>()
        overlay(strand, "grand-strand/strand.nbt", -24, 0)
        check(strand.size == 5171)
        val world = strand.mapValues { it.value.getString("Name").substringAfter(':') }
        fun fixture(x: Int, y: Int, z: Int, name: String, facing: String) {
            val pos = Cell(x, y, z)
            val state = checkNotNull(strand.remove(pos))
            val properties = state.getCompound("Properties")
            check(state.getString("Name") == "create_waterparked:$name")
            check(properties.getString("facing") == facing && properties.getString("waterlogged") == "false")
        }
        fixture(38, 6, 21, "brass_lifeguard_chair", "north")
        fixture(38, 7, 19, "brass_rescue_reel", "north")
        check(sections.remove(Cell(38, 6, 21))?.getString("Name") == "create_waterparked:red_pool_tile_stairs")
        for (z in listOf(9, 13)) {
            val scoreboard = checkNotNull(strand.remove(Cell(40, 4, z)))
            check(scoreboard.getString("Name") == "create_waterparked:brass_scoreboard")
            check(scoreboard.getCompound("Properties").getString("facing") == "west")
        }
        check(sections == strand) { "Grand Strand differs from its component schematics" }
        val gate = Cell(31, 0, 25)
        val approaches = listOf(
            Cell(46, 0, 25),   // west entry to Pavilion
            Cell(50, 0, 30), Cell(56, 0, 30), // in front of both changing benches
            Cell(50, 0, 21),   // behind the terrace stairs
            Cell(47, 0, 18), Cell(40, 0, 18), // west terrace exit and promenade
            Cell(-16, 0, 22), Cell(-16, 0, 24), Cell(-15, 0, 23), // west service marks
            Cell(-8, 0, 22), Cell(-8, 0, 24), Cell(-9, 0, 23),    // east service marks
            Cell(63, 0, 28), Cell(67, 0, 28) // grates beneath the two showers
        )
        check(world[gate.up(1)] == "brass_turnstile")
        for (x in listOf(50, 56)) {
            check(world[Cell(x, 1, 27)]?.endsWith("_changing_curtain") == true)
            check(world[Cell(x, 1, 31)] == "slatted_pool_bench")
        }

        // A pass opens the starting lane. Explore dry tiles with two clear cells above them.
        val surfaces = setOf("smooth_sandstone", "stone", "brass_pool_lamp", "brass_signal_lamp", "brass_walkway_grate")
        fun passable(cell: Cell): Boolean {
            val floor = world[cell] ?: return false
            if (floor !in surfaces && !floor.endsWith("_tiles") && !floor.endsWith("_stairs") &&
                !floor.endsWith("_slab")) return false
            for (dy in 1..2) {
                val block = world[cell.up(dy)] ?: continue
                if (block != "brass_towel_rail" && !block.endsWith("_changing_curtain")) return false
            }
            return true
        }
        val entrance = gate.copy(z = gate.z - 1)
        check(passable(entrance))
        val visited = mutableSetOf(entrance)
        val queue = ArrayDeque<Cell>()
        queue.addLast(entrance)
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            for (near in listOf(p.copy(x = p.x + 1), p.copy(x = p.x - 1), p.copy(z = p.z + 1), p.copy(z = p.z - 1))) {
                if (near !in visited && passable(near)) {
                    visited += near
                    queue.addLast(near)
                }
            }
        }
        for (cell in approaches) check(cell in visited) { "Disconnected park approach at $cell" }
    }
}
