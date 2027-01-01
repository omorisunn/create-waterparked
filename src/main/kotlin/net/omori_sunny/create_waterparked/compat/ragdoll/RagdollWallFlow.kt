package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared by the two triangles of an inner wall quad. The four corners carry
 * (arc fraction, angular fraction) = (0,0), (0,1), (1,1), (1,0).
 * Interpolate on the actual swept face: a hand in a tight bend may touch a
 * different strip or even a different flow direction than the torso.
 */
internal class RagdollWallFlow(private val wall: RagdollWall, private val strip: Int,
                               private val lo: Double, private val hi: Double,
                               private val b: Vec3, private val d: Vec3) {
    val live get() = wall.field != null

    fun sample(face: WallTriangle, point: Vector3d): Current? {
        val field = wall.field ?: return null
        // ca and ab are inward unit edge normals. These ratios are barycentric
        // weights and do not change when the solver flips the face winding.
        fun weight(vertex: Vec3, normal: Vec3): Double {
            val a = face.a
            val length = (vertex.x-a.x)*normal.x + (vertex.y-a.y)*normal.y + (vertex.z-a.z)*normal.z
            return ((point.x-a.x)*normal.x + (point.y-a.y)*normal.y + (point.z-a.z)*normal.z) / length
        }
        val wb = weight(face.b,face.ca)
        val wc = weight(face.c,face.ab)
        if (!wb.isFinite() || !wc.isFinite()) return null
        fun fraction(zero: Vec3) = ((if (face.b === zero) .0 else wb) +
            (if (face.c === zero) .0 else wc)).coerceIn(.0,1.0)
        val edge = wall.edge
        val s = edge.arc[strip] + (edge.arc[strip+1] - edge.arc[strip]) * fraction(b)
        val run = field.sample(s) ?: return null
        val film = SurfaceProfileBuilder.interpolate(run,s) ?: return null
        if (film.thickness <= .0 || film.halfAngle <= .0) return null
        val offset = lo + (hi-lo)*fraction(d) - film.centerAngle
        if (abs(atan2(sin(offset),cos(offset))) > film.halfAngle) return null
        // The normal collision stays with Sable. Water only drives the component
        // in the touched face, including on a flared or tapered slide.
        val tangent = edge.tangent(s)
        val along = tangent.subtract(face.normal.scale(tangent.dot(face.normal))).normalize()
        return Current(along,run.flowSign * film.speed)
    }

    class Current(val tangent: Vec3, val signedSpeed: Double)
}
