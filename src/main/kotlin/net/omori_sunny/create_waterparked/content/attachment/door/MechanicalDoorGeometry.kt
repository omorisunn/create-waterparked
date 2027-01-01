package net.omori_sunny.create_waterparked.content.attachment.door

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A convex face, wound outwards, in the door's right-handed frame. UV units are blocks. */
internal class DoorFace(
    val vertices: List<Vec3>,
    val normal: Vec3,
    val u: Vec3,
    val origin: Vec3 = vertices.first()
)

/**
 * Shared by the attachment renderer and the server. The aperture cannot depend on
 * a client's tube detail setting. Coordinates are relative to the centre of the
 * slide, with +Z along the tangent, and +X along the lateral.
 */
internal class MechanicalDoorGeometry(
    baseRadius: Float,
    section: FloatArray?,
    private val thickness: Double
) {
    private val sides = if (section == null) 16 else SlideProfile.SAMPLES
    private val radius = bore(baseRadius,section?.maxOrNull() ?: 1f)
    val outerRadius = outerRadius(radius)
    private val inner = List(sides) { i ->
        val angle = (90.0 + 360.0*i/sides).toFloat()
        val r = bore(baseRadius,if (section == null) 1f else SlideProfile.multiplierAt(section,angle))
        val a = Math.toRadians(angle.toDouble())
        Vec3(cos(a),sin(a),.0).scale(r)
    }
    private val outer = inner.map { it.scale(outerRadius/radius) }
    // A chord lies inside the curve. Lead into it from either direction rather
    // than presenting a vertical step where the rider slides along the bottom.
    private val shoulder = inner.map { it.scale(1.0/cos(PI/sides)+.004) }
    private val windows = if (inner.indices.all { i ->
        side(inner[i],inner[(i+1)%sides],inner[(i+2)%sides]) >= -EPS
    }) listOf(inner) else {
        // A custom profile can be concave. Partition it into a fan for clipping
        // only. There must be no solid spokes at the internal edges of the fan.
        List(sides) { i -> listOf(Vec3.ZERO,inner[i],inner[(i+1)%sides]) }
    }

    val frame: List<DoorFace> = buildList {
        for (i in outer.indices) {
            val j = (i+1) % sides
            val a = outer[i]
            val b = outer[j]
            val c = inner[j]
            val d = inner[i]
            val axis = b.subtract(a).normalize()
            val section = listOf(a,b,shoulder[j],shoulder[i])
            add(DoorFace(section.map { it.add(.0,.0,SPAN) },Z,axis))
            add(DoorFace(section.asReversed().map { it.add(.0,.0,-SPAN) },Z.reverse(),axis))
            edge(a,b,-SPAN,SPAN)
            for (dir in intArrayOf(-1,1)) {
                val slope = listOf(shoulder[i].add(.0,.0,dir*SPAN),shoulder[j].add(.0,.0,dir*SPAN),
                    c.add(.0,.0,dir*DEPTH),d.add(.0,.0,dir*DEPTH))
                val normal = axis.cross(slope[3].subtract(slope[0])).normalize().scale(dir.toDouble())
                add(DoorFace(if (dir > 0) slope else slope.asReversed(),normal,axis))
            }
            edge(c,d,-DEPTH,DEPTH)
        }
    }

    /** Keep each iris blade in its own thin layer. Open gaps have no faces. */
    fun panels(mode: MechanicalDoorMode, fraction: Float): List<DoorFace> = buildList {
        val open = if (fraction.isFinite()) fraction.coerceIn(0f,1f).toDouble() else .0
        if (open == 1.0) return@buildList
        if (mode != MechanicalDoorMode.APERTURE) {
            val lift = mode == MechanicalDoorMode.LIFT
            val extent = radius
            for (dir in intArrayOf(-1,1)) {
                val offset = dir*radius*(.5 + open)
                val cx = if (lift) .0 else offset
                val cy = if (lift) offset else .0
                val w = if (lift) extent else radius*.5
                val h = if (lift) radius*.5 else extent
                val leaf = listOf(Vec3(cx-w,cy-h,.0), Vec3(cx+w,cy-h,.0),
                    Vec3(cx+w,cy+h,.0), Vec3(cx-w,cy+h,.0))
                panel(leaf,-PANEL_DEPTH,PANEL_DEPTH,Vec3(1.0,.0,.0),leaf.first(),open == .0)
            }
            return@buildList
        }

        val theta = open * PI
        val pivot = minOf(radius*1.1, radius+thickness*.6)
        val length = pivot + radius*.25
        val width = radius*sin(PI/BLADES)*1.1
        val taper = pivot + radius*.1
        val slab = 2*PANEL_DEPTH/BLADES
        for (i in 0 until BLADES) {
            val angle = 2*PI*i/BLADES
            val p = Vec3(cos(angle)*pivot,sin(angle)*pivot,.0)
            val u = Vec3(-cos(angle+theta),-sin(angle+theta),.0)
            val v = Z.cross(u)
            fun at(x: Double,y: Double) = p.add(u.scale(x)).add(v.scale(y))
            val leaf = listOf(at(.0,-width), at(taper,-width), at(length,-width*.2),
                at(length,width*.2),at(taper,width),at(.0,width))
            val back = -PANEL_DEPTH+i*slab
            panel(leaf,back,back+slab,u,leaf.first(),false)
        }
    }

    private fun MutableList<DoorFace>.panel(
        leaf: List<Vec3>, back: Double, front: Double, u: Vec3, origin: Vec3, closedPair: Boolean
    ) {
        for (window in windows) {
            val poly = clip(leaf,window)
            if (poly.size < 3) continue
            add(DoorFace(poly.map { it.add(.0,.0,front) },Z,u,origin))
            add(DoorFace(poly.asReversed().map { it.add(.0,.0,back) },Z.reverse(),u,origin))
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[(i+1)%poly.size]
                // The meeting line of a closed pair is internal, as are cuts along
                // the window. Only original, exposed blade edges form side walls.
                if (closedPair && (kotlin.math.abs(a.x)+kotlin.math.abs(b.x) < EPS ||
                    kotlin.math.abs(a.y)+kotlin.math.abs(b.y) < EPS)) continue
                if (leaf.indices.any { j ->
                    val c = leaf[j]
                    val d = leaf[(j+1)%leaf.size]
                    kotlin.math.abs(side(c,d,a))+kotlin.math.abs(side(c,d,b)) < EPS
                }) edge(a,b,back,front)
            }
        }
    }

    private fun MutableList<DoorFace>.edge(a: Vec3,b: Vec3,back: Double,front: Double) {
        val delta = b.subtract(a)
        val length2 = delta.lengthSqr()
        if (length2 < EPS*EPS) return
        val u = delta.scale(1.0/sqrt(length2))
        add(DoorFace(listOf(a.add(.0,.0,back),b.add(.0,.0,back),b.add(.0,.0,front),
            a.add(.0,.0,front)),u.cross(Z),u))
    }

    companion object {
        const val SPAN = .25
        const val DEPTH = .08
        private const val PANEL_DEPTH = .07
        fun bore(radius: Float, multiplier: Float) =
            SlideAnchorLiftContract.innerRadius(radius.toDouble(),multiplier.toDouble()).coerceAtLeast(.05)

        fun outerRadius(bore: Double) = bore + maxOf(.11,bore*.035)
        private const val BLADES = 6
        private const val EPS = 1e-9
        private val Z = Vec3(.0,.0,1.0)

        fun offset(ctx: SlideAttachmentModelContext) =
            SlideAttachmentGeometry.axisOffset(ctx,ctx.radius+ctx.wallThickness-SlideAnchorLiftContract.WALL_INSET)

        fun mode(tag: Int) = MechanicalDoorMode.entries.getOrNull(tag) ?: MechanicalDoorMode.SLIDE

        private fun side(a: Vec3,b: Vec3,p: Vec3) = (b.x-a.x)*(p.y-a.y) - (b.y-a.y)*(p.x-a.x)

        /** Clip against a convex, counter-clockwise polygon in the XY plane. */
        internal fun clip(subject: List<Vec3>,window: List<Vec3>): List<Vec3> {
            var points = subject
            for (k in window.indices) {
                if (points.size < 3) return emptyList()
                val a = window[k]
                val b = window[(k+1)%window.size]
                var prev = points.last()
                var from = side(a,b,prev)
                var next: ArrayList<Vec3>? = null
                for (i in points.indices) {
                    val p = points[i]
                    val to = side(a,b,p)
                    if (to < -EPS && next == null) {
                        next = ArrayList(points.size+1)
                        for (j in 0 until i) next.add(points[j])
                    }
                    if (from < -EPS && to > EPS || from > EPS && to < -EPS) {
                        if (next == null) next = ArrayList(points.size+1)
                        next.add(prev.lerp(p,from/(from-to)))
                    }
                    if (to >= -EPS) next?.add(p)
                    prev = p
                    from = to
                }
                if (next != null) points = next
            }
            if (points.size < 3) return emptyList()
            var area = .0
            for (i in 1 until points.lastIndex) area += side(points.first(),points[i],points[i+1])
            return if (area > EPS) points else emptyList()
        }
    }
}
