package net.omori_sunny.create_waterparked.client.flywheel

import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex
import net.omori_sunny.create_waterparked.client.portal.PortalViews
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalEnd
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import java.lang.ref.WeakReference
import kotlin.math.abs

/** One shared light at an aperture, located by arc length along a particular
 * curve. A nearby bend in a different tube must never inherit this light. */
internal data class TubeSeam(val along: Double, val light: Int) {
    private fun weight(previous: Double, here: Double, next: Double): Float {
        // Lock both rings of the cell sliced by the portal. Otherwise the
        // interpolated value on the plane depends on the local tessellation.
        if (along > previous && along < next) return 1f
        val t = ((abs(along - here) - CORE) / (REACH - CORE)).coerceIn(.0, 1.0)
        return (1 - t * t * (3 - 2 * t)).toFloat()
    }

    companion object {
        private const val CORE = .6
        const val REACH = 2.5

        /** Two portals can occupy the same short stretch. Interpolate between
         * their nearest constraints independently of the order they loaded. */
        fun shade(seams: List<TubeSeam>, local: Int, prev: Double, here: Double, next: Double): Int {
            var left: TubeSeam? = null
            var right: TubeSeam? = null
            for (i in seams.indices) {
                val seam = seams[i]
                if (seam.along == here) return seam.light
                if (seam.along < here) {
                    if (left == null || seam.along > left.along) left = seam
                } else if (right == null || seam.along < right.along) right = seam
            }
            val a = left?.weight(prev, here, next) ?: 0f
            val b = right?.weight(prev, here, next) ?: 0f
            if (a == 0f || left == null) return if (right == null) local else TubeLighting.mix(local, right.light, b)
            if (b == 0f || right == null) return TubeLighting.mix(local, left.light, a)
            val t = if (a == 1f && b == 1f) ((here - left.along) / (right.along - left.along)).toFloat()
                else b * (1f - a) / (a * (1f - b) + b * (1f - a))
            return TubeLighting.mix(local, TubeLighting.mix(left.light, right.light, t), maxOf(a, b))
        }

        /** The two ends can be hundreds of blocks apart. Probe each in its
         * own world frame and blend only packed block and sky light. */
        fun shared(transform: PortalTransform, read: (BlockPos) -> Int?): Int? {
            val link = if (transform.exitOnly) transform.inverse() else transform
            fun side(frame: PortalFrame, direction: Double): Int? {
                val pos = BlockPos.containing(frame.center)
                val center = read(pos) ?: return null
                fun near(sign: Double): Int {
                    val cell = BlockPos.containing(frame.center.add(frame.normal.scale(.5 * sign)))
                    return if (cell == pos) center else read(cell) ?: center
                }
                val visible = if (direction == .0) TubeLighting.mix(near(-1.0), near(1.0), .5f) else near(direction)
                return TubeLighting.mix(center, visible, .5f)
            }
            val direction = link.access.direction.toDouble()
            val a = side(link.from, -direction) ?: return null
            val b = side(link.to, direction * link.sign) ?: return null
            return TubeLighting.mix(a, b, .5f)
        }
    }
}

/** PortalViews and the light engine are sampled on the client tick. Publish
 * only immutable positions and values to Flywheel's worker threads. All
 * camera passes, including nested apertures, see the same physical join. */
internal object PortalTubeLighting {
    private class Index(level: Level) {
        val world = WeakReference(level)
        val rows = HashMap<BlockPos, MutableMap<BlockPos, MutableList<TubeSeam>>>()

        private fun put(a: BlockPos, b: BlockPos, arc: Double, light: Int) {
            rows.getOrPut(a) { HashMap() }.getOrPut(b) { ArrayList() }.add(TubeSeam(arc, light))
        }

        fun add(level: Level, end: PortalEnd, light: Int) {
            val table = SlideAttachmentGeometry.arcTable(end.curve)
            val start = table.distance(end.t.toDouble())
            val finish = table.distance(1.0) - start
            put(end.a, end.b, start, light)
            put(end.b, end.a, finish, light)
            if (minOf(start, finish) >= TubeSeam.REACH) return

            // Carry the fade across a nearby anchor. Give the neighbouring
            // curve the same signed distance at the common ring.
            val visited = hashSetOf(end.a, end.b)
            fun extend(pos: BlockPos, distance: Double) {
                if (distance >= TubeSeam.REACH || !level.isLoaded(pos)) return
                val anchor = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: return
                for ((peer, curve) in anchor.anchorPeerCurvesView) {
                    if (curve == null || !visited.add(peer)) continue
                    val far = distance + SlideAttachmentGeometry.arcTable(curve).distance(1.0)
                    put(pos, peer, -distance, light)
                    put(peer, pos, far, light)
                    extend(peer, far)
                }
            }
            extend(end.a, start)
            extend(end.b, finish)
        }
    }

    @Volatile private var index: Index? = null

    fun on(level: Level, curve: BezierConnection): List<TubeSeam>? {
        val snapshot = index ?: return null
        if (snapshot.world.get() !== level) return null
        return snapshot.rows[curve.bePositions.first]?.get(curve.bePositions.second)
    }

    fun refresh(level: Level, smooth: Boolean): Boolean {
        val old = index
        val next = if (smooth && SlideAttachmentClientIndex.portals().isNotEmpty()) {
            val views = PortalViews.current()
            val build = Index(level)
            for (i in views.indices step 2) {
                val light = TubeSeam.shared(views[i]) { pos ->
                    // ClientLevel.hasChunk is always true. An absent chunk or
                    // a pending light packet must not darken the loaded end.
                    if (level.isLoaded(pos) && level.lightEngine.lightOnInSection(SectionPos.of(pos)))
                        LevelRenderer.getLightColor(level, pos) else null
                } ?: continue
                build.add(level, PortalViews.source(i), light)
                build.add(level, PortalViews.source(i + 1), light)
            }
            build.takeIf { it.rows.isNotEmpty() }
        } else null
        if (next == null && old == null || old?.world?.get() === level && old.rows == next?.rows) return false
        index = next
        return true
    }
}
