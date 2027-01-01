package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.world.phys.Vec3
import org.joml.Matrix3f
import org.joml.Quaternionf
import kotlin.math.abs

class RaftPose private constructor(val right: Vec3, val up: Vec3, val forward: Vec3) {
    fun transform(local: Vec3): Vec3 = right.scale(local.x).add(up.scale(local.y)).add(forward.scale(local.z))

    fun rotation(): Quaternionf = Quaternionf().setFromNormalized(Matrix3f(right.toVector3f(), up.toVector3f(), forward.toVector3f()))

    companion object {
        private val Y = Vec3(0.0, 1.0, 0.0)
        private val Z = Vec3(0.0, 0.0, 1.0)

        // The same fixed headings drive the hull, its seats and the inlet sweep.
        // Share the immutable basis only at an exact quarter turn.
        private val south = horizontal(0f)
        private val west = horizontal(90f)
        private val north = horizontal(180f)
        private val east = horizontal(-90f)

        fun flat(yaw: Float): RaftPose = when (yaw) {
            0f -> south
            -90f, 270f -> east
            90f, -270f -> west
            180f, -180f -> north
            else -> horizontal(yaw)
        }

        private fun horizontal(yaw: Float) = from(Z.yRot(-yaw * 0.017453292f), Y)

        fun from(tangent: Vec3, normal: Vec3, previous: RaftPose? = null): RaftPose {
            val f = tangent.normalize().takeUnless { it.lengthSqr() < 1e-8 } ?: previous?.forward ?: Z
            val x = normal.cross(f).takeUnless { it.lengthSqr() < 1e-8 }
                ?: previous?.up?.cross(f)?.takeUnless { it.lengthSqr() < 1e-8 }
                ?: (if (abs(f.y) > .99) Z else Y).cross(f)
            val right = x.normalize()
            return RaftPose(right, f.cross(right), f)
        }
    }
}
