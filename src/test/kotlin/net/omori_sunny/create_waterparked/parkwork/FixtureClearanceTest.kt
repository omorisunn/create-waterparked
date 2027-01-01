package net.omori_sunny.create_waterparked.parkwork

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkSpec
import kotlin.math.abs

/** Assert both sides of each boundary. Emptying an entire frame would
 * create the same problems as accidentally making the whole frame solid. */
internal object FixtureClearanceTest {
    fun full(spec: WorkSpec, turn: Int, boxes: List<AABB>) {
        fun contact(x: Double, y: Double, z: Double, present: Boolean = false) {
            val u = when (turn) { 0 -> x; 1 -> -z; 2 -> -x; else -> z }
            val v = when (turn) { 0 -> z; 1 -> x; 2 -> -z; else -> -x }
            check(boxes.any { it.contains(.5+u/16,y/16,.5+v/16) } == present) {
                "${spec.id} turn $turn contact $x $y $z should be $present"
            }
        }
        val n = spec.size.span
        when (requireNotNull(spec.kind.fixture)) {
            BRIDGE_SPOUT -> {
                contact(0.0,13.95,1.75*n)
                contact(0.0,13.95,.5,true)
            }
            SWITCH_SPOUT -> {
                val z = -5.75-.54*(n-1)-1.0
                contact(3.5,8.0,z)
                contact(0.0,8.0,z,true)
            }
            PULSE_GEYSER -> {
                contact(7.5*n-.4,5.0,0.0)
                contact(7.5*n-.4,9.5,0.0,true)
            }
            INDEX_SPRINKLER -> {
                contact(1.9*n,15.7,1.9*n)
                contact(0.0,15.7,1.9*n,true)
            }
            RAFT_ARCH -> {
                contact(0.0,8.0,-6*n-.65)
                contact(0.0,4.0,-6*n-.65,true)
            }
            DRENCH_TANK -> {
                contact(0.0,1.5,0.0)
                contact(0.0,3.0,0.0,true)
            }
            ROCKING_TROUGH -> {
                contact(0.0,4.0,3.0*n)
                contact(0.0,4.0,5.0*n,true)
            }
            TIMED_CURTAIN -> {
                contact(0.0,5.25,2.1*n)
                contact(0.0,5.25,0.0,true)
            }
            MOORING_JET -> {
                val width = 7.0+3*(n-1)
                contact(.0,1.0,.0,true)
                contact(width-.5,11.0,2.0,true)
                contact(width-.5,12.1,2.0)
                contact(.0,11.0,3.0,true)
                contact(.0,11.0,1.5-7*n)
                for (jet in spec.jets) {
                    contact(jet.x,jet.y,jet.z+.5,true)
                    contact(jet.x,jet.y,jet.z-.5)
                }
                if (n > 1) contact(.0,13.0,if (n == 2) -5.0 else -8.0,true)
            }
            WATER_CANNON -> {
                val pivot = 2.0-5*(n-1)
                contact(.0,1.0,.0,true)
                contact(.0,6.0,pivot-5,true)
                contact(4.0,9.0,pivot,true)
                contact(.0,11.5,pivot-4)
                contact(6.5,6.0,pivot)
                contact(7.0,4.0,pivot,n > 1)
                if (n > 1) contact(.0,9.5,6.0*n-5.0,true)
            }
            BUBBLE_LIFT -> {
                contact(.0,15.45,.0,true)
                contact(.0,15.6,.0)
                contact(.0,15.95,8.0*n-1,true)
                contact(8.0*n+.05,8.0,.0,n == 2)
                if (n == 2) {
                    contact(23.95,8.0,.0,true)
                    contact(23.95,8.0,2.05)
                    contact(-23.95,10.05,.0)
                    contact(.0,8.0,-23.95,true)
                }
            }
            SWEEPER_JET -> {
                contact(.0,9.5,.0,true)
                contact(6.0*n,2.5,.0,true)
                contact(.0,7.0,-6.0*n)
                contact(.0,10.0*n,6.0*n)
            }
            POLO_GOAL -> {
                contact(.0,3.0,-4.0)
                contact(.0,12.0,-6.75,true)
                contact(8.0*n-1,14.0,-7.5,true)
                contact(8.0*n-1,4.0,-4.0,n > 1)
                contact(8.0*n-2.5,4.0,-4.0)
                contact(.0,4.0,7.75,true)
            }
            WAVE_MAKER -> {
                val edge = 8.0*n
                contact(0.0,13.5,edge-1,true)
                contact(0.0,15.0,edge-1)
                contact(0.0,15.0,-edge+1.5,true)
                contact(0.0,8.0,-edge+.25)
                contact(0.0,8.0,-edge+2.5,true)
                contact(edge-1,8.0,-edge+.25,true)
            }
            WHIRLPOOL_JET -> {
                contact(.0,15.75,.0,true)
                contact(3.0*n,10.5,3.5*n)
                contact(7.9*n,8.0,3.0*n)
                contact(8.0*n-1.5,6.0,2.0-6*n,true)
            }
            LIFT_PLATFORM -> {
                contact(0.0,5.9,0.0,true)
                contact(0.0,6.1,0.0)
                contact(8.0*n-1,3.9,0.0,true)
                contact(8.0*n-1,4.1,0.0)
                contact(0.0,5.0,1-8.0*n,true)
            }
            BALL_SPOUT -> {
                contact(.0,1.0,.0,true)
                contact(5.0,9.0,8.0*n-1.25,true)
                contact(-5.0,9.0,8.0*n-1.25,true)
                contact(.0,15.75,.0)
                contact(8.0*n-1.0,11.0,1.0-8*n)
            }
            DIVING_PLATFORM -> {
                contact(0.0,15.9,0.0,true)
                contact(0.0,11.0,0.0,true)
                contact(8.0*n-2.5,11.0,0.0)
                contact(8.0*n-1.0,15.0,8.0*n-1,true)
                contact(0.0,15.75,1.0-8*n)
            }
            SURF_PAD -> {
                contact(6.5*n,12.0,6.0*n)
                contact(6.5*n,15.0,6.0*n,true)
            }
            SPRAY_RING -> {
                contact(2.0*n,3.0,0.0)
                contact(0.0,3.0,0.0,true)
            }
        }
    }

