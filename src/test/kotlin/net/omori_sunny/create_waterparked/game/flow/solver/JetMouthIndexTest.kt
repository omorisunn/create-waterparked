package net.omori_sunny.create_waterparked.game.flow.solver

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import kotlin.math.atan2
import kotlin.random.Random

internal object JetMouthIndexTest {
    /** Independent exhaustive check of both lips, in insertion order, with no grid or radial culling. */
    internal fun reference(edges: List<FrozenEdge>, a: Vec3, b: Vec3, source: SlideEdgeKey, limit: Double): JetSweep.Crossing? {
        var hit: JetSweep.Crossing? = null
        for (edge in edges) {
            if (source == edge.key) continue
            for (side in 0..1) {
                if (if (side == 0) !edge.openStart else !edge.openEnd) continue
                val frame = if (side == 0) edge.frames.first() else edge.frames.last()
                val normal = frame.tangent.scale(if (side == 0) 1.0 else -1.0)
                val before = a.subtract(frame.center)
                val after = b.subtract(frame.center)
                val u = before.dot(normal)
                val w = after.dot(normal)
                if (u >= 0 || w < 0) continue
                val t = -u/(w-u)
                if (t >= (hit?.fraction ?: limit)) continue
                val radial = before.lerp(after,t)
                val angle = atan2(radial.dot(frame.up),radial.dot(frame.lateral))
                if (radial.length() <= frame.wall(angle) && edge.interval(angle) != null)
                    hit = JetSweep.Crossing(edge.key,t,normal)
            }
        }
        return hit
    }

    fun run() {
        val space = FlowSpaceKey.Ponder.fresh()
        val source = SlideEdgeKey(space,-1,-2)
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        val config = WaterslideSectorConfig().apply {
            startAngle = 180f
            sectors += WaterslideSector(1,SectorMaterial.BLOCK)
            sectors += WaterslideSector(2,SectorMaterial.OPEN)
        }
        fun edge(id: Long, center: Vec3, radius: Float = 1f, profile: FloatArray? = null): FrozenEdge {
            val a = Frame(0f,center,z,x,y,radius,profile)
            val b = a.copy(t = 1f,center = center.add(z.scale(4.0)))
            return FrozenEdge(SlideEdgeKey(space,id,id+1),listOf(a,b),config,y.scale(-32.0),true,true)
        }
        check(JetSweep.MouthIndex(emptyList()).empty)
        val overlapping = listOf(edge(1,Vec3.ZERO),edge(3,Vec3.ZERO))
        val random = Random(9812)
        val profile = FloatArray(SlideProfile.SAMPLES) { if (it % 2 == 0) .3f else 3f }
        val many = overlapping + List(80) { i ->
            edge(10L+2*i,Vec3((i%10-5)*8.0, -16.0, (i/10-4)*8.0),1.5f,profile)
        }
        for (edges in listOf(overlapping,many,many+edge(200,Vec3(-700.0,100.0,500.0),20f,profile))) {
            val index = JetSweep.MouthIndex(edges)
            val a = Vec3(.0,-.5,-.5)
            val b = a.add(z)
            check(index.crossing(a,b,source,1.0)?.edge == overlapping.first().key)
            check(index.crossing(a,b,overlapping.first().key,1.0)?.edge == overlapping.last().key)
            check(index.crossing(a,b,source,.5) == null) // a wall wins a tie
            val end = a.add(z.scale(.5))
            check(index.crossing(a,end,source,1.0) == null) // a wall exactly at the endpoint
            val terminal = checkNotNull(index.crossing(a,end,source,Double.POSITIVE_INFINITY))
            check(terminal.edge == overlapping.first().key && terminal.fraction == 1.0)
            check(index.crossing(a.add(y),b.add(y),source,1.0) == null) // missing upper sector
            repeat(2000) { i ->
                val receiver = edges.random(random)
                val first = i % 2 == 0
                val lip = if (first) receiver.frames.first() else receiver.frames.last()
                val offset = lip.center.add(random.nextDouble(-2.0,2.0),random.nextDouble(-2.0,2.0),.0)
                val dz = (if (first) 1.0 else -1.0) * (if (i%3 == 0) 18.0 else 1.0)
                val from = offset.add(.0,.0,-random.nextDouble()*dz)
                val to = from.add(random.nextDouble(-.3,.3),.0,dz)
                val self = if (i%7 == 0) receiver.key else source
                val limit = random.nextDouble()
                val expected = reference(edges,from,to,self,limit)
                val actual = index.crossing(from,to,self,limit)
                check(expected?.edge == actual?.edge && expected?.fraction == actual?.fraction && expected?.inward == actual?.inward)
            }
        }
    }
}
