package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry

/**
 * Light follows the spine. Faces share their longitudinal endpoints while each
 * polygon facet keeps its own normal, including at open rims and material cuts.
 * Neither the sample count nor the amount of storage depends on the sector count.
 */
internal class TubeLighting(val size: Int) {
    private val light = IntArray(size + 1)
    private var smooth = false

    fun start(frame: Int) = light[frame]
    fun end(frame: Int) = light[if (smooth) frame + 1 else frame]
    fun at(frame: Int, t: Float) = mix(start(frame), end(frame), t)
    fun rim(first: Boolean) = if (smooth && size > 0) light[if (first) 0 else size] else null

    /** Apply after filtering, so both tube meshes meet at the exact same value. */
    inline fun join(seams: List<TubeSeam>?, distance: (Int) -> Double) {
        if (!smooth || seams.isNullOrEmpty() || size == 0) return
        var here = distance(0)
        var prev = here
        for (i in 0..size) {
            val next = if (i < size) distance(i + 1) else here
            light[i] = TubeSeam.shade(seams, light[i], prev, here, next)
            prev = here
            here = next
        }
    }

    fun join(seams: List<TubeSeam>?, curve: BezierConnection, frames: List<TubeSegmentFrame>, arcs: FloatArray) {
        if (!smooth || seams == null || size == 0) return
        val table = SlideAttachmentGeometry.arcTable(curve)
        val start = frames.indexOfFirst { it.currT > 0f }.coerceAtLeast(0)
        val end = frames.indexOfLast { it.prevT < 1f } + 1
        join(seams) { i ->
            when {
                i < start -> (arcs[i] - arcs[start]).toDouble()
                i >= end -> table.distance(1.0) + (arcs[i] - arcs[end])
                else -> table.distance(frames[i].prevT.toDouble())
            }
        }
    }

    /** Sample one row per joint. The two anchor values must also agree with
     * neighbouring curves, whose sample spacing and traversal order may differ. */
    inline fun sample(enabled: Boolean, probe: (frame: Int, t: Double) -> Int) {
        smooth = enabled
        if (size == 0) return
        if (!enabled) {
            for (i in 0 until size) light[i] = probe(i, .5)
            return
        }
        var before = probe(0, .0)
        light[0] = before
        var current = probe(0, 1.0)
        for (i in 1 until size) {
            val next = probe(i, 1.0)
            // A short tent filter along the track softens single-block steps.
            light[i] = mix(current, mix(before, next, .5f), .5f)
            before = current
            current = next
        }
        light[size] = current
    }

    inline fun sample(frames: List<TubeSegmentFrame>, origin: Vec3, enabled: Boolean,
                      transform: (Vec3) -> Vec3, read: (BlockPos) -> Int) {
        val pos = BlockPos.MutableBlockPos()
        var last = Long.MIN_VALUE
        var value = 0
        sample(enabled) { i, t ->
            val seg = frames[i]
            val local = when (t) {
                .0 -> seg.prevSpine
                1.0 -> seg.currSpine
                else -> seg.prevSpine.lerp(seg.currSpine, t)
            }
            val p = transform(local.add(origin))
            pos.set(p.x, p.y, p.z)
            val key = pos.asLong()
            if (key != last) {
                value = read(pos)
                last = key
            }
            value
        }
    }

    companion object {
        /** Minecraft stores the two lightmap coordinates in separate words.
         * Keep the fractional 1/16 levels for pipelines that support them. */
        fun mix(a: Int, b: Int, t: Float): Int {
            if (a == b || t <= 0f) return a
            if (t >= 1f) return b
            val block = a and 0xffff
            val sky = a ushr 16
            return (block + ((b and 0xffff) - block) * t + .5f).toInt() or
                ((sky + ((b ushr 16) - sky) * t + .5f).toInt() shl 16)
        }
    }
}
