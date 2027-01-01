package net.omori_sunny.create_waterparked.content.attachment.portal

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry.Resolved
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.TubePolygon
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.cos
import kotlin.math.sin

/** A vertical bend has two possible signs for its horizontal axis. Walk
 * the same samples as the tube and use its segment handles and banking,
 * including on a Sable plot. The weak cache never retains its curve. */
internal object PortalSection {
    private val curves = WeakHashMap<BezierConnection, Axes>()

    private class Axes(level: Level, bc: BezierConnection, val sampler: SlideCurveGeometry.TangentSampler,
                       val count: Int, val railTick: Long?) {
        private val steps = FloatArray(count + 1) { i ->
            when (i) { 0 -> 0f; count -> 1f; else -> bc.getSegmentT(i) }
        }
        private val tangents = Array(count+1) { sampler(steps[it]) }
        private val sides = Array(count+1) { i ->
            val tangent = tangents[i]
            if (railTick == null) SlideCurveGeometry.stableFrame(tangent).first
            else SlideCurveGeometry.railLateral(bc,steps[i],tangent,level)
        }
        init {
            for (i in 1..count) if (sides[i-1].dot(sides[i]) < .0) sides[i] = sides[i].reverse()
        }

        fun wall(level: Level, end: PortalEnd): Wall? {
            val bc = end.curve
            val index = steps.binarySearch(end.t)
            if (index >= 0) return null
            val i = (-2-index).coerceIn(0,count-1)
            val f = ((end.t-steps[i])/(steps[i+1]-steps[i]).coerceAtLeast(1e-8f)).coerceIn(0f,1f)
            if (station(f)) return null
            val r0 = SlideCurveGeometry.radiusAt(level,end.a)
            val r1 = SlideCurveGeometry.radiusAt(level,end.b)
            val sectionAt = SlideCurveGeometry.sectionSampler(level,bc)
            fun ring(j: Int): Frame {
                val t = steps[j]
                return Frame(t, bc.getPosition(t.toDouble()), tangents[j], sides[j],
                    tangents[j].cross(sides[j]), Mth.lerp(t,r0,r1), sectionAt(t))
            }
            return cut(end.frame,ring(i),ring(i+1),f)
        }

        fun at(site: Resolved, angle: Float): Resolved {
            val ctx = site.context
            val bc = site.curve
            val index = steps.binarySearch(ctx.t)
            val i = (if (index >= 0) index else -2-index).coerceIn(0,count-1)
            val a = steps[i]
            val b = steps[i+1]
            val f = ((ctx.t-a)/(b-a).coerceAtLeast(1e-8f)).coerceIn(0f,1f)
            val profile = if (index >= 0) ctx.sectionRadii else {
                val sectionAt = SlideCurveGeometry.sectionSampler(ctx.level,bc)
                SlideProfile.blendShared(sectionAt(a),sectionAt(b),f)
            }
            val mult = if (profile == null) 1f else SlideProfile.multiplierAt(profile,angle)
            val outer = SlideAnchorLiftContract.outerRadius(ctx.baseRadius.toDouble(),
                ctx.wallThickness.toDouble(),mult.toDouble())
            val rad = Math.toRadians(angle.toDouble())
            return SlideCurveGeometry.tubeSection(bc.getPosition(a.toDouble()),bc.getPosition(b.toDouble()),
                tangents[i],tangents[i+1],sides[i],sides[i+1],f) { center, tangent, side, up ->
                val outward = side.scale(cos(rad)).add(up.scale(sin(rad)))
                val adjusted = ctx.copy(position=center.add(outward.scale(outer)),tangent=tangent,lateral=side,
                    up=up,radialOut=outward,radius=ctx.baseRadius*mult,sectionRadii=profile)
                Resolved(site.anchor,bc,adjusted,center)
            }
        }
    }

    /** The renderer alone needs this adjacent pair of mesh stations. Keep
     * the segment in portal coordinates, so a moving plot only changes its
     * world transform and scale. There is no reference to the level or host. */
    internal class Wall(val a: Frame, val b: Frame, val step: Int, val radius: Double)

    fun wall(level: Level, end: PortalEnd): Wall? =
        synchronized(curves) { curves[end.curve] }?.wall(level,end)

    private fun station(f: Float): Boolean {
        val k = f * TubePolygon.LENGTH_SUBDIVISIONS
        return abs(k - round(k)) < 1e-5f
    }

    internal fun cut(plane: PortalFrame, a: Frame, b: Frame, f: Float): Wall? {
        // A grid station, or an untwisted straight segment with a uniform
        // profile (including a linear taper), already has an exact planar rim.
        if (station(f)) return null
        val chord = b.center.subtract(a.center)
        if (a.tangent.distanceToSqr(b.tangent) < 1e-16 && a.lateral.distanceToSqr(b.lateral) < 1e-16 &&
            chord.cross(a.tangent).lengthSqr() < 1e-16 && a.profile.contentEquals(b.profile)) return null
        fun vector(v: Vec3) = Vec3(v.dot(plane.lateral),v.dot(plane.up),v.dot(plane.normal))
        fun local(frame: Frame) = Frame(frame.t, vector(frame.center.subtract(plane.center)), vector(frame.tangent),
            vector(frame.lateral), vector(frame.up), frame.radius, frame.profile)
        return Wall(local(a), local(b), (f * TubePolygon.LENGTH_SUBDIVISIONS).toInt(), plane.radius)
    }

    fun aligned(site: Resolved, angle: Float): Resolved {
        val bc = site.curve
        val level = site.context.level
        val sample = SlideCurveGeometry.TangentSampler(bc)
        val count = bc.getSegmentCount().coerceAtLeast(1)
        val tick = if (Sable.HELPER.getContaining(level,bc.bePositions.first) == null) null else level.gameTime
        val axes = synchronized(curves) {
            curves[bc]?.takeIf { it.count == count && it.railTick == tick && sample.sameCurve(it.sampler) }
                ?: Axes(level,bc,sample,count,tick).also { curves[bc] = it }
        }
        return axes.at(site,angle)
    }
}
