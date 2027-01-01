package net.omori_sunny.create_waterparked.attachment

import net.omori_sunny.create_waterparked.content.attachment.SlideSweep
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.*
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.CreativeCatalog
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Deliberately runnable without a game bootstrap or mod loader. */
object CrossBladeTest {
    private fun phase() {
        fun near(a: Double, b: Double) = check(abs(Math.IEEEremainder(a - b, 360.0)) < 1e-6) { "angles $a, $b" }
        val moving = BladePhase(1, 0.0, 64f)
        near(moving.at(1, .5), 9.6)
        check(moving.align(512, 64f) === moving)
        val brake = moving.align(2, 0f)
        near(brake.at(100, 1.0), 19.2)
        val reverse = brake.align(100, -64f)
        near(reverse.at(100), brake.at(100))
        near(reverse.at(100, 1.0), 0.0)
        val joinTick = 6_432_109L
        val late = BladePhase(joinTick, reverse.at(joinTick), reverse.rpm)
        for (dt in -3L..20L) for (part in listOf(0.0, .125, .5, .75, 1.0)) {
            near(late.at(joinTick + dt, part), reverse.at(joinTick + dt, part))
        }
        val saved = BladePhase(BladePhase.DETACHED, late.at(joinTick + 3), reverse.rpm)
        val resumed = saved.align(100_000_000L, reverse.rpm)
        near(resumed.at(100_000_000L), late.at(joinTick + 3))
        near(resumed.at(100_000_000L, .5), late.at(joinTick + 3, .5))
        near(BladePhase(0, Double.NaN, Float.NEGATIVE_INFINITY).at(1), 0.0)
    }

    @JvmStatic fun main(args: Array<String>) {
        val april = LocalDate.of(2030, 4, 1)
        for (offset in -1L..1L) for (setting in listOf(false, true)) {
            check(BladeRules.visible(april.plusDays(offset), setting) == (setting || offset == 0L))
        }
        check(BladeRules.damage(0f) == 14f && BladeRules.damage(Float.NaN) == 14f)
        for (sign in listOf(-1f, 1f)) {
            check(BladeRules.damage(sign * 64) == 18f)
            check(BladeRules.damage(sign * 128) == 22f && BladeRules.damage(sign * 512) == 22f)
        }
        phase()
        val blades = listOf(2.5, 3.0, 3.0, 3.5)
        fun hit(a: Double, b: Double): List<Int> = buildList {
            BladeRules.visit(blades, a, b, { it }) { add(it); false }
        }
        check(hit(2.0, 3.0) == listOf(0, 1, 2))
        check(hit(3.0, 3.0).isEmpty() && hit(3.0, 4.0) == listOf(3))
        check(hit(4.0, 3.0) == listOf(3, 2, 1))
        check(hit(3.0 - 1e-6, 3.0 + 1e-6).isEmpty())
        check(hit(2.5, 2.999).isEmpty() && hit(2.5, 2.999999) == listOf(1, 2))
        val limit = BladeBudget()
        val uuid = UUID(1, 2)
        check(limit.reserve(uuid, 1, 4, 1))
        check(!limit.reserve(uuid, 1, 4, 10))
        check(limit.reserve(uuid, 2, 4, 10) && limit.reserve(uuid, 1, 5, 10))
        check(limit.reserve(uuid, 1, 4, 11))
        repeat(3) { check(limit.reserve(uuid, 20L + it, 1, 11)) }
        check(!limit.reserve(uuid, 30, 1, 11))
        repeat(16) { check(limit.candidate(uuid, 12)) }
        check(!limit.candidate(uuid, 12) && limit.candidate(uuid, 13))
        check(limit.overflows == 1L)
        repeat(32) { check(limit.effect()) }
        check(!limit.effect())
        limit.advance(14); check(limit.effect())
        catalog()
        trajectory()
        mesh()
        configLayout()
        println("CrossBladeTest: visibility, creative sections, damage, phase, directional cuts, budgets, multi-edge sweep and UV OK")
    }

    private fun configLayout() {
        check(ModClientConfig.SHOW_CROSS_BLADE_IN_CREATIVE_TAB.path == listOf("showCrossBladeInCreativeTab"))
        check(ModClientConfig.SPEC.values.valueMap()["showCrossBladeInCreativeTab"] === ModClientConfig.SHOW_CROSS_BLADE_IN_CREATIVE_TAB)
        check(ModClientConfig.MICRO_WATER_MODE.path == listOf("micro", "microWaterMode"))
        check(ModConfig.MICRO_SOURCE_MODE.path == listOf("micro", "microSourceMode"))
    }

