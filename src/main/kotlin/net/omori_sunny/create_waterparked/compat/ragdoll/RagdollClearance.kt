package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The torso has left the slide. Retire the wall only when the last trailing box
 * clears the exit. This plane only controls lifetime. It never applies a force.
 * Coordinates stay with the slide, including on a rotating carrier.
 */
internal class RagdollClearance(private val started: Long, private val point: Vec3, private val outward: Vec3) {
    private var occupied = true

    fun beginStep() {
        occupied = false
    }

    fun observe(pose: PartPose, box: AABB) {
        if (occupied) return
        val x = outward.dot(pose.x)
        val y = outward.dot(pose.y)
        val z = outward.dot(pose.z)
        val back = pose.p.subtract(point).dot(outward) +
            x*(if (x > .0) box.minX else box.maxX) +
            y*(if (y > .0) box.minY else box.maxY) +
            z*(if (z > .0) box.minZ else box.maxZ)
        if (back <= RagdollHull.SKIN) occupied = true
    }

    // A body caught outside the lip must never acquire permanent guide ownership.
    fun retain(now: Long) = occupied && now-started in 0L until 20L
}
