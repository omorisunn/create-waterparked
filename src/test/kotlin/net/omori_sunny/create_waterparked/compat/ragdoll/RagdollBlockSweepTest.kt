package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.random.Random

/** Reference against the whole swept volume. It is the sum of four segments.
 * Subtracting the block adds three more. The face normals of the resulting
 * convex volume are cross products of pairs of these seven generators. */
internal object RagdollBlockSweepTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)

    private fun outside(p: PartPose, b: AABB, d: Vec3, s: AABB): Boolean {
        val center = p.p.add(p.vector(b.center)).add(d.scale(.5)).subtract(s.center)
        val edges = arrayOf(p.x.scale(b.xsize),p.y.scale(b.ysize),p.z.scale(b.zsize),
            x.scale(s.xsize),y.scale(s.ysize),z.scale(s.zsize),d)
        for (i in edges.indices) for (j in 0 until i) {
            val n = edges[i].cross(edges[j])
            if (n.lengthSqr() < 1e-24) continue
            val width = edges.sumOf { abs(it.dot(n)) }*.5
            if (abs(center.dot(n)) > width + 1e-7*n.length()) return true
        }
        return false
    }

    fun run() {
        val rng = Random(835565)
        fun random(s: Double = 1.0) = Vec3(rng.nextDouble(-s,s),rng.nextDouble(-s,s),rng.nextDouble(-s,s))
        fun box(max: Double): AABB {
            val c = random(max*.3)
            val e = Vec3(rng.nextDouble(.0001,max),rng.nextDouble(.0001,max),rng.nextDouble(.0001,max))
            return AABB(c.subtract(e),c.add(e))
        }
        repeat(4096) { i ->
            val b = box(.33)
            val obstacle = box(.7)
            val o = if (i%3 == 0) random(.25) else random()
            val p = PartPose(o,x,y,z).advance(Vec3.ZERO,if (i%10 == 0) Vec3.ZERO else random(7.0),1.0)
            val d = if (i%8 == 0) Vec3.ZERO else random(.45)
            val clear = RagdollBlockSweep.clear(p,b,d,obstacle,false)
            check(clear == outside(p,b,d,obstacle)) { "Sweep $i, origin $o" }
            if (RagdollBlockSweep.clear(p,b,d,obstacle,true)) {
                if (!clear) check(!outside(p,b,Vec3.ZERO,obstacle))
                check(outside(PartPose(o.add(d),p.x,p.y,p.z),b,Vec3.ZERO,obstacle))
            } else check(!clear)
        }
    }
}
