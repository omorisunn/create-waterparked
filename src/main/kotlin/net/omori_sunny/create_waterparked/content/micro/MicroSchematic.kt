package net.omori_sunny.create_waterparked.content.micro

import com.simibubi.create.content.contraptions.StructureTransform
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.createmod.catnip.levelWrappers.SchematicLevel
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity

/** A schematic pays for the same dry hardware it may print. Never copy
 * liquids, samples, meter readings, motion or unknown world-save payloads. */
internal object MicroSchematic {
    private inline fun each(host: MicroWaterparkBlockEntity?, visit: (Int, MicroCell) -> Unit) {
        if (host == null || host.readOnly) return
        host.grid.each { i, cell -> if (cell.part != MicroPartDef.CREATIVE_PUMP) visit(i, cell) }
    }

    fun cost(be: BlockEntity?): ItemRequirement {
        // Create simulates all requirements before extracting any of them.
        // A single stack per part prevents a repeated pipe from spending
        // the same item more than once during that simulation.
        val counts = IntArray(MicroPartDef.entries.size)
        each(be as? MicroWaterparkBlockEntity) { _, cell -> counts[cell.part.ordinal]++ }
        val parts = MicroPartDef.entries.mapNotNull { part ->
            val n = counts[part.ordinal]
            if (n == 0) null else ItemStack(MicroRegistry.itemsByPart.getValue(part).get(), n)
        }
        return if (parts.isEmpty()) ItemRequirement.INVALID else ItemRequirement(ItemRequirement.ItemUseType.CONSUME, parts)
    }

    fun write(host: MicroWaterparkBlockEntity, tag: CompoundTag) {
        val dry = MicroGrid()
        each(host) { i, cell -> check(dry.put(i, cell.word)) }
        tag.putInt("MicroVersion", 2)
        tag.putInt("Occupied", dry.occupied)
        tag.putIntArray("Parts", dry.parts())
        tag.putIntArray("Water", dry.water())
        tag.putIntArray("Aux", dry.aux())
        tag.put("Selected", ListTag())
        tag.put("Contents", ListTag())
    }

    /** Create applies mirror first, then rotation. Apply that same mapping
     * to positions, outlets and all wrench-closed sides, around slot 13. */
    fun transform(host: MicroWaterparkBlockEntity, transform: StructureTransform): MicroGrid {
        val faces = Array(MicroFace.entries.size) { i ->
            val mirrored = transform.mirrorFacing(MicroFace.entries[i].direction)
            transform.rotation.rotate(mirrored).micro
        }
        val xStep = faces[MicroFace.E.ordinal].centerIndex - 13
        val zStep = faces[MicroFace.S.ordinal].centerIndex - 13
        val result = MicroGrid()
        each(host) { i, cell ->
            val dest = i / 9 * 9 + 4 + (i % 3 - 1) * xStep + (i / 3 % 3 - 1) * zStep
            var word = cell.facing(faces[cell.face.ordinal])
            if (cell.part == MicroPartDef.COPPER_PIPE || cell.part == MicroPartDef.FLUME) {
                word = word and (63 shl 11).inv()
                for (d in MicroFace.entries) if (cell.blocked(d))
                    word = word or (faces[d.ordinal].bit shl 11)
            }
            check(result.put(dest, word))
        }
        return result
    }

    /** A schematic preview is never stepped by the server solver. */
    fun links(preview: SchematicLevel, pos: BlockPos, slot: Int, cell: MicroCell): Int =
        cell.connectionMask(MicroCoord(pos.asLong(), slot)) { next ->
            val other = preview.getBlockEntity(BlockPos.of(next.host)) as? MicroWaterparkBlockEntity
            other?.grid?.get(next.index)
        }
}
