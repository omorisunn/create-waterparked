package net.omori_sunny.create_waterparked.client.portal

import net.minecraft.core.SectionPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import org.joml.Matrix4f
import org.joml.Quaternionf

/** A view through one or more slide portals. XY crops accumulate through
 * the chain. Only the most recent exit contributes a depth plane. */
internal class PortalPass private constructor(
    val eye: Vec3,
    val view: Matrix4f,
    val orientation: Quaternionf,
    val projection: Matrix4f,
    val depthProjection: Matrix4f,
    val cut: Cut
) {
    val vp = Matrix4f(depthProjection).mul(view)
    val frustum = PortalProjection.frustum(view,depthProjection,eye)

    /** Geometry separating the virtual eye from the exit is outside the view.
     * The GPU also applies this test per fragment to straddling apertures. */
    class Cut(val plane: Vec3, val normal: Vec3) {
        // The virtual eye can be several sections behind the exit. The
        // oblique near plane has already removed those intervening sections.
        fun terrainOrigin(): SectionPos {
            val p = plane.add(normal.scale(.02))
            return SectionPos.of(SectionPos.posToSectionCoord(p.x), SectionPos.posToSectionCoord(p.y),
                SectionPos.posToSectionCoord(p.z))
        }

        fun offset(eye: Vec3) = normal.dot(eye.subtract(plane))

        fun admits(candidate: PortalFrame, rim: PortalRim): Boolean {
            val distance = offset(candidate.center)
            val x = normal.dot(candidate.lateral)
            val y = normal.dot(candidate.up)
            for (point in rim.points) {
                if (distance + x*point.x + y*point.y > 1e-6) return true
            }
            return false
        }
    }

    companion object {
        // One chain may reach the user's depth limit. Several visible siblings
        // share a per-frame budget so a branching corridor cannot grow exponentially.
        const val EXTRA_VIEWS = 4

        fun through(tx: PortalTransform, sourceEye: Vec3, sourceView: Matrix4f, sourceOrientation: Quaternionf,
                    projection: Matrix4f, antialiasHeight: Int): PortalPass? {
            val rotation = Quaternionf(tx.rotation())
            val view = PortalProjection.view(sourceView,rotation)
            val clipped = PortalProjection.clipped(projection,view,tx,sourceEye,antialiasHeight) ?: return null
            val orientation = rotation.mul(sourceOrientation).normalize()
            val cut = Cut(tx.to.center,PortalProjection.exitNormal(tx,sourceEye))
            return PortalPass(tx.point(sourceEye),view,orientation,projection,clipped,cut)
        }
    }
}
