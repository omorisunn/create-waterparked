package net.omori_sunny.create_waterparked.client.particle

import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.particle.slide.*
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import java.util.UUID

/** No world or registry bootstrap. The replicated edge has no open-end flags or wet-span requirement. */
object SlideMouthTest {
    @JvmStatic fun main(args: Array<String>) {
        val dim = ResourceLocation.withDefaultNamespace("overworld")
        val main = FlowSpaceKey.Main(1, dim)
        val carrier = FlowSpaceKey.Contraption(1, dim, UUID(0, 1))
        val scaled = FlowSpaceKey.SubLevel(1, dim, UUID(0, 2))
        val input = object : SlideFxInputs {
            override fun epoch() = 1L
            override fun edges(visit: (SlideEdgeKey) -> Unit) {}
            override fun visual(spec: SlideFluidSpec) = error("No visuals")
            override fun direction(space: FlowSpaceKey, vector: Vec3) = when (space) {
                carrier -> Vec3(vector.z, vector.x, vector.y)
                scaled -> vector
                else -> super.direction(space, vector)
            }
            override fun position(space: FlowSpaceKey, point: Vec3) = when (space) {
                carrier -> direction(space, point)!!.add(10.0, 5.0, -8.0)
                scaled -> Vec3(2 * point.x, .5 * point.y, point.z)
                else -> super.position(space, point)
            }
        }
        val x = Vec3(1.0, .0, .0); val y = Vec3(.0, 1.0, .0); val z = Vec3(.0, .0, 1.0)
        val cfg = WaterslideSectorConfig().apply {
            sectors += WaterslideSector(0, SectorMaterial.OPEN)
            sectors += WaterslideSector(1, SectorMaterial.BLOCK)
        }
        val profile = FloatArray(SlideProfile.SAMPLES) { if (it >= SlideProfile.SAMPLES * 3 / 4) .5f else 1f }
        val frames = listOf(Frame(0f, Vec3.ZERO, z, x, y, 1f, profile), Frame(1f, z.scale(4.0), z, x, y, 2f))
        fun target(space: FlowSpaceKey) = FrozenEdge(SlideEdgeKey(space, 9L, 2L), frames, cfg, y.scale(-32.0), false, false)
        val edge = target(main)
        val end = JetPoint(.5, 3.0, Vec3(.3, -.2, .0), z.scale(6.0), z.scale(-1.0))
        fun hit(x: Double, y: Double, z: Double = .0, terminal: JetPoint = end, geometry: FrozenEdge? = edge) =
            FxMouth.contains(input, geometry, terminal, x, y, z)
        check(hit(.3, -.2))
        check(!hit(1.1, -.2)) { "A clear block beyond the narrow mouth does not receive a splash" }
        check(!hit(.5, -.2) && hit(-.5, -.2)) { "Use the angle-dependent inner wall, not the anchor radius" }
        check(!hit(-.89, -.2) && hit(-.87, -.2))
        check(!hit(.2, .1)) { "Open sector" }
        check(!hit(.3, -.2, 4.0)) { "A column cannot switch to the opposite end" }
        check(!hit(.3, -.2, geometry = null) && !hit(.3, -.2, terminal = end.copy(normal = null)))
        check(!hit(.3, -.2, terminal = end.copy(normal = z)))
        check(!hit(.3, -.2, terminal = end.copy(position = Vec3(.3, -.2, .5))))
        check(!hit(.3, -.2, .05, end.copy(position = Vec3(.3, -.2, .05)))) { "A fixed mouth has no pose lag" }
        val incomplete = FrozenEdge(edge.key, frames.take(1), cfg, edge.gravity, false, false)
        check(!hit(.3, -.2, geometry = incomplete))
        val reverse = end.copy(position = Vec3(.3, -.2, 4.0), velocity = z.scale(-6.0), normal = z)
        check(hit(1.6, -.2, 4.0, reverse) && !hit(2.0, -.2, 4.0, reverse))
        check(!hit(.3, .2, 4.0, reverse))
        val moving = target(carrier)
        val world = reverse.copy(position = input.position(carrier, reverse.position)!!, velocity = x.scale(-6.0), normal = x)
        check(hit(14.0, 6.6, -8.2, world, moving) && !hit(14.0, 6.6, -7.8, world, moving))
        check(hit(14.05, 6.6, -8.2, world.copy(position = world.position.add(.05, .0, .0)), moving))
        check(!hit(14.0, 7.0, -8.2, world, moving))
        check(!hit(.3, -.2, geometry = target(carrier.copy(generation = 2))))
        val stretched = end.copy(position = input.position(scaled, end.position)!!)
        check(hit(.6, -.1, terminal = stretched, geometry = target(scaled)))
        check(!hit(.6, -.2, terminal = stretched, geometry = target(scaled)))
        println("Slide mouth OK: off-centre columns, shaped rim, open sector, reverse, carrier, missing geometry and stale plane")
    }
}
