package net.omori_sunny.create_waterparked.client.editor

import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SlideRadiusDragTest {
    private val up = Vec3(0.0, 1.0, 0.0)
    private val outward = Vec3(0.0, 0.0, -1.0)
    private val center = Vec3(16.5, -37.345, 24.5)
    private val eye = Vec3(13.5, -37.38, 24.5)
    private val tip = center.add(outward)

    @Test fun faceOnTracksTheTipAtAnyDistance() {
        val drag = SlideRadiusDrag(1f,tip,outward,eye,tip.subtract(eye),up)
        for (distance in listOf(1.0, 3.0, 6.0, 17.5)) {
            val origin = center.add(-distance,.4,1.2)
            for (radius in listOf(.4, .7, 1.0, 1.5, 4.25, 9.0)) {
                val view = center.add(outward.scale(radius)).subtract(origin)
                assertEquals(radius.toFloat(),drag.radius(origin,view,true))
            }
        }
    }

    @Test fun pressingOffCentrePreservesAFinePliersRadius() {
        val radius = 1.367f
        val end = center.add(outward.scale(radius.toDouble()))
        for (offset in listOf(Vec3(.0,.12,-.09),Vec3(.0,-.15,.08))) {
            val ray = end.add(offset).subtract(eye)
            val grip = SlideRadiusDrag(radius,end,outward,eye,ray,up)
            assertEquals(radius,grip.radius(eye,ray,true))
            assertEquals(radius,grip.radius(eye,ray,false))
        }
        // Move the grip on the actual radial line by a known distance.
        val view = end.add(outward.scale(.09)).subtract(eye)
        val drag = SlideRadiusDrag(radius,end,outward,eye,view,up)
        assertEquals(radius+.05f,drag.radius(eye,view.add(outward.scale(.04)),true),1e-6f)
        assertEquals(radius-.04f,drag.radius(eye,view.add(outward.scale(-.04)),false),1e-6f)
    }

    @Test fun sideOnDragCanGrowAndShrink() {
        for (sign in listOf(-1.0, 1.0)) {
            val origin = tip.add(outward.scale(sign*3))
            val view = tip.subtract(origin)
            val drag = SlideRadiusDrag(1f,tip,outward,origin,view,up)
            assertEquals(1f,drag.radius(origin,view,true))
            assertEquals(1.5f,drag.radius(origin,view.add(.0,.5,.0),true))
            assertEquals(.5f,drag.radius(origin,view.add(.0,-.5,.0),true))
        }
    }

    @Test fun invalidDirectionsCannotCommitAndLaterValidSamplesRecover() {
        val drag = SlideRadiusDrag(1f,tip,outward,eye,tip.subtract(eye),up)
        for (view in listOf(Vec3.ZERO, outward, eye.subtract(tip), Vec3(Double.NaN,.0,.0))) {
            assertTrue(drag.radius(eye,view,true).isNaN())
        }
        assertEquals(1f,drag.radius(eye,tip.subtract(eye),true))
    }
}
