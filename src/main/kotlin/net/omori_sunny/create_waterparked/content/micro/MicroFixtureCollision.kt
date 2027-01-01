package net.omori_sunny.create_waterparked.content.micro

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.ArrayVoxelShape
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.omori_sunny.create_waterparked.content.parkwork.LiftPlatform
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.content.parkwork.profile
import kotlin.math.round

/** Keep one ordinary 3×3×3 outline for picking cells. A host with small
 * water fixtures also gets this finer collision grid for walking, boats
 * and projectiles. The stamp rotates with the adjustable outlet. */
internal object MicroFixtureCollision {
    private const val EDGE = 8
    private const val SIDE = EDGE*3
    private val edges = DoubleArray(SIDE+1) { it.toDouble()/SIDE }
    private val cell = edges.copyOf(EDGE+1)
    private fun edge(v: Double) = round(v*EDGE/16).toInt().coerceIn(0,EDGE)
    fun frontPlane(depth: Double) = 16.0*edge(depth+8)/EDGE-8
    private class Shape(grid: BitSetDiscreteVoxelShape, axis: DoubleArray) : ArrayVoxelShape(grid,axis,axis,axis)

    private class Stamp(private val offsets: IntArray) {
        private val shape = Shape(BitSetDiscreteVoxelShape(EDGE,EDGE,EDGE).also { fill(it,0,0,0) },cell).optimize()

        fun fill(grid: BitSetDiscreteVoxelShape, x: Int, y: Int, z: Int) {
            for (p in offsets) grid.fill(x+p%EDGE,y+p/EDGE%EDGE,z+p/(EDGE*EDGE))
        }

        fun at(index: Int) = shape.move(index%3/3.0,index/9/3.0,index/3%3/3.0)
    }

    private fun stamp(boxes: List<AABB>): Stamp {
        val occupied = BooleanArray(EDGE*EDGE*EDGE)
        for (box in boxes) {
            for (x in edge(box.minX+8) until edge(box.maxX+8))
                for (y in edge(box.minY) until edge(box.maxY))
                    for (z in edge(box.minZ+8) until edge(box.maxZ+8))
                        occupied[x+EDGE*(y+EDGE*z)] = true
        }
        return Stamp(occupied.indices.filter { i -> occupied[i] }.toIntArray())
    }

    // Precompute occupied offsets once per fixture type and horizontal face.
    private val stamps = Array(WaterFixture.entries.size) { ordinal ->
        var boxes = WaterFixture.entries[ordinal].profile(0,0)
        Array(4) {
            val shape = stamp(boxes)
            boxes = boxes.map { AABB(-it.maxZ,it.minY,it.minX,-it.minZ,it.maxY,it.maxX) }
            shape
        }
    }

    // The two-pixel rim and each rise align with the normal 8³ stamp.
    private val decks = Array(LiftPlatform.TRAVEL/2+1) { stamp(WaterFixture.LIFT_PLATFORM.profile(0,it*2)) }

    private fun stamp(c: MicroCell, fixture: WaterFixture) =
        if (fixture == WaterFixture.LIFT_PLATFORM) decks[c.lift/2] else stamps[fixture.ordinal][c.face.ordinal]

    private fun stamp(grid: BitSetDiscreteVoxelShape, i: Int, c: MicroCell) {
        val fixture = c.part.fixture
        val x = (i%3)*EDGE
        val y = (i/9)*EDGE
        val z = (i/3%3)*EDGE
        if (fixture == null) {
            for (u in x until x+EDGE) for (v in y until y+EDGE) for (w in z until z+EDGE) grid.fill(u,v,w)
            return
        }
        stamp(c,fixture).fill(grid,x,y,z)
    }

    /** A foot crossing a neighbouring pipe must not also press this fixture. */
    fun cellShape(index: Int, cell: MicroCell): VoxelShape =
        stamp(cell,requireNotNull(cell.part.fixture)).at(index)

    fun union(grid: MicroGrid): VoxelShape {
        if (grid.occupied.countOneBits() == 1) {
            // Reuse the small immutable stamp for an isolated nozzle. Only
            // mixed hosts need a grid spanning all three rows and columns.
            val i = grid.occupied.countTrailingZeroBits()
            val c = checkNotNull(grid[i])
            val fixture = c.part.fixture ?: return MicroVoxelShapes.boxes[i]
            return stamp(c,fixture).at(i)
        }
        val bits = BitSetDiscreteVoxelShape(SIDE,SIDE,SIDE)
        grid.each { i,c -> stamp(bits,i,c) }
        // Collapse empty layers once on a structural edit. A pedestrian
        // crossing the board should only visit distinct collision planes.
        return Shape(bits,edges).optimize()
    }

    /** Rotation never adds a new collision through a player or a raft. */
    fun added(index: Int, fixture: WaterFixture, from: Int, to: Int): VoxelShape {
        val set = stamps[fixture.ordinal]
        return Shapes.joinUnoptimized(set[to].at(index),set[from].at(index),BooleanOp.ONLY_FIRST)
    }
}
