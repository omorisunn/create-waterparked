package net.omori_sunny.create_waterparked.client.render

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.flywheel.TubeLighting
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex

/**
 * Minecraft's model renderer supplies the block tint, per-corner occlusion
 * and both light channels. Remember where each clipped vertex came from so
 * a light or settings change never has to repeat the solid subtraction.
 */
internal object GhostLighting {
    fun mixColor(a: Int, b: Int, t: Float): Int {
        if (a == b || t <= 0f) return a
        if (t >= 1f) return b
        fun component(shift: Int): Int {
            val start = (a ushr shift) and 255
            val end = (b ushr shift) and 255
            return (start + (end - start) * t + .5f).toInt() shl shift
        }
        return component(24) or component(16) or component(8) or component(0)
    }

    fun bind(face: Polygon, index: Int) {
        if (face.vertices.size != 4) return
        for ((i, vertex) in face.vertices.withIndex()) {
            vertex.sourceFace = index
            vertex.s = if (i == 1 || i == 2) 1f else 0f
            vertex.t = if (i >= 2) 1f else 0f
        }
    }

    fun refreshMesh(mesh: List<Polygon>, faces: List<Polygon>) {
        for (p in mesh) for (vertex in p.vertices) refresh(vertex, faces)
    }

    fun refresh(v: Vertex, faces: List<Polygon>) {
        val face = faces.getOrNull(v.sourceFace) ?: return
        if (face.vertices.size == 4) shade(v, face.vertices)
    }

    fun shade(v: Vertex, q: List<Vertex>) {
        val a = q[0]; val b = q[1]; val c = q[2]; val d = q[3]
        v.color = mixColor(mixColor(a.color, b.color, v.s), mixColor(d.color, c.color, v.s), v.t)
        v.light = TubeLighting.mix(TubeLighting.mix(a.light, b.light, v.s),
            TubeLighting.mix(d.light, c.light, v.s), v.t)
    }

    /** Poll the small neighbourhood used by vanilla AO once per game tick,
     * even when several portal passes draw the same cell. No level is retained. */
    class Probe {
        private var checked = Long.MIN_VALUE
        private var location = Long.MIN_VALUE
        private var smooth = false
        private val samples = LongArray(27)
        private val cursor = BlockPos.MutableBlockPos()
        var neighboursChanged = false
            private set

        fun changed(level: Level, pos: BlockPos): Boolean =
            changed(pos, level.gameTime, Minecraft.useAmbientOcclusion()) { at, lightNeeded ->
                val state = level.getBlockState(at)
                val light = if (lightNeeded) LevelRenderer.getLightColor(level, state, at) else 0
                (System.identityHashCode(state).toLong() shl 32) or light.toLong()
            }

        /** A view change has no effect on a block's actual neighbour and light samples. */
        internal inline fun changed(pos: BlockPos, tick: Long, enabled: Boolean,
                                    read: (BlockPos, Boolean) -> Long): Boolean {
            neighboursChanged = false
            val key = pos.asLong()
            var dirty = location != key || smooth != enabled || checked == Long.MIN_VALUE
            if (!dirty && checked == tick) return false
            location = key
            smooth = enabled
            checked = tick
            var i = 0
            for (dy in -1..1) for (dz in -1..1) for (dx in -1..1) {
                cursor.setWithOffset(pos, dx, dy, dz)
                // Connected texture models still consult diagonals with AO off.
                val sample = read(cursor, enabled || dx*dx + dy*dy + dz*dz <= 1)
                if (sample != samples[i]) {
                    if ((sample ushr 32) != (samples[i] ushr 32)) neighboursChanged = true
                    samples[i] = sample
                    dirty = true
                }
                ++i
            }
            return dirty
        }
    }
}
