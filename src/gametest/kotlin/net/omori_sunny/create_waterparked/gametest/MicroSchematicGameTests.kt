package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.contraptions.StructureTransform
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import com.simibubi.create.foundation.utility.BlockHelper
import net.createmod.catnip.levelWrappers.SchematicLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.StackKey

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MicroSchematicGameTests {
    private val state get() = MicroRegistry.block.get().defaultBlockState()
    private fun part(def: MicroPartDef) = MicroRegistry.itemsByPart.getValue(def).get()

    @JvmStatic
    @GameTest(template = "pool_test")
    fun dryMicroPrint(test: GameTestHelper) {
        val level = test.level
        val regs = level.registryAccess()
        val at = test.absolutePos(BlockPos(2, 2, 2))
        fun empty() = MicroWaterparkBlockEntity(at, state)
        val source = empty()
        val cells = source.grid
        for (i in 0..23) check(cells.put(i, COPPER_PIPE.word(W)))
        check(cells.put(24, CREATIVE_PUMP.word(E)))
        check(cells.put(25, BRASS_PUMP.word(N)))
        check(cells.put(26, RETURN_DRAIN.word(N)))
        val water = FluidStack(Fluids.WATER, 1).apply { set(DataComponents.CUSTOM_NAME, Component.literal("Private")) }
        cells[24]!!.selected = StackKey.of(water)
        cells[25]!!.manual = 200
        cells[26]!!.apply { content = StackKey.of(water); this.water = 435; throughput = 9000; splashedIn = 50 }
        fun bill(be: MicroWaterparkBlockEntity) {
            val cost = ItemRequirement.of(state, be)
            val stacks = cost.requiredItems
            check(stacks.size == 3 && stacks.all { it.usage == ItemRequirement.ItemUseType.CONSUME })
            check(stacks.associate { it.stack.item to it.stack.count } ==
                mapOf(part(COPPER_PIPE) to 24, part(BRASS_PUMP) to 1, part(RETURN_DRAIN) to 1))
        }
        fun clean(be: MicroWaterparkBlockEntity) {
            bill(be)
            check(!be.readOnly && be.grid[24] == null && be.grid.occupied.countOneBits() == 26)
            be.grid.each { _, c ->
                check(c.content == null && c.selected == null && c.water == 0 && c.manual == 0)
                check(c.splashedIn == 0L && c.throughput == 0L)
            }
        }
        bill(source)
        val tag = checkNotNull(BlockHelper.prepareBlockEntityData(level, state, source))
        check(tag.allKeys == setOf("MicroVersion", "Occupied", "Parts", "Water", "Aux", "Selected", "Contents"))
        check(tag.getList("Contents", 10).isEmpty() && tag.getList("Selected", 10).isEmpty())
        // Create reloads this dry copy before asking the cannon for the bill.
        clean(empty().apply { loadWithComponents(tag, regs) })
        BlockHelper.placeSchematicBlock(level, state, at, ItemStack(part(COPPER_PIPE)), tag)
        clean(level.getBlockEntity(at) as MicroWaterparkBlockEntity)
        check(cells[26]!!.water == 435 && cells[25]!!.manual == 200 && cells[24]!!.selected != null)

        val live = level.getBlockEntity(at) as MicroWaterparkBlockEntity
        repeat(3) { live.structureChanged() }
        val before = live.revision
        val replacement = empty().apply { check(grid.put(2, BRASS_PUMP.word(E))) }
        val swap = BlockHelper.prepareBlockEntityData(level, state, replacement)
        BlockHelper.placeSchematicBlock(level, state, at, ItemStack(part(BRASS_PUMP)), swap)
        val after = level.getBlockEntity(at) as MicroWaterparkBlockEntity
        check(after.revision > before && after.grid.occupied == (1 shl 2))

        val onlyCreative = empty().apply { check(grid.put(0, CREATIVE_PUMP.word(N))) }
        fun invalid(field: CompoundTag.() -> Unit) = empty().apply {
            val forged = source.saveWithFullMetadata(regs).apply {
                field()
                putString("Unexpected", "Never print")
            }
            loadWithComponents(forged, regs)
            check(readOnly)
        }
        check(ItemRequirement.of(state, null).isInvalid)
        for (be in listOf(
            onlyCreative,
            invalid { putInt("Occupied", 1 shl 27) },
            invalid { putIntArray("Parts", cells.parts().apply { this[26] = RETURN_DRAIN.id or (7 shl 8) }) },
            invalid { putIntArray("Water", cells.water().apply { this[26] = RETURN_DRAIN.capacity + 1 }) },
            invalid { putIntArray("Aux", IntArray(0)) }
        )) {
            check(ItemRequirement.of(state, be).isInvalid)
            val rejected = checkNotNull(BlockHelper.prepareBlockEntityData(level, state, be))
            check(!rejected.contains("Unexpected") && rejected.getInt("Occupied") == 0)
            check(ItemRequirement.of(state, empty().apply { loadWithComponents(rejected, regs) }).isInvalid)
            // Creative printing bypasses the bill. Do not leave an invisible block.
            BlockHelper.placeSchematicBlock(level, state, at.east(), null, rejected)
            check(level.isEmptyBlock(at.east()))
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun turnMicroGrid(test: GameTestHelper) {
        val pos = BlockPos(1, 2, 1)
        val original = MicroWaterparkBlockEntity(pos, state)
        for (i in 0..26) {
            val word = when (i) {
                4 -> FLUME.word(S) or MicroPartDef.MODE or (E.bit shl 11)
                13 -> BRASS_PUMP.word(E)
                14 -> FLUID_PORT.word(E) or MicroPartDef.MODE
                18 -> SHOWERHEAD.word(E) or MicroPartDef.SLANT
                21 -> COPPER_VALVE.word(S)
                25 -> ROCKING_TROUGH.word(W)
                else -> COPPER_PIPE.word(MicroFace.entries[i % 6]) or ((i + 16) shl 11)
            }
            check(original.grid.put(i, word))
        }
        val regs = test.level.registryAccess()
        val data = original.saveWithFullMetadata(regs)
        for (mirror in Mirror.entries) for (rotation in Rotation.entries) {
            val virtual = SchematicLevel(BlockPos.ZERO, test.level)
            virtual.setBlock(pos, state, Block.UPDATE_CLIENTS)
            val copy = virtual.getBlockEntity(pos) as MicroWaterparkBlockEntity
            copy.loadWithComponents(data, regs)
            StructureTransform(BlockPos.ZERO, Direction.Axis.Y, rotation, mirror).apply(copy)
            fun map(p: BlockPos) = StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO)
            check(copy.grid.occupied == original.grid.occupied)
            original.grid.each { i, cell ->
                val before = BlockPos(i % 3 - 1, i / 9 - 1, i / 3 % 3 - 1)
                val after = map(before)
                check(after.x in -1..1 && after.y == before.y && after.z in -1..1)
                val j = 13 + after.x + after.z * 3 + after.y * 9
                val moved = checkNotNull(copy.grid[j])
                check(moved.part == cell.part && moved.mode == cell.mode && moved.open == cell.open)
                check(moved.slant == cell.slant)
                check(after.relative(moved.face.direction) == map(before.relative(cell.face.direction)))
                if (moved.part == FLUID_PORT) check(j == moved.face.centerIndex)
                for (d in MicroFace.entries) {
                    val next = map(before.relative(d.direction))
                    val side = MicroFace.entries.single { after.relative(it.direction) == next }
                    check(moved.blocked(side) == cell.blocked(d))
                }
            }
        }
        test.succeed()
    }
}
