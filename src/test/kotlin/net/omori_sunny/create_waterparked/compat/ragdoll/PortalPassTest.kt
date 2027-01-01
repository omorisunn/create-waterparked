package net.omori_sunny.create_waterparked.compat.ragdoll

import dev.ryanhcode.sable.companion.math.Pose3d
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.portal.BodyPortalClient
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalFrame
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.physics.PortalPlayback
import net.omori_sunny.create_waterparked.game.physics.SlideEndReason
import net.omori_sunny.create_waterparked.game.physics.SlidePassage
import net.omori_sunny.create_waterparked.game.physics.SlideSample
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.network.SlideBodyPortalPayload
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.random.Random

internal object PortalPassTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private fun frame(p: Vec3, n: Vec3, up: Vec3 = y) =
        PortalFrame(p,up.cross(n).normalize(),up,n,1.5)
    private fun Vec3.near(expected: Vec3) =
        check(distanceTo(expected) < 1e-7) { "Expected $expected, found $this" }

    private fun pose(tx: PortalTransform, origin: Vec3, rotation: Quaterniond) {
        val pose = Pose3d()
        pose.position().set(origin.x,origin.y,origin.z)
        pose.orientation().set(rotation)
        pose.scale().set(1.0,1.2,.75)
        pose.rotationPoint().set(1801024.0,64.0,-1801024.25)
        val pass = SlideBodyPortalPayload(56,tx.from.center,tx.to.center,tx.rotation(),emptyList())
        BodyPortalClient.map(pose,pass)
        val dst = tx.point(origin)
        check(pose.position().distance(dst.x,dst.y,dst.z) < 1e-7)
        val expected = tx.rotation().mul(rotation)
        check(abs(1-abs(expected.dot(pose.orientation()))) < 1e-8)
        check(pose.rotationPoint() == Vector3d(1801024.0,64.0,-1801024.25))
        check(pose.scale() == Vector3d(1.0,1.2,.75))
    }

    private fun playback() {
        val a = frame(Vec3(-19.0,21.0,2.0),x)
        val b = frame(Vec3(44.0,-2.0,-14.0),z)
        val c = frame(b.center.add(z.scale(2.0)),z)
        val d = frame(Vec3(4.0,-8.0,23.0),y,x)
        val ab = PortalTransform(a,b)
        val cd = PortalTransform(c,d)
        fun at(t: Double, frame: PortalFrame, offset: Double = .0, from: PortalFrame? = null) =
            SlideSample(t,frame.center.add(frame.normal.scale(offset)),frame.center,frame.normal,
                frame.up,1.5f,40.0,passage=from?.let { SlidePassage(it.normal,frame.normal) })
        val route = SlideTrajectory(listOf(
            at(.0,a,-1.0),at(.025,a),at(.025,b,from=a),
            at(.075,c),at(.075,d,from=c),at(.125,d,2.0)
        ),SlideEndReason.EXITED,true)
        val camera = checkNotNull(PortalPlayback.of(route))
        for (i in listOf(2,4)) {
            val departure = route.samples[i-1]
            val arrival = route.samples[i]
            check(route.sampleAt(departure.time-1e-8).sample.center.distanceTo(departure.center)<1e-6)
            route.sampleAt(departure.time).sample.center.near(arrival.center)
        }
        val v = Vec3(.3,-.4,.8)
        val up = cd.vector(ab.vector(v))
        camera.direction(v,.0,.075).near(up)
        camera.direction(up,.075,.0).near(v)
        camera.direction(v,.025,.075).near(cd.vector(v))
        camera.direction(v,.025,.025).near(v)
        val lead = camera.eyeCrossing(.024,a.center.add(x.scale(.1)),a.center.subtract(x.scale(.04)))
        checkNotNull(lead).point(a.center).near(b.center)
        val lag = camera.eyeCrossing(.026,b.center.subtract(z.scale(.1)),b.center.add(z.scale(.04)))
        checkNotNull(lag).point(b.center).near(a.center)
        check(camera.eyeCrossing(.026,b.center.add(z),b.center) == null)
        check(camera.eyeCrossing(.024,a.center.add(x).add(y.scale(3.0)),a.center) == null)
    }

    private fun narrowGate() {
        val first = frame(Vec3.ZERO,z)
        val last = PortalFrame(x.scale(10.0),z.reverse(),y,x,.85)
        val arm = AABB(-.125,-.125,-.46,.125,.125,.46)
        for (flip in listOf(false,true)) {
            val tx = PortalTransform(first,last,flip)
            val pivot = x.scale(.55)
            check(tx.contains(pivot))
            check(RagdollPass.fits(tx,PartPose(pivot,x,y,z),arm))
            check(!RagdollPass.fits(tx,PartPose(pivot,z.reverse(),y,x),arm))
            check(!tx.clearsExit(pivot,.4))
            check(tx.inverse().clearsExit(tx.point(pivot),.4))
        }
    }

    fun checkAll() {
        narrowGate()
        val random = Random(241931)
        fun v() = Vec3(random.nextDouble(-1.0,1.0),random.nextDouble(-1.0,1.0),random.nextDouble(-1.0,1.0))
        repeat(384) { i ->
            val from = frame(v().scale(2.7e7),x)
            val to = frame(v().scale(2.7e7),if (i%2 == 0) z else y,x)
            val tx = PortalTransform(from,to,i%3 == 0)
            val oldCarrier = v().scale(7.0)
            val newCarrier = v().scale(7.0)
            val spin = v().scale(2.0)
            fun rotate(v: Vec3, before: Vec3, after: Vec3) = RagdollPass.relative(tx,v,before,after)
            val speed = v().scale(30.0)
            val w = v().scale(16.0)
            val world = rotate(speed.add(oldCarrier),oldCarrier,newCarrier)
            check(abs(world.subtract(newCarrier).length()-speed.length()) < 1e-7)
            rotate(w.add(spin),spin,spin).near(tx.vector(w).add(spin))
            val before = Vector3d(speed.x+oldCarrier.x,speed.y+oldCarrier.y,speed.z+oldCarrier.z)
            val after = Vector3d(world.x,world.y,world.z)
            val prior = Vector3d(before).add(w.x,w.y,w.z)
            val corrected = RagdollPass.impact(tx.rotation(),prior,before,after)
            check(abs(corrected.distance(after)-prior.distance(before))<1e-7)
            check(RagdollPass.impact(tx.rotation(),before,before,after).distance(after)<1e-7)
            val lever = v()
            val oldLimb = from.center.add(lever)
            tx.point(oldLimb).subtract(tx.point(from.center)).near(tx.vector(lever))
            pose(tx,oldLimb,Quaterniond().rotationXYZ(lever.x,lever.y,lever.z))
        }
        playback()
        println("PortalPassTest passed 384 moving-frame cases, joint offsets, pose buffers and chained camera travel")
    }
}