    private fun catalog() {
        val building = List(4+1+6) { "base$it" } + MicroPartDef.entries.map { it.itemId } + WorkSpec.all.map { it.id }
        val gear = List(5+9) { "gear$it" }
        val ordinary = CreativeCatalog(building,gear)
        val full = CreativeCatalog(building+BladeRules.PATH,gear)
        check(ordinary.ordered.toList() == building + gear)
        check(full.ordered.toList() == building + BladeRules.PATH + gear)
        check(BladeRules.PATH !in ordinary.ordered && full.building.last() == BladeRules.PATH)
        for (nativeSize in 0..18) {
            val native = List(nativeSize) { "coaster$it" }
            val stacks = native + full.ordered.reversed() + listOf("gear1:red", "gear1:blue")
            for (catalog in listOf(full,ordinary)) {
                val sorted = catalog.arrange(stacks,"",BladeRules.PATH) { it.substringBefore(':') }
                check(sorted.take(nativeSize) == native)
                check((BladeRules.PATH in sorted) == (catalog === full))
                check(sorted.drop(nativeSize).filter { it.isNotEmpty() && ':' !in it } == catalog.ordered.toList())
                for (item in listOf("base0","gear0")) {
                    val first = sorted.indexOf(item)
                    check(first >= 9 && first % 9 == 0 && sorted.subList(first-9,first).all { it.isEmpty() })
                }
                check(sorted.filter { it.startsWith("gear1:") } == listOf("gear1:red","gear1:blue"))
            }
        }
    }

    private fun trajectory() {
        val space = FlowSpaceKey.Ponder.fresh()
        fun key(a: Long, b: Long) = SlideEdgeKey(space, a, b)
        val a = key(1, 2); val b = key(3, 2); val c = key(3, 4)
        fun point(time: Double, edge: SlideEdgeKey?, s: Double) = SlideSample(time, Vec3.ZERO, Vec3.ZERO,
            Vec3(1.0,0.0,0.0), Vec3(0.0,1.0,0.0), 1f, 1.0, edge != null, flowEdge = edge, arc = s)
        val path = SlideTrajectory(listOf(point(.0,a,.2), point(.01,b,.8), point(.02,b,.2), point(.03,c,.8),
            point(.04,c,.3), point(.05,null,.0), point(.06,a,.9)), SlideEndReason.STOPPED, false)
        fun crossings(start: Double, end: Double) = buildList {
            SlideSweep.walk(path,start,end) { p,q ->
                val x = p.flowEdge ?: return@walk false
                val y = q.flowEdge ?: return@walk false
                SlideSweep.spans(x,p.arc,1.0,y,q.arc,1.0) { edge, u,v ->
                    BladeRules.visit(listOf(.5),u,v,{ it }) { add(edge); false }
                }
            }
        }
        check(crossings(0.0,.005).isEmpty())
        check(crossings(.005,.03) == listOf(a,b,c))
        check(crossings(0.0,.06) == listOf(a,b,c,c))
        check(crossings(.03,.03).isEmpty() && crossings(.03,.02).isEmpty())
        check(crossings(.04,.06).isEmpty())
        check(crossings(.01,.015) + crossings(.015,.02) == listOf(b))
        for (bad in listOf(key(2,1),c,SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),2,3),SlideEdgeKey(space,1,2,1))) {
            check(!SlideSweep.spans(a,.1,1.0,bad,.9,1.0) { _,_,_ -> error("stale/disconnected edge") })
        }
    }

    private fun mesh() {
        var count = 0
        var peak = 1.0
        var aspect = 1.0
        for (radius in listOf(.125, .8, 1.75, 4.0)) {
            val mesh = CrossBladeMesh(radius, radius + .22)
            for (parts in listOf(mesh.fixed,mesh.rotor)) for (faces in parts.values) for (q in faces) {
                count++
                val p = arrayOf(Vec3(q.x0,q.y0,q.z0),Vec3(q.x1,q.y1,q.z1),Vec3(q.x2,q.y2,q.z2),Vec3(q.x3,q.y3,q.z3))
                if (parts === mesh.rotor) check(p.all { hypot(it.x,it.y) <= radius + 1e-8 })
                val u = doubleArrayOf(q.u0.toDouble(),q.u1.toDouble(),q.u2.toDouble(),q.u3.toDouble())
                val v = doubleArrayOf(q.v0.toDouble(),q.v1.toDouble(),q.v2.toDouble(),q.v3.toDouble())
                for (i in 1..2) {
                    val a = p[i].subtract(p[0]); val b = p[i+1].subtract(p[0])
                    val det = (u[i]-u[0])*(v[i+1]-v[0]) - (u[i+1]-u[0])*(v[i]-v[0])
                    check(det > 0 && a.cross(b).dot(Vec3(q.nx,q.ny,q.nz)) > 0)
                    val x = a.scale(v[i+1]-v[0]).subtract(b.scale(v[i]-v[0])).scale(1/det)
                    val y = b.scale(u[i]-u[0]).subtract(a.scale(u[i+1]-u[0])).scale(1/det)
                    val mean = (x.lengthSqr()+y.lengthSqr())*.5
                    val delta = hypot((x.lengthSqr()-y.lengthSqr())*.5,x.dot(y))
                    val lo = sqrt(mean-delta); val hi = sqrt(mean+delta)
                    check(abs(lo-1)<1e-5 && abs(hi-1)<1e-5) { "$lo..$hi: $q" }
                    peak = maxOf(peak,1/lo); aspect = maxOf(aspect,hi/lo)
                }
            }
        }
        check(count > 0)
        println("dynamic faces=$count triangles=${2*count} maxDens=%.2f maxAR=%.2f flagged=0".format(java.util.Locale.ROOT,peak,aspect))
    }
}
