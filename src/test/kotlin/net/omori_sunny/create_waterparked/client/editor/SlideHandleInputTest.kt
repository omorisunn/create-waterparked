package net.omori_sunny.create_waterparked.client.editor

import dev.ryanhcode.sable.companion.math.Pose3d
import dev.silvergold.simulatedcoasters.client.track.BezierHandleDragManager as Drag
import dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace as Space
import dev.silvergold.simulatedcoasters.track.BezierHandleEditPayload
import dev.silvergold.simulatedcoasters.track.BezierLiftEditPayload
import dev.silvergold.simulatedcoasters.track.BezierOpenEndExtensionEditPayload
import dev.silvergold.simulatedcoasters.track.BezierTiltEditPayload
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.client.editor.HandleUse.Edge
import net.omori_sunny.create_waterparked.game.SlideEditFailure
import net.omori_sunny.create_waterparked.game.flow.api.ClientToolArbiter.*
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract
import net.omori_sunny.create_waterparked.network.SlideEditStamp
import net.omori_sunny.create_waterparked.network.WaterslideHandleEditPayload as Edit

object SlideHandleInputTest {
    @JvmStatic fun main(args: Array<String>) {
        // Both ends of a brand-new cardinal slide must survive a wire round trip.
        for (axis in listOf(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0), Vec3(0.0, 0.0, 1.0))) {
            val reversed = axis.reverse()
            for (value in listOf(reversed.x, reversed.y, reversed.z)) {
                val wire = net.minecraft.nbt.DoubleTag.valueOf(value).asDouble
                check(SlideEditStamp.geometryBits(value.toFloat()) == SlideEditStamp.geometryBits(wire.toFloat()))
            }
        }
        check(SlideEditStamp.geometryBits(-0f) == SlideEditStamp.geometryBits(0f))
        for (v in listOf(Float.MIN_VALUE, -Float.MIN_VALUE, 1f, -1f, Math.nextUp(1f))) {
            check(SlideEditStamp.geometryBits(v) == v.toBits())
        }
        releaseStamp()
        concurrentEdits()
        movingPlotOcclusion()
        inputBetweenTicks()
        for (crossed in listOf("radius", "boundary", "pliers")) {
            val use = HandleUse<String>()
            val released = mutableListOf<String>()
            check(use.begin("lift"))
            for (tick in 1..10) {
                if (tick % 4 == 0) check(!use.begin(crossed))
                val owner = use.owner
                if (use.tick(down = tick < 9, valid = true) == Edge.RELEASE) released += checkNotNull(owner)
            }
            check(released == listOf("lift"))
            check(use.begin(crossed))
            check(use.tick(down = true, valid = false) == Edge.CANCEL)
            check(!use.begin("lift")) // changing tool or losing focus while held is not another press
            check(use.tick(down = false, valid = true) == Edge.IDLE)
            check(use.begin("lift"))
            check(use.tick(down = false, valid = false) == Edge.CANCEL)
            check(use.tick(down = false, valid = true) == Edge.IDLE)
        }

        val session = HandleSession(1, 77, 2, "plot-a", 100)
        for (changed in listOf(null, session.copy(slot = 3), session.copy(stackId = 78), session.copy(epoch = 3),
            session.copy(space = "plot-b"), session.copy(revision = 101))) {
            for (held in listOf(true, false)) {
                val use = HandleUse<String>()
                check(use.begin("lift"))
                check(use.tick(held, session == changed) == Edge.CANCEL)
                if (held) check(!use.begin("radius"))
                check(use.tick(false, true) == Edge.IDLE)
                check(use.begin("tilt"))
                check(use.tick(false, true) == Edge.RELEASE)
            }
        }
        val rejected = HandleUse<String>()
        rejected.rejectPress()
        check(!rejected.begin("radius"))
        check(rejected.tick(false, true) == Edge.IDLE && rejected.begin("lift"))
        val slide = Candidate("slide_handle", Priority.CAPTURED_HANDLE, 2.0, Decision.Drag(1L))
        val attachment = Candidate("attachment_edit", Priority.DEDICATED_TOOL, 1.0, Decision.Claim("enter"))
        check(ToolDepthRules.winner(5.0, listOf(slide, attachment)) == attachment)
        check(ToolDepthRules.winner(5.0, listOf(attachment.copy(depth = 2.0), slide)) == slide)

