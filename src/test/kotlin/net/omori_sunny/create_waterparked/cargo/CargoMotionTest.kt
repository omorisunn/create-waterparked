package net.omori_sunny.create_waterparked.cargo

import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.cargo.CargoMotion
import net.omori_sunny.create_waterparked.client.cargo.CargoPlayback
import net.omori_sunny.create_waterparked.game.cargo.CargoProjection
import net.omori_sunny.create_waterparked.game.flow.api.SlideFlowReadView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object CargoMotionTest {
    private val up = Vec3(0.0, 1.0, 0.0)

    fun run() {
        straight()
        packets()
        fallback()
        noMeshPlayback()
        held()
        println("PASS: slide cargo interpolation, missing geometry, irregular keyframes, bends and exact holds")
    }

    private fun straight() {
        for (v in listOf(-2.4, -.2, .2, 2.4)) {
            val step = Vec3(v, 0.0, 0.0)
            val motion = CargoMotion(359, Vec3.ZERO)
            for (tick in 1..100) {
                val oldYaw = motion.yaw(1.0)
                motion.advance(step.scale(tick.toDouble()), step, up)
                check(abs(cos(motion.yaw(0.0)) - cos(oldYaw)) < 1e-5)
                check(abs(sin(motion.yaw(0.0)) - sin(oldYaw)) < 1e-5)
                check(abs(motion.yaw(1.0) - motion.yaw(0.0)) <= .14001)
                for (frame in 0..6) {
                    val partial = frame / 6.0
                    val position = motion.position(partial)
                    check(abs(position.x - v * (tick - 1 + partial)) < 1e-9)
                    check(position == motion.position(partial))
                    check(motion.normal(partial) == up)
                }
            }
        }
    }

    private fun packets() {
        // A ten-tick heartbeat alternately arrives a tick early/late. Sampling
        // a new edge with a new local origin must not change visual identity.
        for (v in listOf(-2.4, -1.0, 1.0, 2.4)) {
            val step = Vec3(v, 0.0, 0.0)
            val motion = CargoMotion(77, Vec3.ZERO)
            var end = Vec3.ZERO
            for (tick in 1..100) {
                val phase = if ((tick / 10) % 2 == 0) 1 else -1
                val normal = if (tick < 50) up else Vec3(0.0, .8, .6)
                motion.advance(step.scale((tick + phase).toDouble()), step, normal)
                check(motion.position(0.0) == end)
                val next = motion.position(1.0)
                check((next.x - end.x) / v in .599..1.401)
                check(abs(motion.normal(.5).length() - 1.0) < 1e-9)
                end = next
            }
        }
    }

    private fun fallback() {
        val origin = Vec3(40.0, 7.0, 2.0)
        val step = Vec3(.5, -.125, 0.0)
        val first = CargoProjection(8, origin, true, null)
        check(first.step == null && first.diverges(9, origin.add(step)))
        val next = CargoProjection(9, origin.add(step), true, first)
        check(next.step == step)
        for (i in 0..10) {
            val actual = origin.add(step.scale(i + 1.0))
            check(!next.diverges(9L + i, actual))
            check(next.at(i) == actual)
        }
        check(next.at(40) == next.at(10))
        check(next.diverges(12, next.at(3).add(0.0, 0.0, .3)))
        check(CargoProjection(10, origin, false, next).step == null)
        check(CargoProjection(20, origin, true, next).step == null)
        check(CargoProjection(10, Vec3.ZERO, true, next).step == null)
    }

    private fun noMeshPlayback() {
        val missing = SlideFlowReadView { null }
        val first = CargoProjection(0, Vec3.ZERO, true, null)
        val playback = CargoPlayback(2, first, 0.0, 12.0)
        playback.tick(null, missing)
        for (i in 1..40) {
            val current = Vec3(i * .6, 0.0, 0.0)
            val previous = playback.projection
            // Change local origin and travel sign at the seam. The world-space
            // item must keep moving forward, including through packet changes.
            if (i % 10 == 0 || previous.diverges(i.toLong(), current)) {
                val sampled = playback.motion.position(.5)
                val point = CargoProjection(i.toLong(), current, true, previous)
                if (i < 20) playback.receive(point, i * .6, 12.0)
                else playback.receive(point, (40 - i) * .6, -12.0)
                check(playback.motion.position(.5) == sampled)
            }
            playback.tick(null, missing)
            for (frame in 0..3) {
                val position = playback.motion.position(frame / 3.0)
                check(abs(position.x - ((i - 1) * .6 + frame * .2)) < 1e-8)
            }
        }
        check(playback.arc == 0.0)
        // Projection is capped at the ten-tick heartbeat and a stale mirror
        // cannot continue to coast across the world.
        repeat(11) { playback.tick(null, missing) }
        val here = playback.motion.position(1.0)
        repeat(18) { playback.tick(null, missing) }
        check(!playback.expired && playback.motion.position(1.0) == here)
        playback.tick(null, missing)
        check(playback.expired)
    }

    private fun held() {
        val motion = CargoMotion(42, Vec3.ZERO)
        val target = Vec3(-1.0, 0.0, 0.0)
        val yaw = motion.yaw(0.0)
        repeat(5) {
            motion.advance(target, Vec3.ZERO, null)
            check(motion.yaw(1.0) == yaw)
            check(motion.position(1.0).x in -1.0..0.0)
        }
        check(motion.position(.5) == target)
        val moved = Vec3(100.0, 20.0, 5.0)
        motion.advance(moved, Vec3.ZERO, null)
        check(motion.position(.25) == moved)
    }
}
