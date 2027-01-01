package net.omori_sunny.create_waterparked.content.attachment.door

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider
import kotlin.math.ceil
import kotlin.math.floor

/** Door faces already end at the physical aperture. No secondary CSG clip or hidden boxes. */
class MechanicalDoorProvider : SlideAttachmentModelProvider() {
    override fun boundingBox(ctx: SlideAttachmentModelContext): AABB {
        val (x,y) = MechanicalDoorGeometry.offset(ctx)
        val r = MechanicalDoorGeometry.outerRadius(MechanicalDoorGeometry.bore(ctx.baseRadius,ctx.sectionMaxMult))
        return AABB(x-r,y-r,-MechanicalDoorGeometry.SPAN,x+r,y+r,MechanicalDoorGeometry.SPAN)
    }

    override fun parts(ctx: SlideAttachmentModelContext): List<Part> {
        val (x,y) = MechanicalDoorGeometry.offset(ctx)
        val mode = MechanicalDoorGeometry.mode(ctx.data.getInt(MechanicalDoorAttachment.TAG_MODE))
        val open = ctx.data.getFloat(MechanicalDoorAttachment.TAG_OPEN)
        val recent = cache.get()
        // Contents only. Never hold level, curve, block entity or mutable tag references.
        val index = recent.indexOfFirst { it.matches(ctx,x,y) }
        val mesh = if (index < 0) {
            if (recent.size == 16) recent.removeAt(0)
            Mesh(ctx,x,y).also { recent.add(it) }
        } else recent[index]
        return mesh.parts(mode,open)
    }

    private class Mesh(ctx: SlideAttachmentModelContext, val x: Double, val y: Double) {
        private val radius = ctx.baseRadius
        private val wall = ctx.wallThickness
        private val profile = ctx.sectionRadii?.copyOf()
        private val layout = MechanicalDoorGeometry(radius,profile,wall.toDouble())
        private val frame = PolygonPart(tile(layout.frame,x,y))
        private var lastMode: MechanicalDoorMode? = null
        private var lastOpen = Float.NaN
        private var last: List<Part> = emptyList()

        fun matches(ctx: SlideAttachmentModelContext, ox: Double, oy: Double) =
            x == ox && y == oy && radius == ctx.baseRadius && wall == ctx.wallThickness &&
                profile.contentEquals(ctx.sectionRadii)

        fun parts(mode: MechanicalDoorMode, open: Float): List<Part> {
            if (mode != lastMode || open != lastOpen) {
                val panels = tile(layout.panels(mode,open),x,y)
                last = if (panels.isEmpty()) listOf(frame) else listOf(frame,PolygonPart(panels))
                lastMode = mode
                lastOpen = open
            }
            return last
        }
    }

    companion object {
        private val cache = ThreadLocal.withInitial { ArrayList<Mesh>(16) }

        /** Split at whole texture boundaries in the plane of each leaf. The UV origin follows
         * the moving blade, so each block spans one full sprite even on a tapered profile. */
        internal fun tile(faces: List<DoorFace>,x: Double,y: Double): List<Quad> = buildList {
            for (face in faces) {
                val n = face.normal
                val u = face.u
                val v = n.cross(u)
                val uv = face.vertices.map {
                    val d = it.subtract(face.origin)
                    Vec3(d.dot(u),d.dot(v),.0)
                }
                val base = face.vertices[0].add(x,y,.0).subtract(u.scale(uv[0].x)).subtract(v.scale(uv[0].y))
                fun point(p: Vec3) = base.add(u.scale(p.x)).add(v.scale(p.y))
                val x0 = floor(uv.minOf { it.x }+1e-9).toInt()
                val y0 = floor(uv.minOf { it.y }+1e-9).toInt()
                val x1 = ceil(uv.maxOf { it.x }-1e-9).toInt()
                val y1 = ceil(uv.maxOf { it.y }-1e-9).toInt()
                for (i in x0 until x1) for (j in y0 until y1) {
                    val p = if (x1-x0 == 1 && y1-y0 == 1) uv else {
                        val a = Vec3(i.toDouble(),j.toDouble(),.0)
                        MechanicalDoorGeometry.clip(uv,listOf(a,a.add(1.0,.0,.0),a.add(1.0,1.0,.0),a.add(.0,1.0,.0)))
                    }
                    if (p.size < 3) continue
                    fun s(k: Int) = (p[k].x-i).toFloat().coerceIn(0f,1f)
                    fun t(k: Int) = (p[k].y-j).toFloat().coerceIn(0f,1f)
                    val a = point(p.first())
                    for (k in 1 until p.lastIndex step 2) {
                        val l = minOf(k+2,p.lastIndex)
                        val b = point(p[k])
                        val c = point(p[k+1])
                        val d = if (l == k+1) c else point(p[l])
                        add(Quad(a.x,a.y,a.z,b.x,b.y,b.z,c.x,c.y,c.z,d.x,d.y,d.z,
                            s(0),t(0),s(k),t(k),s(k+1),t(k+1),s(l),t(l),n.x,n.y,n.z))
                    }
                }
            }
        }
    }
}