        val eye = Vec3.ZERO
        val end = Vec3(5.0, 0.0, 0.0)
        fun hit(x: Double, y: Double = 0.0, limit: Double = 5.0) =
            ToolDepthRules.handleDepth(eye, end, Vec3(x, y, 0.0), .35, limit)
        check(hit(8.0) == null && hit(-1.0) == null && hit(Double.NaN) == null)
        check(hit(3.0, .36) == null && hit(3.0, limit = 2.64) == null)
        check(kotlin.math.abs(checkNotNull(hit(3.0, limit = 2.65)) - 2.65) < 1e-8)
        check(hit(.1) == 0.0)
        val layers = HandleObstacles(5.0)
        layers.wall(.7, active = true)
        check(hit(3.0, limit = layers.limit) != null)
        layers.wall(2.0, active = false) // foreign wall behind the active tube still blocks it
        check(hit(3.0, limit = layers.limit) == null)
        layers.wall(.5, active = true)
        check(layers.limit == 2.0)

        val center = Vec3(2.0, 8.0, 4.0)
        for (normal in listOf(Vec3(1.0, 0.0, 0.0), Vec3(.6, .8, 0.0), Vec3(0.0, -1.0, 0.0))) {
            val tip = ToolDepthRules.liftTip(center, normal)
            check(tip.distanceTo(center.add(normal.scale(SlideAnchorLiftContract.HANDLE_OFFSET))) < 1e-8)
            check(tip.subtract(center).cross(normal).lengthSqr() < 1e-10)
        }
        check(!ToolDepthRules.validPreview(false, Vec3.ZERO))
        check(!ToolDepthRules.validPreview(true, Vec3(0.0, Double.NaN, 0.0)))
        check(ToolDepthRules.validPreview(true, center))
        check(!ToolDepthRules.validExtension(Float.NaN))
        check(!ToolDepthRules.validExtension(Float.POSITIVE_INFINITY))
        check(!ToolDepthRules.validExtension(-1f) && ToolDepthRules.validExtension(0f))
    }

    // Coasters and the pliers both send after the arbiter's key-up tick, not before it.
    private fun releaseStamp() {
        val original = SlideEditStamp("plot-A", 17L)
        val use = HandleUse<SlideEditStamp>()
        check(use.begin(original))
        check(use.tick(false, true) == Edge.RELEASE)
        check(use.owner == null)
        check(use.takeRelease() == original) { "key-up discarded the mouse-down stamp before the packet was sent" }
        check(use.takeRelease() == null)
        check(use.begin(original) && use.tick(false, false) == Edge.CANCEL && use.takeRelease() == null)
        check(use.begin(original) && use.tick(false, true) == Edge.RELEASE)
        check(use.tick(false, true) == Edge.IDLE && use.takeRelease() == null)
    }

    private fun concurrentEdits() {
        val host = BlockPos(2, 3, 4)
        val far = BlockPos(9, 3, 4)
        val target = Vec3(1.0, 2.25, -3.0)
        val original = SlideEditStamp("overworld|sub:A", 17L)
        for (kind in Edit.Kind.entries) {
            fun valid(v: Vec3) = Edit(kind, host, v, original, if (kind == Edit.Kind.TANGENT) far else null).validTarget()
            check(valid(Vec3.ZERO) == (kind != Edit.Kind.TANGENT)) { "$kind confused a world point with a tangent offset" }
            check(!valid(Vec3(Double.NaN, 0.0, 0.0)) && !valid(Vec3(0.0, Double.POSITIVE_INFINITY, 0.0)))
            check(valid(target))
        }
        val pairs = listOf(
            SlideHandle.Lift(Drag.LiftHover(host, target)) to BezierLiftEditPayload(host, target),
            SlideHandle.Tilt(Drag.TiltHover(host, target)) to BezierTiltEditPayload(host, target),
            SlideHandle.OpenEnd(Drag.OpenEndpointHover(host, target)) to BezierOpenEndExtensionEditPayload(host, target),
            SlideHandle.Tangent(Drag.HandlePick(host, far, 1, target)) to BezierHandleEditPayload(host, far, 1, target)
        )
        for ((handle, packet) in pairs) {
            check(SlideHandles.forRelease(false, null, null, packet) === packet) // ordinary coaster
            check(SlideHandles.forRelease(true, null, null, packet) == null)
            check(SlideHandles.forRelease(true, handle, original, BezierLiftEditPayload(far, target)) == null)
            for (pliers in listOf(false, true)) {
                val use = HandleUse<SlideEditStamp>()
                check(use.begin(original))
                check(use.tick(false, true) == Edge.RELEASE)
                val request = SlideHandles.forRelease(true, handle, use.takeRelease(), packet) as Edit
                check(SlideHandles.forRelease(true, handle, use.takeRelease(), packet) == null)
                check(handle.isLibrary(pliers) == (!pliers || handle is SlideHandle.OpenEnd))
                val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE)
                try {
                    Edit.STREAM_CODEC.encode(buf, request)
                    val decoded = Edit.STREAM_CODEC.decode(buf)
                    check(!buf.isReadable && decoded.kind == request.kind && decoded.host == host)
                    check(decoded.target == target && decoded.remote == request.remote && decoded.index == request.index)
                    check(Edit.problem(decoded.target, original) == null) // A wins
                    check(Edit.problem(decoded.target, original.copy(revision = 18L)) == SlideEditFailure.STALE) // B still sees v17
                    check(Edit.problem(decoded.target, original.copy(space = "overworld|sub:B")) == SlideEditFailure.SPACE)
                    check(Edit.problem(decoded.target, null) == SlideEditFailure.MISSING)
                    check(Edit.problem(target, original) == SlideEditFailure.STALE) // native vector has no stamp
                } finally {
                    buf.release()
                }
            }
        }
        val tangent = pairs.last().first
        check(tangent.endpoint(host) == far)
        val next = BlockPos(14, 3, 4)
        check(Edit.stampRoots(far, listOf(next, host)) == listOf(far, host, next))
        check(Edit.stampRoots(far, listOf(host, next)) == listOf(far, host, next))
        check(SlideHandles.forRelease(true, tangent, original, BezierHandleEditPayload(host, far, 0, target)) == null)
    }

    private fun movingPlotOcclusion() {
        val eye = Vec3(20.0, 80.0, -8.0)
        val end = eye.add(5.0, 0.0, 0.0)
        val block = eye.add(2.0, 0.0, 0.0)
        val tip = eye.add(3.0, 0.0, 0.0)
        val pose = Pose3d().apply {
            rotationPoint().set(8000000.0, 64.0, -8000000.0)
            position().set(21.0, 80.0, -8.0)
            orientation().rotateY(.57)
            scale().set(1.25)
        }
        val plot = Space.toPlotLocal(pose, block)
        val depth = ToolDepthRules.obstacleDepth(eye, plot, pose)
        check(kotlin.math.abs(depth - 2.0) < 1e-7) { "plot obstruction depth $depth, expected 2 world blocks" }
        check(ToolDepthRules.handleDepth(eye, end, tip, .35, depth) == null)
        check(ToolDepthRules.obstacleDepth(eye, block, null) == 2.0) // main world / entity
        pose.position().add(2.0, 0.0, 0.0)
        val moved = ToolDepthRules.obstacleDepth(eye, plot, pose)
        check(kotlin.math.abs(moved - 4.0) < 1e-7)
        check(ToolDepthRules.handleDepth(eye, end, tip, .35, moved) != null)
    }

    private fun inputBetweenTicks() {
        val use = HandleUse<String>()
        check(use.begin("lift"))
        check(use.tick(true, true) == Edge.HOLD)
        // The physical key came up and went down again between two client ticks.
        use.keyReleased()
        check(use.tick(true, true) == Edge.CANCEL) { "drag survived a second physical press" }
        check(use.tick(false, true) == Edge.IDLE && use.takeRelease() == null)
        // A miss is not a captured action; vanilla must still see continuous use.
        use.missPress()
        repeat(4) { check(use.tick(true, true) == Edge.IDLE && !use.blocked) }
        check(!use.begin("radius")) { "use repeat captured a handle after the initial miss" }
        use.keyReleased()
        check(use.begin("radius"))
        use.keyReleased()
        check(use.tick(false, true) == Edge.RELEASE && use.takeRelease() == "radius")
    }
}
