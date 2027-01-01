package net.omori_sunny.create_waterparked.client.editor

import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSupportPart
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.Candidate
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.Decision
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.Priority
import net.omori_sunny.create_waterparked.game.flow.solver.SupportFace
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SlideHandleReachTest {
    private val eye = Vec3.ZERO
    private val end = Vec3(4.5, .0, .0)
    private val handleEnd = ToolDepthRules.handleEnd(eye, end)
    private fun hit(x: Double, y: Double = .0) =
        ToolDepthRules.handleDepth(eye, handleEnd, Vec3(x, y, .0), .35, Double.POSITIVE_INFINITY)

    @Test fun remoteRadiusButtonDoesNotExtendOrdinaryReach() {
        val tip = Vec3(12.0, .0, .0)
        assertNull(ToolDepthRules.handleDepth(eye, end, tip, .35, end.x))
        val depth = checkNotNull(hit(tip.x))
        assertEquals(11.65, depth, 1e-9)
        assertEquals(depth, ToolDepthRules.traceEnd(eye, end, depth).x, 1e-9)
        assertEquals(end.x + BezierHandleDragManager.HANDLE_EXTRA_REACH_BLOCKS, handleEnd.x, 1e-9)
        assertNull(hit(handleEnd.x + .36))
        assertNull(hit(-2.0))
        assertSame(end, ToolDepthRules.traceEnd(eye, end, hit(10.0, .36)))
        assertSame(end, ToolDepthRules.traceEnd(eye, end, hit(2.5)))
    }

    @Test fun distantEntitiesAndBlocksStillOcclude() {
        val depth = checkNotNull(hit(12.0))
        val scan = ToolDepthRules.traceEnd(eye, end, depth)
        val box = AABB(7.0, -.3, -.2, 7.5, .3, .2)
        assertTrue(box.clip(eye, end).isEmpty)
        val point = box.clip(eye, scan).orElseThrow()
        val obstacles = HandleObstacles(eye.distanceTo(scan))
        obstacles.solid(ToolDepthRules.obstacleDepth(eye, point, null))
        assertFalse(obstacles.visible(depth))
        assertTrue(obstacles.visible(checkNotNull(hit(6.0))))
    }

    @Test fun onlyTheEditedTubeIsTransparentToItsHandles() {
        val depth = checkNotNull(hit(18.0))
        val scan = ToolDepthRules.traceEnd(eye, end, depth)
        val obstacles = HandleObstacles(eye.distanceTo(scan))
        obstacles.wall(3.0, active = true)
        assertTrue(obstacles.visible(depth))
        obstacles.wall(8.0, active = false)
        obstacles.wall(10.0, active = true)
        assertFalse(obstacles.visible(depth))

        val support = SupportFace(WaterslideSupportPart.BEAM,
            Vec3(9.0, -1.0, -1.0), Vec3(9.0, 1.0, -1.0),
            Vec3(9.0, 1.0, 1.0), Vec3(9.0, -1.0, 1.0))
        val distance = checkNotNull(support.hit(eye, scan)).fraction * eye.distanceTo(scan)
        assertEquals(9.0, distance, 1e-9)
        val beam = HandleObstacles(eye.distanceTo(scan))
        beam.solid(distance)
        assertFalse(beam.visible(depth))
    }

    @Test fun diagonalPickKeepsWorldDepthAndNearbyActionsWin() {
        val origin = Vec3(8_000_000.0, 70.0, -8_000_000.0)
        val axis = Vec3(2.0, -1.0, 3.0).normalize()
        val shortEnd = origin.add(axis.scale(5.0))
        val tip = origin.add(axis.scale(9.0))
        val fullEnd = ToolDepthRules.handleEnd(origin, shortEnd)
        val depth = checkNotNull(ToolDepthRules.handleDepth(origin, fullEnd, tip, .35, Double.POSITIVE_INFINITY))
        val distance = origin.distanceTo(ToolDepthRules.traceEnd(origin, shortEnd, depth))
        assertEquals(8.65, distance, 1e-7)
        val button = Candidate("slide_handle", Priority.CAPTURED_HANDLE, depth, Decision.Drag(1L))
        val near = Candidate("attachment_edit", Priority.DEDICATED_TOOL, 3.0, Decision.Claim("enter"))
        assertNull(ToolDepthRules.winner(5.0, listOf(button)))
        assertEquals(button, ToolDepthRules.winner(distance, listOf(button)))
        assertEquals(near, ToolDepthRules.winner(distance, listOf(button, near)))
    }
}
