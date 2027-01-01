package net.omori_sunny.create_waterparked.client.attachment

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.TubeLighting
import net.omori_sunny.create_waterparked.client.flywheel.TubeSeam
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import kotlin.math.sqrt

/** The mesh is cached in attachment space. The current pose places its spine in the light grid. */
internal class BandLighting(private val centers: Array<Vec3>, private val along: DoubleArray? = null) {
    private val strip = TubeLighting(centers.lastIndex)
    private val cell = BlockPos.MutableBlockPos()

    inline fun sample(origin: Vec3, x: Vec3, y: Vec3, z: Vec3, seams: List<TubeSeam>? = null,
                      read: (BlockPos) -> Int): Int {
        var previous = Long.MIN_VALUE
        var value = 0
        strip.sample(true) { i, t ->
            val p = centers[i + t.toInt()]
            cell.set(
                origin.x + x.x * p.x + y.x * p.y + z.x * p.z,
                origin.y + x.y * p.x + y.y * p.y + z.y * p.z,
                origin.z + x.z * p.x + y.z * p.y + z.z * p.z
            )
            val key = cell.asLong()
            if (key != previous) {
                value = read(cell)
                previous = key
            }
            value
        }
        if (along != null) strip.join(seams) { i -> along[i] }
        return strip.start(0)
    }

    fun at(face: Quad, corner: Int) = strip.start((face.bandRows ushr (8 * corner)) and 255)

    companion object {
        fun rows(a: Int, b: Int, c: Int, d: Int): Int = a or (b shl 8) or (c shl 16) or (d shl 24)

        // Preserve hard edges. The cross product depends on the facet area, which can be tiny at a cut.
        fun normalScale(q: Quad): Double {
            val length = sqrt(q.nx * q.nx + q.ny * q.ny + q.nz * q.nz)
            return if (length > 0.0) 1.0 / length else 0.0
        }
    }
}
