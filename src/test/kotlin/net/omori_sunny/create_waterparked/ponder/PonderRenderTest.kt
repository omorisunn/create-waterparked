package net.omori_sunny.create_waterparked.ponder

import net.omori_sunny.create_waterparked.client.ponder.PonderLayers
import net.omori_sunny.create_waterparked.client.ponder.ponderDepthOrder
import org.joml.Vector3f

object PonderRenderTest {
    @JvmStatic fun main(args: Array<String>) {
        val glass = Any(); val slide = Any(); val fluid = Any(); val ribbon = Any()
        val slidePass = Any()
        val layers = PonderLayers(glass, slide, fluid, slidePass, ribbon)
        val wall = Any(); val support = Any(); val attachment = Any()
        val normal = mutableListOf<Any>(); val late = mutableListOf<Any>()
        // A section interleaves BERs. Switching a shared builder would flush the previous type.
        for (type in listOf(glass, support, slide, attachment, wall, glass, slide)) {
            layers.route(type, normal::add, late::add)
        }
        check(normal == listOf(support, attachment, wall))
        check(late == listOf(slidePass, slidePass, slidePass, slidePass))
        check(layers.route(fluid, { error("Water drawn before the scene") }, { it }) === ribbon)
        check(layers.route(wall, { it }, { error("Solid deferred with water") }) === wall)
        // A wide near water quad and narrow far glass quad have different projected centres.
        // In Ponder, translating the scene right must never turn the near quad into the far quad.
        for (offset in listOf(0f, 500f, 1200f)) {
            val centres = arrayOf(Vector3f(offset + 24f, 50f, -798f), Vector3f(offset, 50f, -800f))
            check(ponderDepthOrder.sort(centres).contentEquals(intArrayOf(1, 0))) { "Wrong depth at x=$offset" }
        }
    }
}