    fun micro(fixture: WaterFixture) {
        val part = MicroPartDef.entries.single { it.fixture == fixture }
        var volume = 0.0
        for (turn in 0..3) {
            val layout = MicroGrid()
            check(layout.put(13,part.word(MicroFace.entries[turn])))
            val shell = MicroFixtureCollision.union(layout)
            val boxes = shell.toAabbs()
            val fraction = boxes.sumOf { it.xsize*it.ysize*it.zsize }*27
            if (turn == 0) volume = fraction
            // A half-pixel recess is smaller than the 8³ micro collision stamp.
            val occupied = if (fixture == BUBBLE_LIFT) 1.0..1.0 else .08.. .91
            check(fraction in occupied && abs(fraction-volume) < 1e-8) { "$part turn $turn occupied $fraction" }
            check(!Shapes.joinIsNotEmpty(shell,MicroVoxelShapes.boxes[13],BooleanOp.ONLY_FIRST))

            val next = (turn+1)%4
            val added = MicroFixtureCollision.added(13,fixture,turn,next)
            layout[13]!!.word = part.word(MicroFace.entries[next])
            val turned = MicroFixtureCollision.union(layout)
            val actual = Shapes.joinUnoptimized(turned,shell,BooleanOp.ONLY_FIRST)
            check(!Shapes.joinIsNotEmpty(actual,added,BooleanOp.NOT_SAME))

            check(layout.put(26,MicroPartDef.COPPER_PIPE.word(MicroFace.U)))
            val mixed = MicroFixtureCollision.union(layout)
            check(!Shapes.joinIsNotEmpty(MicroVoxelShapes.boxes[26],mixed,BooleanOp.ONLY_FIRST))
            check(!Shapes.joinIsNotEmpty(MicroVoxelShapes.boxes[22],mixed,BooleanOp.AND))
        }
    }
}
