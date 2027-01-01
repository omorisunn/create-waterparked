package net.omori_sunny.create_waterparked.content.pool

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** Shapes follow the stepped inner edges, with no plane across the water in the center. */
internal object HoopGeometry {
    private fun shape(part: HoopPiece): VoxelShape {
        fun strip(x: Int, y: Int, width: Int, height: Int): VoxelShape {
            val u = (if (part.side < 0) 16 - x - width else x).toDouble()
            val v = (if (part.height == 0) 16 - y - height else y).toDouble()
            return Block.box(u, v, 5.5, u + width, v + height, 10.5)
        }
        return when (part) {
            HoopPiece.CENTER -> Shapes.empty()
            HoopPiece.BASE -> Shapes.or(strip(0, 8, 16, 6), Block.box(1.0, .0, 3.0, 15.0, 3.0, 13.0))
            HoopPiece.CROWN -> strip(0, 8, 16, 6)
            HoopPiece.LEFT, HoopPiece.RIGHT -> strip(8, 0, 6, 16)
            else -> Shapes.or(strip(0, 6, 4, 6), strip(4, 3, 4, 7), strip(8, 0, 4, 6), strip(12, 0, 2, 2))
        }
    }

    private val rim = HoopPiece.entries.filter { it != HoopPiece.CENTER }.associateWith {
        VoxelShaper.forHorizontal(shape(it), Direction.NORTH)
    }

    fun shape(part: HoopPiece, facing: Direction) = rim[part]?.get(facing) ?: Shapes.empty()
}
