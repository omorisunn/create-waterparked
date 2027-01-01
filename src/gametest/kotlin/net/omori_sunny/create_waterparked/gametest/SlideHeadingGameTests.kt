package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import com.simibubi.create.content.trains.track.TrackMaterial
import dev.silvergold.simulatedcoasters.track.CoasterBezierRailFrames as Rails
import dev.silvergold.simulatedcoasters.track.CoasterPeerCurveHandleLengths as Handles
import net.createmod.catnip.data.Couple
import net.createmod.catnip.math.VecHelper
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import kotlin.math.abs

/** A sub-level can have large plot coordinates even near the player's world
 * origin. Keep both block lookups inside the test structure. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideHeadingGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun slideRailFramesUseLocalTangents(test: GameTestHelper) {
        val a = test.absolutePos(BlockPos(0,1,1))
        val axis = Vec3(1.0,.0,.0)
        val up = Vec3(.0,1.0,.0)
        val origin = Vec3(28_000_000.75,64.0,-16_500_000.5)
        val end = origin.add(axis.scale(3.0))
        fun track(material: TrackMaterial) = BezierConnection(Couple.create(a,a.east(3)),Couple.create(origin,end),
            Couple.create(axis,axis.reverse()),Couple.create(up,up),true,false,material)
        val slide = track(WaterslideTrackMaterials.WATERSLIDE)
        val normal = track(TrackMaterial.ANDESITE)
        val left = Handles.controlPointWorld(normal,0)
        val right = Handles.controlPointWorld(normal,1)
        val tangentAt = SlideCurveGeometry.TangentSampler(slide)
        for (i in 0..127) {
            val t = i / 127f
            val tangent = tangentAt(t)
            check(tangent.distanceToSqr(axis) < 1e-18)
            check(Rails.unitTangentAt(slide,t).distanceToSqr(tangent) < 1e-18)
            val side = Rails.lateralAt(slide,t,test.level)
            val top = Rails.faceUpAt(slide,t,test.level)
            check(abs(tangent.dot(side)) < 1e-8 && abs(tangent.dot(top)) < 1e-8)
            check(side.cross(top).dot(axis) > .999999)
            val raw = VecHelper.bezierDerivative(origin,end,left,right,t)
            val expected = if (raw.lengthSqr() < 1e-12) up else raw.normalize()
            check(Rails.unitTangentAt(normal,t).distanceToSqr(expected) < 1e-18)
        }
        test.succeed()
    }
}
