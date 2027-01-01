package net.omori_sunny.create_waterparked.content.attachment.cross_blade

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import kotlin.math.*

/** The support follows the fitted profile. Never span an opening with a saddle segment. */
internal class BladeMount(private val ctx: SlideAttachmentModelContext, private val angle: Float) {
    val radius = CrossBladeModelProvider.radius(ctx)
    val reach = (ctx.radius - .1f).coerceAtLeast(.05f).toDouble()
    val pivot = CrossBladeModelProvider.pivot(ctx)
    val support = atan2(-pivot.y,-pivot.x)
    val winding = if (SlideAttachmentGeometry.basis(ctx).second.dot(ctx.up) < 0) -1 else 1
    private val placed = ctx.sectorConfig?.let(WaterslideSectorLayout::place)
    private fun theta(offset: Double) = angle + winding * Math.toDegrees(offset).toFloat()
    private fun solidAt(offset: Double) =
        placed == null || WaterslideSectorLayout.sectorAt(placed,theta(offset))?.sector?.material != SectorMaterial.OPEN
    private fun wallAt(offset: Double) =
        (ctx.baseRadius * ctx.sectionMultAt(theta(offset)) - .1f).coerceAtLeast(.05f).toDouble()

    fun saddleMask(): Int {
        val step = min(.17, 2*min(1.0/16,radius/9)/reach)
        var mask = 0
        for (i in -2..2) {
            if (i == 0 || solidAt((i-.5)*step) && solidAt((i+.5)*step)) mask = mask or (1 shl (i+2))
        }
        return mask
    }

    fun mesh(contact: BladeFaces? = null) = CrossBladeMesh(radius,reach,::wallAt,::solidAt,contact)
}

internal enum class BladePart { BLADE, HUB, SUPPORT }
internal fun interface BladeFaces {
    fun face(part: BladePart, a: Vec3, b: Vec3, c: Vec3, d: Vec3)
}

/** Unscaled block-space geometry at the spindle origin. The shoe points down local +X;
 * its bearing and the rotor's phase are independent pose transforms. */
