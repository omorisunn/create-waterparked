package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

/** The rails end in midair. Nothing links the launch lip to the receiver. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideLandingGameTests {
    private val east = Vec3(1.0, .0, .0)
    private val up = Vec3(.0, 1.0, .0)

    private class Course(val test: GameTestHelper) {
        val level = test.level
        val access = MainSlideSpaceAccess(level)
        val launch = section(2, 8)
        val receiver = section(12, 24)

        private fun section(i: Int, j: Int): BezierConnection {
            fun place(x: Int): WaterslideAnchorBlockEntity {
                val p = BlockPos(x, 1, 2)
                test.setBlock(p.below(), Blocks.STONE)
                test.setBlock(p, ModBlocks.WATERSLIDE_ANCHOR)
                return test.getBlockEntity(p)
            }
            val a = place(i)
            val b = place(j)
            val start = a.resolvedSlideCenter(a.rawSlideLift())
            val end = b.resolvedSlideCenter(b.rawSlideLift())
            val curve = BezierConnection(Couple.create(a.blockPos, b.blockPos), Couple.create(start, end),
                Couple.create(east, east.reverse()), Couple.create(up, up), true, false,
                WaterslideTrackMaterials.WATERSLIDE)
            fun connect(from: WaterslideAnchorBlockEntity, to: WaterslideAnchorBlockEntity, edge: BezierConnection) {
                AnchorPeerCurveDataAccess::class.java.cast(from).`waterparked$anchorPeerCurves`()[to.blockPos] = edge
                from.setSectorConfig(to.blockPos, WaterslideSectorConfig.defaultConfig())
            }
            connect(a, b, curve)
            connect(b, a, curve.secondary())
            return curve
        }

        // Both lips can extend beyond the Bezier endpoints. Use the same
        // physical frames as the renderer and swept movement.
        fun lip(edge: BezierConnection, first: Boolean): Vec3 {
            val key = SlideEdgeKey(ServerWaterSimulation.spaceKey(access), edge.bePositions.first, edge.bePositions.second)
            val shape = checkNotNull(ServerWaterSimulation.frozen(key))
            return if (first) shape.frames.first().center else shape.frames.last().center
        }

        fun start(body: () -> Unit) {
            ServerWaterSimulation.resync(level)
            test.runAfterDelay(8) {
                body()
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span", batch = "slide_flight")
    fun lipsHaveOneWayFiniteClearance(test: GameTestHelper) {
        val course = Course(test)
        course.start {
            val probe = PlayerSlideController.landingProbe(course.access, .3, .52)
            val v = east.scale(28.0)
            val p = course.lip(course.receiver, true)
            val a = p.add(-.2, .0, .0)
            val b = p.add(.2, .0, .0)
            val entered = checkNotNull(probe.crossed(a, b, v)) { "A real swept crossing failed" }
            check(entered.towardSecond && entered.curve.bePositions.first == course.receiver.bePositions.first)
            check(probe.crossed(a, b, v.reverse()) == null) { "Backward velocity entered a mouth" }
            check(probe.crossed(b, a, v.reverse()) == null) { "Launcher caught its own departing rider" }
            check(probe.crossed(a.add(.0, .0, 2.0), b.add(.0, .0, 2.0), v) == null) { "Miss accepted" }
            val roof = course.receiver.getPosition(.5)
            check(probe.crossed(roof.add(.0, 2.5, .0), roof.add(.3, .0, .0), Vec3(3.0, -30.0, .0)) == null) {
                "Landing went through a solid roof"
            }
            val end = course.lip(course.receiver, false)
            check(probe.crossed(end.add(.1, .0, .0), end.add(-.1, .0, .0), v.reverse())?.towardSecond == false)
        }
    }

    @JvmStatic
    @GameTest(template = "roller_span", batch = "slide_flight")
    fun genuineJumpAndUnassistedMiss(test: GameTestHelper) {
        val course = Course(test)
        course.start {
            val start = course.launch.getPosition(.93)
            fun ride(v: Vec3) = checkNotNull(PhysicsSlideTrajectoryBuilder.build(
                course.access, course.launch, true, .93f, start, v, .6, .52, poseRad = .3, feetOffset = .52))
            val fast = ride(east.scale(32.0)).samples
            val takeoff = fast.indexOfFirst { !it.inTube }
            val landing = fast.indexOfFirst { it.inTube && it.center.x > start.x + 2 }
            check(takeoff in 1 until landing)
            val lip = course.lip(course.receiver, true)
            check(fast[landing].center.x in lip.x..lip.x + .4) {
                "Landing at ${fast[landing].center.x}, rim at ${lip.x}"
            }
            check(fast[landing].center.y < fast[takeoff].center.y) { "Gravity did not act on the flight" }
            check(fast[landing].speed < fast[landing-1].speed + 1) { "Re-entry granted a second launch" }
            val gap = lip.x - course.lip(course.launch, false).x
            val flight = fast[landing].time - fast[takeoff].time
            check(kotlin.math.abs(flight * fast[takeoff].speed - gap) < .75) {
                "Crossed $gap in $flight seconds at ${fast[takeoff].speed}"
            }
            val slow = ride(east.scale(5.0)).samples
            val exit = slow.indexOfFirst { !it.inTube }
            check(exit > 0 && slow.drop(exit).none { it.inTube }) { "A miss snapped back to a rail" }
        }
    }
}
