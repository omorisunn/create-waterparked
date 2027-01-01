package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Sable has already rotated and integrated the part. Its proposed slide
 * correction is a translation, so each separating axis stays fixed over
 * the entire sweep. Only run this test on solid voxels in the broad phase.
 */
internal object RagdollBlockSweep {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private const val EPS = 1e-7

    fun clear(pose: PartPose, box: AABB, delta: Vec3, solid: AABB, release: Boolean): Boolean {
        val center = pose.p.add(pose.vector(box.center)).subtract(solid.center)
        var enter = .0
        var exit = 1.0
        var nearest = Double.NEGATIVE_INFINITY
        var clearsNearFace = false
        fun separated(axis: Vec3): Boolean {
            val length = sqrt(axis.lengthSqr())
            if (length < 1e-10) return false
            val width = .5 * (abs(axis.x)*solid.xsize + abs(axis.y)*solid.ysize + abs(axis.z)*solid.zsize +
                abs(axis.dot(pose.x))*box.xsize + abs(axis.dot(pose.y))*box.ysize + abs(axis.dot(pose.z))*box.zsize)
            val d = center.dot(axis)
            val v = delta.dot(axis)
            val gap = (abs(d) - width) / length
            if (gap > nearest) {
                nearest = gap
                clearsNearFace = d*v > .0 && abs(d+v) > width + EPS*length
            }

            // Intersect the time intervals during which the two projections
            // overlap. Checking just the two endpoints can skip a thin panel.
            val pad = width + EPS*length
            if (abs(v) < 1e-13*length) return abs(d) > pad
            val a = (-pad-d)/v
            val b = (pad-d)/v
            enter = maxOf(enter,minOf(a,b))
            exit = minOf(exit,maxOf(a,b))
            return enter > exit
        }
        if (separated(x) || separated(y) || separated(z) ||
            separated(pose.x) || separated(pose.y) || separated(pose.z)) return true
        fun edges(axis: Vec3) = separated(axis.cross(x)) || separated(axis.cross(y)) || separated(axis.cross(z))
        if (edges(pose.x) || edges(pose.y) || edges(pose.z)) return true
        // Never enter a new voxel or leave through its far face. For an
        // existing overlap, require strictly decreasing penetration along
        // the shallowest axis and complete clearance at the destination.
        return release && nearest <= .0 && clearsNearFace
    }
}