internal class CrossBladeMesh(
    radius: Double,
    reach: Double,
    wallAt: (Double) -> Double = { reach },
    solidAt: (Double) -> Boolean = { true },
    private val contact: BladeFaces? = null
) {
    companion object {
        const val FIRST_ARM = -PI / 8
    }

    val rotor: Map<String,List<Quad>>
    val fixed: Map<String,List<Quad>>

    init {
        val unit = min(1.0 / 16, radius / 9)
        rotor = Builder(BladePart.HUB).apply {
            val w = unit * 1.6
            val tip = sqrt(radius * radius - w * w)
            repeat(4) { arm ->
                part = BladePart.BLADE
                angle = arm * PI / 2 + FIRST_ARM
                // Two flat grinds converge to a thin edge. The clipped tip runs
                // obliquely across all three strips, always inside the swept disc.
                val y = doubleArrayOf(-w, -.8 * unit, 1.1 * unit, w)
                val h = doubleArrayOf(.09 * unit, .5 * unit, .5 * unit, .375 * unit)
                val surface = arrayOf("edge", "steel", "iron")
                fun p(i: Int, outer: Boolean, side: Int) = point(
                    if (outer) tip - (y[i] + w) * .48 else 2.0 * unit, y[i], h[i] * side)
                for (i in 0..2) {
                    val j = i + 1
                    face(surface[i], p(i,false,1), p(i,true,1), p(j,true,1), p(j,false,1))
                    face(surface[i], p(i,true,-1), p(i,false,-1), p(j,false,-1), p(j,true,-1))
                    face("edge", p(i,true,-1), p(j,true,-1), p(j,true,1), p(i,true,1))
                }
                face("edge",p(0,false,-1),p(0,true,-1),p(0,true,1),p(0,false,1))
                face("black",p(3,true,-1),p(3,false,-1),p(3,false,1),p(3,true,1))
                part = BladePart.HUB
                box("black",1.75*unit,3.5*unit,1.68*unit,-.67*unit,.67*unit)
                box("brass",2.75*unit,3.375*unit,1.8*unit,-.8*unit,.8*unit)
                box("steel",2.84*unit,3.28*unit,.32*unit,-.94*unit,.94*unit)
            }
            angle = 0.0
            box("iron",-2.25*unit,2.25*unit,2.25*unit,-1.2*unit,1.2*unit)
            angle = PI/4
            box("brass",-2.18*unit,2.18*unit,2.18*unit,-1.48*unit,1.48*unit)
            angle = 0.0
            box("brass",-2*unit,2*unit,2*unit,-1.55*unit,1.55*unit)
            box("black",-1.35*unit,1.35*unit,1.35*unit,-1.7*unit,1.7*unit)
            angle = PI/4
            box("steel",-.88*unit,.88*unit,.88*unit,-1.89*unit,1.89*unit)
        }.faces
        fixed = Builder(BladePart.SUPPORT).apply {
            box("black",-unit,unit,unit,1.71*unit,5*unit)
            box("brass",-1.7*unit,1.7*unit,1.7*unit,2.45*unit,4.75*unit)
            // Split the copycat beam at tile boundaries. Its UVs can be remapped to
            // a block atlas sprite without sampling its neighbours.
            var x = 1.7*unit
            while (x < reach) {
                val end = if (contact == null) min(reach,x+1) else reach
                box("beam",x,end,1.06*unit,2.75*unit,4.5*unit)
                x = end
            }
            box("stripe",1.8*unit,reach-.5*unit,.65*unit,4.5*unit,4.65*unit)
            // Segmented saddle follows the actual (possibly non-circular) profile.
            val step = min(.17, 2*unit / reach)
            for (i in -2..2) {
                val a = (i-.5)*step; val b = (i+.5)*step
                if (i != 0 && (!solidAt(a) || !solidAt(b))) continue
                val r = wallAt(a); val s = wallAt(b)
                val ax = cos(a)*r; val ay = sin(a)*r; val bx = cos(b)*s; val by = sin(b)*s
                angle = atan2(by-ay,bx-ax) - PI/2
                offset = Vec3((ax+bx)*.5,(ay+by)*.5,.0)
                val half = hypot(bx-ax,by-ay)*.5
                box("iron",-1.25*unit,.6*unit,half,1.8*unit,5.1*unit)
                box(if (i == 0) "stripe" else "brass",-1.5*unit,-1.25*unit,half*.98,2*unit,4.9*unit)
                if (abs(i) == 2) box("steel",-1.78*unit,-1.5*unit,half*.4,3*unit,3.85*unit)
            }
        }.faces
    }

    private inner class Builder(var part: BladePart) {
        val faces = linkedMapOf<String,MutableList<Quad>>()
        var offset = Vec3.ZERO
        var angle = .0
        fun point(x: Double, y: Double, z: Double) = offset.add(x*cos(angle)-y*sin(angle), x*sin(angle)+y*cos(angle), z)

        fun box(mat: String, x0: Double, x1: Double, width: Double, z0: Double, z1: Double) {
            val a = point(x0,-width,z0); val b = point(x1,-width,z0)
            val c = point(x1,width,z0); val d = point(x0,width,z0)
            val e = point(x0,-width,z1); val f = point(x1,-width,z1)
            val g = point(x1,width,z1); val h = point(x0,width,z1)
            face(mat,a,d,c,b); face(mat,e,f,g,h)
            face(mat,a,b,f,e); face(mat,c,d,h,g)
            face(mat,d,a,e,h); face(mat,b,c,g,f)
        }

        fun face(mat: String, a: Vec3, b: Vec3, c: Vec3, d: Vec3) {
            if (contact != null) {
                contact.face(part,a,b,c,d)
                return
            }
            // Orthonormal projection, not the AABB of a sloping grind or mitred tip.
            val u = b.subtract(a).normalize()
            val n = u.cross(d.subtract(a)).normalize()
            val v = n.cross(u)
            val ac = c.subtract(a); val ad = d.subtract(a)
            faces.getOrPut(mat) { arrayListOf() }.add(Quad(a.x,a.y,a.z, b.x,b.y,b.z, c.x,c.y,c.z, d.x,d.y,d.z,
                0f,0f, a.distanceTo(b).toFloat(),0f, ac.dot(u).toFloat(),ac.dot(v).toFloat(),
                ad.dot(u).toFloat(),ad.dot(v).toFloat(), n.x,n.y,n.z))
        }
    }
}
