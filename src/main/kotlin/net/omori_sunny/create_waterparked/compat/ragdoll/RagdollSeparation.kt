package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Correct only the overlap left by Sable after it has solved the individual
 * constraints. No prescribed skeleton, joint offsets, angular or linear speeds.
 * Small errors are local. A large independent correction could pull a shoulder
 * apart, so project all active contacts together and limit relative movement.
 */
internal class RagdollSeparation(count: Int, private val hull: RagdollHull) {
    class Part {
        val boxes = ArrayList<AABB>(1)
        var start: PartPose? = null
        var end: PartPose? = null
        var motion = .0
        var offset = Vec3.ZERO

        fun observe(now: PartPose) {
            val last = start ?: return
            motion = last.p.distanceTo(now.p)
            if (motion.isFinite() && motion <= CompatRules.STEP_LIMIT) end = now
        }
    }

    val parts = Array(count) { Part() }
    fun reset() {
        for (part in parts) {
            part.start = null
            part.end = null
            part.offset = Vec3.ZERO
            part.boxes.clear()
        }
    }

    fun solve(wall: RagdollWall, previous: RagdollWall? = null, following: RagdollWall? = null,
              entry: Boolean = false): Boolean {
        fun visit(part: Part, offset: Vec3) {
            val pose = part.end ?: return
            val from = part.start ?: return
            hull.position(pose,offset)
            for (i in part.boxes.indices) {
                val box = part.boxes[i]
                hull.separate(wall,from,box,part.motion)
                if (previous != null) hull.separate(previous,from,box,part.motion)
                if (following != null) hull.separate(following,from,box,part.motion)
            }
        }
        // Never fit a partial skeleton at launch. A common translation must
        // clear every box before it is allowed to move any of the joints.
        if (entry && parts.any { it.start == null || it.end == null || it.boxes.isEmpty() }) return false
        var coupled = entry
        var any = false
        if (!entry) for (part in parts) {
            if (part.end == null) continue
            var offset = Vec3.ZERO
            for (pass in 0..2) {
                hull.beginSeparation()
                visit(part,offset)
                val push = hull.correction()
                if (push === Vec3.ZERO) break
                offset = offset.add(push)
            }
            if (offset === Vec3.ZERO) continue
            if (!offset.lengthSqr().isFinite()) return false
            part.offset = offset
            any = true
            if (offset.lengthSqr() > SLACK*SLACK) coupled = true
        }
        if (!coupled) return any

        // A common translation preserves every existing joint, even when
        // the installed body geometry or the shoulder positions have changed.
        // Keep the best feasible pass if opposing surfaces pinch the rider.
        val limit = if (entry) ENTRY else MAX
        var translation = Vec3.ZERO
        var best = Vec3.ZERO
        var depth = Double.POSITIVE_INFINITY
        var plane = Vec3.ZERO
        for (pass in 0..6) {
            hull.beginSeparation()
            for (part in parts) visit(part,translation)
            if (hull.overlap < depth) {
                best = translation
                depth = hull.overlap
            }
            if (depth <= RagdollHull.SKIN) break
            // Let a finite edge drop out naturally first. Only a persistent
            // pinch needs the preceding plane on the last two attempts.
            if (pass == 6) break
            val push = hull.correction(if (pass >= 4) plane else Vec3.ZERO)
            plane = hull.contactNormal
            if (push === Vec3.ZERO) break
            translation = translation.add(push)
            if (!translation.lengthSqr().isFinite() || translation.lengthSqr() > limit*limit) break
        }
        if (entry) {
            if (depth > RagdollHull.SKIN || best === Vec3.ZERO) return false
            for (part in parts) part.offset = best
            return true
        }
        for (part in parts) {
            if (part.end == null) continue
            val delta = part.offset.subtract(best)
            if (delta.lengthSqr() > SLACK*SLACK)
                part.offset = best.add(delta.scale(SLACK / delta.length()))
        }
        return true
    }

    private companion object {
        const val SLACK = .006
        const val MAX = .74
        // A downward-pointing limb extends 5/16 block from its
        // centre. Allow a full guide radius for the shared inlet fit.
        const val ENTRY = CompatRules.RADIUS
    }
}
