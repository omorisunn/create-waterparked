package net.omori_sunny.create_waterparked.client.renderer

import com.google.gson.JsonParser
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.world.item.ItemDisplayContext
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import org.joml.Quaternionf
import org.joml.Vector3f

/** A hull must keep its world dimensions and its contact point when a rider boards. */
object TransportedBoatPoseTest {
    @JvmStatic fun main(args: Array<String>) {
        for (width in 2 downTo 1) {
            val path = "/assets/create_waterparked/models/item/inflatable_boat_${width}x2.json"
            val model = checkNotNull(javaClass.getResourceAsStream(path)).reader().use {
                JsonParser.parseReader(it).asJsonObject
            }
            val parts = model.getAsJsonArray("elements")
            fun min(axis: Int) = parts.minOf { it.asJsonObject.getAsJsonArray("from")[axis].asFloat } / 16f
            fun max(axis: Int) = parts.maxOf { it.asJsonObject.getAsJsonArray("to")[axis].asFloat } / 16f
            val low = Vector3f(min(0), min(1), min(2))
            val high = Vector3f(max(0), max(1), max(2))

            // Origin, package lift and actual surface, in model pixels: rollers and Create belts.
            for ((origin, lift, surface) in listOf(Triple(7, 2, 3), Triple(7, 2, -5), Triple(15, 4, 13))) {
                for (turn in 0..3) {
                    val yaw = Quaternionf().rotationY((turn * Math.PI / 2).toFloat())
                    val poses = PoseStack()
                    poses.translate(0f, origin / 16f, 0f)
                    val roll = Quaternionf()
                    if (origin == 7) {
                        val face = if (surface < 0) RollerDeckFace.LOWER else RollerDeckFace.UPPER
                        poses.translate(0.0,TransportedBoatPose.rollerOffset(face,origin / 16.0),0.0)
                        if (turn % 2 == 0) roll.rotationZ(Math.toRadians(face.flip.toDouble()).toFloat())
                        else roll.rotationX(Math.toRadians(face.flip.toDouble()).toFloat())
                        poses.mulPose(roll)
                    }
                    poses.mulPose(yaw)
                    poses.translate(0f, lift / 16f, 0f)
                    poses.scale(1.5f, 1.5f, 1.5f)
                    val context = TransportedBoatPose.applyToPackage(poses)
                    val matrix = poses.last().pose()
                    fun verify(point: Vector3f, x: Float, y: Float, z: Float) {
                        val expected = roll.transform(yaw.transform(Vector3f(x, y, z))).add(0f,surface/16f,0f)
                        val actual = matrix.transformPosition(Vector3f(point))
                        check(actual.distance(expected) < 1e-5f) {
                            "${width}x2 surface=$surface/16 turn=$turn: $actual != $expected"
                        }
                    }
                    verify(low, -width / 2f, 0f, -1f)
                    verify(high, width / 2f, 3 / 16f, 1f)
                    check(context == ItemDisplayContext.NONE)
                }
            }
        }
        println("TransportedBoatPoseTest: both hulls, upper/lower rollers, Create belts and all four headings passed")
    }
}
