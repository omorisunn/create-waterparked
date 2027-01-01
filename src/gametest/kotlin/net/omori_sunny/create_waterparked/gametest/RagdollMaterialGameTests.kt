package net.omori_sunny.create_waterparked.gametest

import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.fluids.FluidStack
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.compat.ragdoll.*
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideFluidSpec
import net.omori_sunny.create_waterparked.game.flow.api.FluidCategory
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import net.omori_sunny.create_waterparked.game.flow.api.WetSpan
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import org.joml.Matrix3d
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RagdollMaterialGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun ragdollUsesTheTouchedSableSector(test: GameTestHelper) {
        fun id(name: String) = ResourceLocation.withDefaultNamespace(name)
        fun mu(name: String) = SlideCurveGeometry.wallFriction(id(name))
        check(mu("ice") == .0 && mu("missing_wall_material") == .0)
        check(abs(mu("mud")-.25) < 1e-6 && abs(mu("gray_concrete")-1.0) < 1e-6)
        check(abs(mu("honey_block")-1.65) < 1e-6)
        val config = WaterslideSectorConfig().apply {
            startAngle = 180f
            sectors.add(WaterslideSector(1,SectorMaterial.BLOCK,id("ice"),SectorType.FIXED,90f))
            sectors.add(WaterslideSector(2,SectorMaterial.BLOCK,id("honey_block"),SectorType.FIXED,90f))
            sectors.add(WaterslideSector(3,SectorMaterial.OPEN))
        }
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        val frames = listOf(Frame(.0f,Vec3.ZERO,z,x,y,1f),Frame(1f,z.scale(8.0),z,x,y,1f))
        val edge = FrozenEdge(SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L),frames,config,y.reverse(),true,true)
        val wall = RagdollWall(edge,.125)
        val faces = ArrayList<WallTriangle>()
        wall.strip(0).nearby(Vec3.ZERO,4.0,4.0,12.0,faces)
        check(faces.isNotEmpty())
        for (face in faces) {
            val mid = face.a.add(face.b).add(face.c).scale(1.0/3)
            check(face.material == id(if (mid.x < .0) "ice" else "honey_block"))
        }
        val hull = RagdollHull()
        val box = AABB(-.06,-.06,-.06,.06,.06,.06)
        fun sample(radial: Vec3, expected: String?) {
            val pose = PartPose(z.scale(4.0).add(radial.scale(.88)),x,y,z)
            check(hull.begin(pose,radial.scale(4.0).add(z.scale(12.0)),Vec3.ZERO,.025,1.0,Matrix3d().scaling(15.0)))
            hull.sweep(wall,box)
            val impulse = hull.impulse
            check(impulse.solve() == (expected != null))
            if (expected == null) return
            impulse.friction(SlideCurveGeometry::wallFriction)
            check(impulse.resolved > 0)
            for (i in 0 until impulse.resolved) check(impulse.point(i).material == id(expected))
            if (expected == "ice") check(abs(impulse.linear.z) < 1e-7) else check(impulse.linear.z < -1.0)
        }
        sample(x.subtract(y).normalize(),"honey_block")
        sample(x.add(y).normalize().reverse(),"ice")
        sample(y,null)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun waterOnlyCarriesCoveredRagdollParts(test: GameTestHelper) {
        val x = Vec3(1.0,.0,.0)
        val y = Vec3(.0,1.0,.0)
        val z = Vec3(.0,.0,1.0)
        val material = ResourceLocation.withDefaultNamespace("gray_concrete")
        val water = SlideFluidSpec(FluidStack(Fluids.WATER,1),FluidCategory.WATER)
        val sectors = WaterslideSectorConfig().apply {
            startAngle = 180f
            sectors.add(WaterslideSector(1,SectorMaterial.BLOCK,material))
            sectors.add(WaterslideSector(2,SectorMaterial.OPEN))
        }
        val frames = listOf(Frame(0f,Vec3.ZERO,z,x,y,1f),Frame(1f,z.scale(8.0),z,x,y,1f))
        val edge = FrozenEdge(SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L),frames,sectors,y.scale(-32.0),true,true)
        val wall = RagdollWall(edge,.125)
        val hull = RagdollHull()
        val box = AABB(-.06,-.06,-.06,.06,.06,.06)
        fun film(sign: Int, speed: Double = .4): SlideSurfaceField {
            fun section(s: Double) = SurfaceCrossSection(s,-Math.PI*.5,.36,.98,.01,speed,.0,.0,thickness=.01)
            val wet = WetSpan(3.0,5.0,sign,water,speed,sections=listOf(section(3.0),section(5.0)))
            return SlideSurfaceField(edge.key,edge.length,1,listOf(wet))
        }
        fun hit(s: Double, radial: Vec3, wet: Boolean, axial: Double = .1): Double {
            val pose = PartPose(z.scale(s).add(radial.scale(.88)),x,y,z)
            check(hull.begin(pose,radial.scale(4.0).add(z.scale(axial)),Vec3.ZERO,.025,1.0,Matrix3d().scaling(15.0)))
            hull.sweep(wall,box)
            val impulse = hull.impulse
            check(impulse.solve() && impulse.resolved > 0)
            val delta = impulse.current(pose,.025,4.0,20.0)
            impulse.friction(SlideCurveGeometry::wallFriction)
            for (i in 0 until impulse.resolved) {
                val row = impulse.point(i)
                if (row.push <= 1e-9) continue
                check(row.material == material && row.wet == wet) { "wet=$wet at $s, radial=$radial" }
                if (wet) check(row.friction <= row.push*.003 + 1e-8)
            }
            check(abs(delta.x)+abs(delta.y) < 1e-7)
            return delta.z
        }
        val down = y.reverse()
        check(hit(4.0,down,false) == .0)
        wall.field = film(1)
        check(hit(4.0,down,true,.0) in .04..0.045)
        check(hit(4.0,down,true,.8) == .0)
        check(hit(2.0,down,false) == .0)
        check(hit(6.0,down,false) == .0)
        check(hit(4.0,x.subtract(y).normalize(),false) == .0)
        wall.field = film(-1)
        check(hit(4.0,down,true) < .0)
        wall.field = film(0,.0)
        check(hit(4.0,down,true) == .0)
        wall.field = null
        check(hit(4.0,down,false) == .0)
        test.succeed()
    }
}
