package net.omori_sunny.create_waterparked.client.flywheel

import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.TubeSegmentFrame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import kotlin.math.max

/** Immutable cross sections for the CPU renderer. Keep these with the existing
 * geometry cache. All materials, both wall skins and exposed rims use the same
 * five samples. Light, texture and edit state still come from this frame. */
internal class TubeRings(
    frames: List<TubeSegmentFrame>, prefix: FloatArray, private val steps: Int
) {
    private val rings = Array(frames.size * (steps + 1)) { i ->
        val f = i / (steps + 1)
        val k = i % (steps + 1)
        val frame = frames[f]
        val t = k.toFloat() / steps
        val distance = when (k) {
            0 -> prefix[f]
            steps -> prefix[f+1]
            else -> prefix[f] + TubeArc.length(frame.prevSpine, frame.currSpine,
                frame.prevTangent, frame.currTangent, t)
        }
        TubeRing.at(frame, t, distance)
    }

    operator fun get(frame: Int, step: Int): TubeRing = rings[frame * (steps + 1) + step]
}

internal class TubeRing private constructor(
    private val frame: TubeSegmentFrame, val t: Float, val arc: Float,
    val spine: Vec3, val lateral: Vec3, val faceUp: Vec3, val radius: Float
) {
    fun point(x: Float, y: Float, degrees: Float, inner: Boolean, wall: Float): Vec3 {
        val radial = max(.001f, if (inner) radius - WaterslideTubeMesh.BASE_WALL
            else radius + (wall - WaterslideTubeMesh.BASE_WALL))
        val m = SlideProfile.blendedMultiplierAt(frame.prevProfile, frame.currProfile, t, degrees)
        return spine.add(lateral.scale((x * m * radial).toDouble()))
            .add(faceUp.scale((y * m * radial).toDouble()))
    }

    companion object {
        fun at(f: TubeSegmentFrame, t: Float, arc: Float = 0f): TubeRing {
            return SlideCurveGeometry.tubeSection(f.prevSpine,f.currSpine,f.prevTangent,f.currTangent,
                f.prevLateral,f.currLateral,t) { spine, _, lateral, up ->
                val radius = max(Mth.lerp(t, f.prevRadius, f.currRadius), 0.001f)
                TubeRing(f, t, arc, spine, lateral, up, radius)
            }
        }
    }
}
