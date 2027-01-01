package net.omori_sunny.create_waterparked.content.attachment.portal

import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Test
import kotlin.math.abs

class PortalAccessTest {
    private val x = Vec3(1.0,.0,.0)
    private val up = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val from = PortalFrame(Vec3(3.0,5.0,7.0),x,up,z,2.0)
    private val to = PortalFrame(Vec3(-8.0,5.0,1.0),z.reverse(),up,x,2.0)

    @Test fun directionBelongsToTheEntranceEvenIfTheExitWasDiscoveredFirst() {
        for (direction in listOf(-1,1)) for (flip in listOf(false,true)) {
            val mode = checkNotNull(PortalAccess.of(direction,0))
            val tx = PortalTransform(from,to,flip,mode)
            val back = tx.inverse()
            check(back.access == PortalAccess.of(0,direction))
            check(tx.isOneWay && !tx.exitOnly && back.isOneWay && back.exitOnly)
            check(back.inverse().access == mode)
            val delta = z.scale(direction.toDouble())
            val a = from.center.subtract(delta)
            val b = from.center.add(delta)
            check(tx.canEnterFrom(from.depth(a)) && !tx.canEnterFrom(from.depth(b)))
            check(tx.canEnterAlong(delta.dot(z)) && !tx.canEnterAlong(-delta.dot(z)))
            check(tx.crossing(a,b) == .5 && tx.crossing(b,a) == null)
            check(tx.crossing(a,from.center) == 1.0 && tx.crossing(from.center,b) == null)
            check(tx.crossing(a,from.center.subtract(delta.scale(1e-10))) == 1.0)
            check(tx.crossing(b,from.center) == null)
            val c = tx.point(a)
            val d = tx.point(b)
            check(!back.canEnterFrom(to.depth(c)) && !back.canEnterFrom(to.depth(d)))
            check(back.crossing(c,d) == null && back.crossing(d,c) == null)
            check(back.crossingGeometry(d,c) == .5)
            check(abs(tx.vector(delta).dot(x) - tx.sign * direction) < 1e-9)
        }
    }

    @Test fun oldPairsRemainOpenAndConflictingDirectionsNeverAuthorizeTravel() {
        check(PortalAccess.of(0,0) == PortalAccess.BOTH)
        val tx = PortalTransform(from,to)
        check(!tx.isOneWay && !tx.exitOnly)
        for (side in listOf(-1.0,1.0)) {
            val v = z.scale(side)
            check(tx.crossing(from.center.add(v),from.center.subtract(v)) == .5)
            check(tx.inverse().canEnterAlong(side))
            check(PortalAccess.of(1,side.toInt()) == null)
        }
        check(PortalAccess.of(0,2) == null)
    }
}
