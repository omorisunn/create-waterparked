package net.omori_sunny.create_waterparked.compat.ragdoll

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import org.joml.Matrix3d
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt

/** Isolated rigid contacts using the six collision boxes published by SPR 0.8.1,
 * expressed relative to its mass centres. Runtime shapes come from the installed mod. */
object RagdollHullTest {
    private val x = Vec3(1.0,.0,.0)
    private val y = Vec3(.0,1.0,.0)
    private val z = Vec3(.0,.0,1.0)
    private val zero = Vec3.ZERO
    private val invTensor = Matrix3d().scaling(30.0)
    private val key = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(),1L,2L)
    private val trough = WaterslideSectorConfig().apply {
        startAngle = 180f
        sectors.add(WaterslideSector(1,SectorMaterial.BLOCK))
        sectors.add(WaterslideSector(2,SectorMaterial.OPEN))
    }
    private val frames = listOf(Frame(.0f,zero,z,x,y,1f),Frame(1f,z.scale(8.0),z,x,y,1f))
    private fun wall(frames: List<Frame> = this.frames, sectors: WaterslideSectorConfig = trough) =
        RagdollWall(FrozenEdge(key,frames,sectors,y.scale(-11.0),true,true),.125)
    private val track = wall()
    private val head = AABB(-.25,-.125,-.25,.25,.125,.25)
    private val torso = AABB(-.1875,-.3125,-.125,.1875,.25,.125)
    private val limb = AABB(-.125,-.3125,-.125,.0,.3125,.125)
    private val hull = RagdollHull()
    private data class Delta(val v: Vec3, val w: Vec3)
    private fun step(box: AABB, p: Vec3, v: Vec3, w: Vec3 = zero, dt: Double = .025,
                     shape: RagdollWall = track, axes: PartPose = PartPose(p,x,y,z)): Delta {
        check(hull.begin(axes,axes.local(v),axes.local(w),dt,5.0,invTensor))
        hull.sweep(shape,box)
        if (!hull.impulse.solve()) return Delta(zero,zero)
        val j = hull.impulse.linear
        val t = hull.impulse.torque
        return Delta(axes.vector(Vec3(j.x,j.y,j.z).scale(5.0)),axes.vector(Vec3(t.x,t.y,t.z).scale(30.0)))
    }

    private fun candidates() {
        // Compare the grouped scan against every face, including the final partial
        // group and faces whose coordinates lie exactly on the search boundary.
        val random = java.util.Random(17057)
        val faces = Array(303) {
            val a = Vec3(random.nextDouble(),random.nextDouble(),random.nextDouble())
            WallTriangle(a,a.add(x.scale(.1)),a.add(y.scale(.2)),z)
        }
        val strip = WallStrip(faces)
        val selected = ArrayList<WallTriangle>()
        for (target in faces) {
            selected.clear()
            strip.nearby(target.c,.1,.13,.0,selected)
            check(selected == faces.filter { it.near(target.c,.1,.13,.0) })
            selected.clear()
            strip.nearby(target.b,.28,.53,.21,selected)
            check(selected == faces.filter { it.near(target.b,.28,.53,.21) })
        }
        val oval = FloatArray(SlideProfile.SAMPLES) {
            (.85 + .15*kotlin.math.cos(4.0*Math.PI*(it+.5)/SlideProfile.SAMPLES)).toFloat()
        }
        val ovalWall = wall(frames.map { it.copy(profile = oval) })
        val at = Vec3(.0,-.405,4.0)
        check(step(head,at,y.scale(-5.0)).v == zero)
        check(step(head,at,y.scale(-5.0),shape=ovalWall).v.y > .0)
    }

    private fun elbow() {
        // On the inner wall the head is only ~1 block in world space from the
        // torso, yet their closest points can be 40 centreline segments apart.
        val closed = WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1,SectorMaterial.BLOCK)) }
        val bend = List(49) {
            val a = it * Math.PI / 96
            val lateral = Vec3(cos(a),.0,-sin(a))
            Frame(it/48f,x.subtract(lateral).scale(8.4),Vec3(sin(a),.0,cos(a)),lateral,y,8f)
        }
        val corner = wall(bend,closed)
        val root = x.scale(7.57)
        val projection = Projection()
        for (i in listOf(0,40)) {
            val b = bend[i]
            val p = b.center.add(b.lateral.scale(7.57))
            check(root.distanceTo(p) < 1.1)
            check(projection.project(corner.edge,p,40-i))
            check(projection.visits > 25 && abs(projection.arc-corner.edge.arc[i]) < .25) {
                "guide missed the inner wall at $i, reached ${projection.arc} after ${projection.visits} segments"
            }
            check(!CompatRules.measuredSpan(abs(projection.arc-corner.edge.arc[40-i]),1.1))
            val pose = PartPose(p,b.lateral,y,b.tangent)
            val hit = step(head,p,b.lateral.scale(6.0),shape=corner,axes=pose)
            check(hit.v.dot(b.lateral) < -.1) { "head missed inner wall at $i: $hit" }
            check(step(head,p,b.lateral.scale(-6.0),shape=corner,axes=pose).v == zero)
        }
        // After the first local minimum the curve returns closer to the
        // torso. Never skip the intervening loop, even on a neighbouring edge.
        val hairpin = wall(List(55) { i ->
            val forward = i < 30
            Frame(i/54f,Vec3(if (forward) .0 else .25,.0,if (forward) i*.25 else (60-i)*.25),
                if (forward) z else z.reverse(),x,y,1f)
        })
        val point = Vec3(.25,.0,4.02)
        check(projection.project(hairpin.edge,point,0,true))
        check(projection.segment == 16 && projection.visits == 18 && abs(projection.arc-4.02)<1e-8)
        check(projection.project(hairpin.edge,point,53,true))
        check(projection.segment == 43 && projection.visits <= 12)
        // Exercise slab and group boundaries using actual triangles, including
        // caps, the exposed lips of a trough and a varying non-circular profile.
        val twist = wall(bend.mapIndexed { i, f ->
            val a = i * .17
            f.copy(center = f.center.add(29_000_000.0,72.0,-28_000_000.0),
                lateral = f.lateral.scale(cos(a)).add(y.scale(sin(a))),
                up = y.scale(cos(a)).subtract(f.lateral.scale(sin(a))),
                profile = FloatArray(SlideProfile.SAMPLES) { j -> (1.2 + .8*sin(j*.23 + i*.11)).toFloat() })
        })
        val selected = ArrayList<WallTriangle>()
        val faces = ArrayList<WallTriangle>()
        for (surface in listOf(corner,twist)) {
            for (i in 0 until surface.edge.frames.lastIndex) {
                faces.clear()
                surface.strip(i).nearby(surface.edge.frames[i].center,20.0,20.0,20.0,faces)
                check(faces.isNotEmpty())
                for (j in faces.indices step 7) {
                    val f = faces[j]
                    for (q in listOf(f.a,f.b,f.c,f.a.add(f.b).add(f.c).scale(1.0/3))) {
                        selected.clear()
                        surface.nearby(q,1e-7,1e-7,1e-7,selected)
                        check(f in selected) { "wall bounds missed strip $i face $j at $q" }
                    }
                }
            }
        }
    }

    private fun individual() {
        // Use the same solver scratch in the same substep. Exactly one part reaches
        // the wall each time. Both the other limbs and the torso keep their velocity.
        val bodies = listOf(torso,head,limb,limb,limb,limb)
        for (hit in bodies.indices) {
            for ((i,box) in bodies.withIndex()) {
                val at = Vec3(.0, if (i == hit) -.9-box.minY+.05 else .0,4.0)
                val result = step(box,at,Vec3(.0,-6.0,5.0))
                if (i != hit) check(result == Delta(zero,zero)) { "contact $hit contaminated $i: $result" }
                else check(result.v.y > 2 && abs(result.v.z) < 1e-8) { "part $i missed: $result" }
            }
        }
        // With equal centres, a descending foot hits while the shorter head stays clear.
        val at = Vec3(.0,-.52,4.0)
        check(step(head,at,y.scale(-5.0)).v == zero)
        check(step(limb,at,y.scale(-5.0)).v.y > .0)
        // Turning an arm horizontal changes both radial extent and point velocity.
        val side = PartPose(at,y,x.scale(-1.0),z)
        check(step(limb,at,y.scale(-5.0),axes = side).v == zero)
        val hand = step(limb,Vec3(.0,-.57,4.0),y.scale(-6.0))
        check(hand.w.z < -.01) { "off-centre hand did not turn $hand" }
        val outward = step(limb,Vec3(.0,-.57,4.0),y.scale(8.0))
        check(outward == Delta(zero,zero)) { "separating contact pulled hand back $outward" }
    }

    private fun rotation() {
        // The centre remains still while the lower corner crosses a wall mid-turn.
        val pivot = Vec3(.0,-.69,4.0)
        check(step(head,pivot,zero) == Delta(zero,zero))
        for (dir in listOf(-1.0,1.0)) {
            val spin = step(head,pivot,zero,z.scale(dir*24))
            check(spin.v.y > .0 && dir*spin.w.z < .0) { "missed spinning head $spin" }
        }
        val rim = step(head,Vec3(.96,.2,4.0),y.scale(-12.0))
        check(rim.v.y > 1.0) { "missed the exposed upper rim $rim" }
        val end = step(torso,Vec3(.0,-.6,7.8),z.scale(18.0))
        check(end.v.z >= -1e-7) { "clung to the end cap $end" }
    }

    /** The part starts moving away. A later motor contact drives it back at
     * the floor. Its original velocity sweep sees no wall at all. */
    private fun poweredTurn() {
        for (dt in listOf(.0125,.025,.05)) for (push in listOf(18.0,30.0)) {
            val p = Vec3(.0,-.60,4.0)
            val v = Vec3(.0,1.0,5.0)
            check(step(head,p,v,dt=dt).v == zero)
            for (obstacles in listOf(track,wall(sectors=WaterslideSectorConfig().apply {
                sectors.add(WaterslideSector(1,SectorMaterial.OPEN))
            }))) {
                val rows = hull.impulse
                check(hull.begin(PartPose(p,x,y,z),v,zero,dt,5.0,invTensor))
                // Dense tessellation on the blade may consume every regular slot.
                for (i in 0 until 8) for (j in 0 until 6) {
                    rows.contact(.0,-1.0,.0,(i-3.5)/16,.125,(j-2.5)/24,push,RagdollHull.SKIN,push)
                }
                check(rows.count == 48)
                hull.sweep(obstacles,head)
                check(rows.solve())
                val vy = v.y + rows.linear.y*5.0
                if (obstacles === track) {
                    val bottom = .125 - (p.y + vy*dt)
                    check(sqrt(.25*.25 + bottom*bottom) < .904) { "motor drove head through floor ($vy)" }
                    check(vy < -1.0 && abs(rows.linear.z) < 1e-8) { "lost free travel or grabbed slide axis" }
                } else check(abs(vy + push) < 1e-5) { "phantom motor stop across opening" }
            }
        }
    }

    private fun sweep() {
        val g = -11.0
        for (steps in listOf(1,2,4)) for (fall in listOf(.0,12.0,30.0)) {
            val dt = .05/steps
            var p = Vec3(.0,if (fall == .0) -.52 else .4,4.0)
            var v = y.scale(-fall)
            repeat(80*steps) {
                v = v.add(.0,g*dt,.0)
                val change = step(head,p,v,dt=dt)
                if (it == 0 && fall == 12.0) check(change.v == zero)
                v = v.add(change.v)
                p = p.add(v.scale(dt))
                val depth = sqrt((.25+abs(p.x))*(.25+abs(p.x)) + (.125-p.y)*(.125-p.y))
                check(depth < .904) { "penetration dt=$dt fall=$fall step=$it at $p, v=$v" }
            }
            check(abs(p.x) < .0001 && abs(p.y+.735) < .01 && v.length() < .01) { "never settled: $p $v" }
        }
        for (dt in listOf(.0,-.01,.051,Double.NaN)) check(!hull.begin(PartPose(zero,x,y,z),zero,zero,dt,5.0,invTensor))
        check(!hull.begin(PartPose(zero,x,y,z),Vec3(Double.NaN,.0,.0),zero,.05,5.0,invTensor))
        val drop = Vec3(.0,-30.55,.0)
        val arrival = step(head,Vec3(.0,.75,4.0),drop,dt=.05)
        check(.75 + (drop.y+arrival.v.y)*.05 > -.74) { "swept landing $arrival" }
        check(step(torso,Vec3(.0,-.6,8.5),drop).v == zero) { "phantom floor beyond mouth" }
        check(step(head,Vec3(.0,.8,4.0),y.scale(20.0)).v == zero) { "sealed open roof" }
        check(step(head,Vec3(.0,-.5,7.9),z.scale(20.0)).v == zero) { "blocked open end" }
        val tube = wall(sectors=WaterslideSectorConfig().apply { sectors.add(WaterslideSector(1,SectorMaterial.BLOCK)) })
        check(step(head,Vec3(.0,.6,4.0),y.scale(18.0),shape=tube).v.y < -1)
        // Both endpoints are clear. The box crosses a narrow section between them.
        val throat = wall(listOf(frames.first(),Frame(.5f,z.scale(.5),z,x,y,.86f),
            Frame(1f,z,z,x,y,1f)))
        val result = step(head,Vec3(.0,-.635,.0),z.scale(20.0),dt=.05,shape=throat)
        check(result.v.y > .0) { "missed throat $result" }
    }

    // Sable can move a part after the velocity sweep. Repeat the same
    // translation-only pass as the post-physics hook on that final pose.
    private fun separation() {
        fun at(y0: Double, z0: Double = 4.0) = PartPose(Vec3(.0,y0,z0),x,y,z)
        fun settle(last: PartPose, current: PartPose, vararg boxes: AABB): PartPose {
            var result = current
            val motion = current.p.distanceTo(last.p)
            repeat(3) {
                hull.beginSeparation(result)
                for (box in boxes) hull.separate(track,last,box,motion)
                val delta = hull.correction()
                if (delta === zero) return result
                check(delta.lengthSqr().isFinite())
                result = PartPose(result.p.add(delta),current.x,current.y,current.z)
            }
            return result
        }
        val before = at(-.51)
        for (end in listOf(-.81,-1.08,-1.20)) {
            val stop = settle(before,at(end),head)
            check(abs(stop.p.x) < 1e-5 && stop.p.y in -.75..-.72 && stop.p.z == 4.0) { stop.p }
            check(settle(stop,stop,head) === stop)
        }
        // The outer wall must push a returning part outwards.
        val outer = settle(at(-1.42),at(-.98),head)
        check(outer.p.y < -1.14 && abs(outer.p.x) < 1e-5)
        val pastEnd = at(-1.21,8.5)
        check(settle(at(-.51,7.6),pastEnd,head) === pastEnd)
        // Leaving over the lip is free. Crossing into the shell first cannot
        // bypass it even when the end pose is completely past the last ring.
        val small = AABB(-.0625,-.0625,-.0625,.0625,.0625,.0625)
        val pastLip = at(-1.2,8.28)
        val clipped = settle(at(-.51,7.25),pastLip,small)
        check(clipped.p.y > -.91 && clipped.p.z == pastLip.p.z) { "skipped last ring ${clipped.p}" }
        check(settle(at(-.51,7.96),pastLip,small) === pastLip)
        val open = at(1.0)
        check(settle(at(.1),open,head) === open)
        // A turn alone brings the corner down. Do not undo the orientation.
        val level = at(-.68)
        check(settle(level,level,head) === level)
        val rolled = PartPose(level.p,y,x.scale(-1.0),z)
        val turned = settle(level,rolled,head)
        check(turned.p.y > rolled.p.y + .02 && turned.x === rolled.x && turned.y === rolled.y)
        // Shapes supplied as adjacent boxes must act as a single rigid part.
        val left = AABB(-.25,-.125,-.25,.0,.125,.25)
        val right = AABB(.0,-.125,-.25,.25,.125,.25)
        val full = settle(before,at(-.89),head)
        for (split in listOf(arrayOf(left,right),arrayOf(right,left))) {
            val combined = settle(before,at(-.89),*split)
            check(combined.p.distanceTo(full.p) < .001) { "split ${combined.p}, full ${full.p}" }
        }
        // Off-centre boxes have their own world extents after rotation.
        val bounds = rolled.bounds(limb)
        check(abs(bounds.minY - (level.p.y-.125)) < 1e-8 && bounds.maxY == level.p.y)
        check(bounds.minX == -.3125 && bounds.maxX == .3125)
    }

    /** Place a single leg against a wall after a joint has changed its velocity.
     * The positional correction must neither stretch the hip nor outlive the step. */
    private fun entry() {
        val skeleton = RagdollSeparation(6,hull)
        fun setup(touched: Int, height: Double) {
            skeleton.reset()
            for ((i,part) in skeleton.parts.withIndex()) {
                val h = if (i == touched) height else -.46
                val p = PartPose(Vec3(.0,h,2.0+i*.65),x,y,z)
                part.boxes.add(when (i) { 0 -> torso; 1 -> head; else -> limb })
                part.start = p
                part.observe(p)
            }
        }
        for (i in skeleton.parts.indices) {
            setup(i,if (i == 1) -.80 else -.66)
            check(skeleton.solve(track,entry = true)) { "entry ignored part $i" }
            val shift = skeleton.parts[i].offset
            check(shift.length() in 0.05..0.25 && shift.y > .0) { shift }
            for (part in skeleton.parts) {
                check(part.offset == shift)
                val pose = part.start!!
                hull.beginSeparation()
                hull.position(pose,shift)
                for (box in part.boxes) hull.separate(track,pose,box,.0)
                check(hull.correction() === zero)
            }
        }
        // A 5/16-block toe or a low shoulder can protrude more than
        // 1/4 block while the part centre remains inside the inlet.
        for (i in listOf(0,4,5)) {
            setup(i,-.86)
            check(skeleton.solve(track,entry = true))
            val delta = skeleton.parts[i].offset
            check(delta.y in .25..CompatRules.RADIUS)
            check(skeleton.parts.all { it.offset == delta })
        }
        // Never relocate an oversized collider or pull an incomplete body.
        setup(0,-.86)
        skeleton.parts.first().boxes.add(AABB(-.1,-.52,-.1,.1,.1,.1))
        check(!skeleton.solve(track,entry = true))
        check(skeleton.parts.all { it.offset === zero })
        setup(1,-.80)
        skeleton.parts.last().end = null
        check(!skeleton.solve(track,entry = true))
        setup(1,.91)
        check(!skeleton.solve(track,entry = true)) // open sector
        setup(-1,.0)
        check(!skeleton.solve(track,entry = true)) // already fits
    }

    private fun solidVoxels() {
        // Rotated leg beside the top corner of the anchor in a radius 2.75 curve.
        val anchor = AABB(32.0,-43.0,24.0,33.0,-42.5,25.0)
        val leg = AABB(-.0625,-.3125,-.125,.0625,.3125,.125)
        val pose = PartPose(Vec3(32.186039,-42.384274,23.764994),
            Vec3(-.231226806,-.901459201,-.365930969),Vec3(.650663523,.136344425,-.747025553),
            Vec3(.723305706,-.410830266,.555020133))
        val lift = Vec3(.000322268,.037457013,.017715858)
        fun safe(delta: Vec3, release: Boolean = true) = RagdollBlockSweep.clear(pose,leg,delta,anchor,release)
        check(safe(lift))
        check(!safe(lift,false))
        check(!safe(lift.reverse()))
        check(!safe(lift.scale(.8))) // still inside
        check(!safe(x.scale(-.75))) // not the shallowest face
        val foot = PartPose(Vec3(.0,.124,.0),x,y,z)
        val shoe = AABB(-.125,-.125,-.125,.125,.125,.125)
        val tile = AABB(-.5,-.02,-.5,.5,.0,.5)
        check(RagdollBlockSweep.clear(foot,shoe,y.scale(.01),tile,true))
        check(!RagdollBlockSweep.clear(foot,shoe,y.scale(-.4),tile,true))
        check(!RagdollBlockSweep.clear(foot,shoe,y.scale(.01),tile.move(.0,.257,.0),true))
        val low = PartPose(Vec3(.0,-.25,.0),x,y,z)
        check(!RagdollBlockSweep.clear(low,shoe,y.scale(.5),tile,true)) // both endpoints clear
        // Both broad-phase boxes touch, but the rotated limb clears the corner.
        val f = sqrt(.5)
        val slant = PartPose(Vec3(.2,.2,.0),Vec3(f,f,.0),Vec3(-f,f,.0),z)
        val corner = AABB(-1.0,-1.0,-1.0,.0,.0,1.0)
        check(slant.bounds(leg).intersects(corner))
        check(RagdollBlockSweep.clear(slant,leg,z.scale(.12),corner,false))
        check(!RagdollBlockSweep.clear(slant,leg,Vec3(-.25,-.25,.0),corner,false))
        // Each projection overlaps at some point, never at the same time.
        val diagonal = PartPose(Vec3(-.2,.52,.0),x,y,z)
        check(RagdollBlockSweep.clear(diagonal,shoe,Vec3(.7,-.7,.0),corner,false))
    }

    private fun connected() {
        val solve = RagdollSeparation(6,hull)
        fun pose(i: Int, h: Double) = PartPose(Vec3(.0,h,3.0+i*.28),x,y,z)
        for (touched in solve.parts.indices) {
            solve.reset()
            for ((i,part) in solve.parts.withIndex()) {
                part.boxes.add(if (i==0) torso else if (i==1) head else limb)
                part.start = pose(i,-.46)
                part.observe(pose(i,if (i==touched) -.81 else -.46))
            }
            check(solve.solve(track))
            val stop = solve.parts[touched].offset
            check(stop.y > .06) { stop }
            for (part in solve.parts) {
                check(part.offset.distanceTo(stop) <= .01201) { "joint separated $stop, ${part.offset}" }
                check(part.offset.lengthSqr().isFinite() && part.offset.length() < .75)
            }
        }
        solve.reset()
        check(!solve.solve(track))
        val waiting = solve.parts.last()
        waiting.boxes.add(head)
        waiting.start = pose(5,-.45)
        waiting.observe(pose(5,Double.NaN))
        check(!solve.solve(track))
        waiting.observe(pose(5,-4.0))
        check(!solve.solve(track))
        check(solve.parts.all { it.offset === Vec3.ZERO })
    }

    /** A tight bend can wedge an arm against the floor with the head under a
     * sloping section. Moving only along the deepest normal alternates between
     * them. The admissible displacement has a component along the trough. */
    private fun opposedContacts() {
        // Align a single flat facet of each wide trough with the test plane.
        fun facet(normal: Vec3, height: Double = .0): RagdollWall {
            val half = Math.PI / 64
            val center = normal.scale(height + 48*cos(half))
            val v = Vec3(normal.x*cos(half)+normal.y*sin(half),
                normal.y*cos(half)-normal.x*sin(half),.0)
            val u = Vec3(v.y,-v.x,.0)
            return wall(listOf(Frame(.0f,center,z,u,v,48.1f),
                Frame(1f,center.add(z.scale(8.0)),z,u,v,48.1f)))
        }
        val slope = Vec3(.5,-sqrt(.75),.0)
        val floor = facet(y)
        val roof = facet(slope)
        val low = facet(y.scale(-1.0),-.41)
        fun at(a: Double, b: Double, c: Double) = PartPose(Vec3(a,b,c),x,y,z)
        val solve = RagdollSeparation(2,hull)
        for (arm in 0..1) {
            solve.reset()
            val hand = solve.parts[arm]
            hand.boxes.add(AABB(-.0625,-.3125,-.125,.0625,.3125,.125))
            hand.start = at(1.95,.38,3.0)
            hand.observe(at(1.70,.06,3.0))
            val top = solve.parts[1-arm]
            top.boxes.add(head)
            top.start = at(1.65,.35,3.5)
            top.observe(at(.974,.27,3.5))
            check(solve.solve(floor,roof))
            val a = hand.offset
            val b = top.offset
            check(a.distanceTo(b) < .01201 && a.length() < .49) { "joint $a $b" }
            check(.06 + a.y >= .3125 - RagdollHull.SKIN) { "arm through floor $a" }
            val reach = .25*slope.x - .125*slope.y
            check(top.end!!.p.add(b).dot(slope) >= reach - RagdollHull.SKIN) { "head through slope $b" }

            // There is no feasible common translation for a part wider than
            // the gap. Parallel faces must never produce an unbounded slide.
            solve.reset()
            hand.start = at(1.0,.21,3.0)
            hand.boxes.add(torso)
            hand.observe(at(1.0,.13,3.0))
            check(solve.solve(floor,low))
            check(hand.offset.length() < .30 && abs(hand.offset.x) < .001)
        }
    }

    /** The last inner strip turns back at the junction. Test both directions
     * against a small part which fits entirely between the two skins. */
    private fun foldedJoin() {
        val box = AABB(-.012,-.012,-.012,.012,.012,.012)
        val tube = WaterslideSectorConfig().apply {
            sectors.add(WaterslideSector(1,SectorMaterial.BLOCK))
        }
        for (direction in listOf(1.0,-1.0)) {
            fun connection(turn: Double): RagdollWall {
                val axis = Vec3(sin(turn),.0,cos(turn))
                val lateral = Vec3(cos(turn),.0,-sin(turn))
                val atEnd = direction > 0
                val flat = Frame(if (atEnd) 1f else 0f,zero,z,x,y,1f)
                val near = Frame(1f-flat.t,z.scale(-direction*.10),axis,lateral,y,1f)
                val path = if (atEnd) listOf(near,flat) else listOf(flat,near)
                return RagdollWall(FrozenEdge(key,path,tube,y.scale(-11.0),false,false),.125)
            }
            val seam = connection(direction*.23)
            val p = Vec3(-.96,.0,-direction*.06)
            val motion = z.scale(direction*4.0)
            val touch = step(box,p,motion,shape=seam)
            check(touch.v.z * direction < -1) { "missed exposed join $touch" }
            check(step(box,p,motion,shape=connection(.0)).v == zero)
            check(step(box,Vec3(.0,.0,p.z),motion,shape=seam).v == zero)
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        candidates()
        elbow()
        individual()
        rotation()
        poweredTurn()
        sweep()
        separation()
        entry()
        solidVoxels()
        RagdollBlockSweepTest.run()
        connected()
        opposedContacts()
        foldedJoin()
        println("RagdollHullTest passed six independent contacts, spin, gravity, open sectors and swept walls")
    }
}
