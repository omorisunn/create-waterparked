package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentPos
import net.omori_sunny.create_waterparked.content.attachment.door.DoorFace
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorGeometry
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorMode
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import kotlin.math.abs

/** Contact surfaces in slide space. The frame stays solid when the leaves retract. */
internal class RagdollDoor(
    private val pose: PartPose,
    private val layout: MechanicalDoorGeometry,
    private val occupied: () -> Unit
) {
    private var frame: WallStrip? = null
    private var leaves: WallStrip? = null
    private var mode = MechanicalDoorMode.SLIDE
    private var open = 0f

    fun update(mode: MechanicalDoorMode, open: Float) {
        if (this.mode != mode || this.open != open) {
            this.mode = mode
            this.open = open
            leaves = null
        }
    }

    private fun mesh(faces: List<DoorFace>): WallStrip {
        val triangles = ArrayList<WallTriangle>(faces.size*2)
        for (face in faces) {
            val vertices = face.vertices.map { pose.p.add(pose.vector(it)) }
            val a = vertices.first()
            val n = pose.vector(face.normal)
            for (i in 1 until vertices.lastIndex) {
                val b = vertices[i]
                val c = vertices[i+1]
                if (b.subtract(a).cross(c.subtract(a)).dot(n) > 1e-10)
                    triangles.add(WallTriangle(a,b,c,n))
            }
        }
        return WallStrip(triangles.toTypedArray())
    }

    /** Placement probes use the same bounds without holding an unoccupied gate. */
    fun covers(mid: Vec3, x: Double, y: Double, z: Double, hold: Boolean = false): Boolean {
        // Use the same swept AABB as the slide, including rotation. An outstretched
        // hand alone can keep a closing door from advancing. The hold applies no force.
        fun gap(a: Vec3): Double = abs((mid.x-pose.p.x)*a.x+(mid.y-pose.p.y)*a.y+(mid.z-pose.p.z)*a.z) -
            abs(a.x)*x - abs(a.y)*y - abs(a.z)*z
        val along = gap(pose.z)
        if (along > MechanicalDoorGeometry.SPAN) return false
        val dx = gap(pose.x).coerceAtLeast(.0)
        val dy = gap(pose.y).coerceAtLeast(.0)
        if (dx*dx+dy*dy > layout.outerRadius*layout.outerRadius) return false
        if (hold && along <= MechanicalDoorGeometry.DEPTH) occupied()
        return true
    }

    fun nearby(mid: Vec3, x: Double, y: Double, z: Double, out: ArrayList<WallTriangle>) {
        if (!covers(mid,x,y,z,hold = true)) return
        val rim = frame ?: mesh(layout.frame).also { frame = it }
        rim.nearby(mid,x,y,z,out)
        if (open >= 1f) return
        val panels = leaves ?: mesh(layout.panels(mode,open)).also { leaves = it }
        panels.nearby(mid,x,y,z,out)
    }
}

/** Reuse each binding while its curve, host and attachment position are unchanged.
 * Membership is rechecked before a substep, outside the per-part loop. */
internal class RagdollDoors {
    private class Binding(val host: SlideAttachmentBlockEntity, val door: MechanicalDoorAttachment,
                          val t: Float, val surface: RagdollDoor)
    private val bindings = ArrayList<Binding>()
    private val active = ArrayList<RagdollDoor>()

    fun refresh(edge: GuideEdge): List<RagdollDoor> {
        active.clear()
        val level = edge.access.level
        edge.stations(doorsOnly = true) { host, _ ->
            val door = host.attachment() as? MechanicalDoorAttachment ?: return@stations
            val e = door.entry
            val i = active.size
            val cached = bindings.getOrNull(i)
            val surface = if (cached != null && cached.host === host && cached.door === door && cached.t == e.t) {
                cached.surface
            } else {
                val pos = SlideAttachmentPos(e.curveA,e.curveB,e.site,e.t,e.angle)
                val ctx = AttachmentAccess.resolve(level,door.type,pos,host.blockPos,host)?.context ?: return@stations
                val (x,y,z) = SlideAttachmentGeometry.basis(ctx)
                val (ox,oy) = MechanicalDoorGeometry.offset(ctx)
                val center = ctx.position.add(x.scale(ox)).add(y.scale(oy))
                val layout = MechanicalDoorGeometry(ctx.baseRadius,ctx.sectionRadii,ctx.wallThickness.toDouble())
                val gate = RagdollDoor(PartPose(center,x,y,z),layout) { door.holdOpen(level.gameTime) }
                val binding = Binding(host,door,e.t,gate)
                if (i == bindings.size) bindings.add(binding) else bindings[i] = binding
                gate
            }
            val data = door.data
            surface.update(MechanicalDoorGeometry.mode(data.getInt(MechanicalDoorAttachment.TAG_MODE)),
                data.getFloat(MechanicalDoorAttachment.TAG_OPEN))
            active.add(surface)
        }
        while (bindings.size > active.size) bindings.removeAt(bindings.lastIndex)
        return active
    }
}
