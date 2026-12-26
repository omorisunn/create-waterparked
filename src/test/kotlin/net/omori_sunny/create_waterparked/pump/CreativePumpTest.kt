package net.omori_sunny.create_waterparked.pump

import net.minecraft.core.Direction
import net.minecraft.core.Direction.*
import net.omori_sunny.create_waterparked.content.micro.MicroCell
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.micro.MicroPlacement
import net.omori_sunny.create_waterparked.content.pump.CreativePumpOrientation
import net.omori_sunny.create_waterparked.content.pump.CreativePumpOrientation.Probe
import net.omori_sunny.create_waterparked.game.fluids.CreativePumpTransfer

object CreativePumpTest {
    private fun placement() {
        for (face in Direction.entries) for (look in Direction.entries) {
            check(CreativePumpOrientation.placementFacing(face,look,true) == face.opposite)
            check(CreativePumpOrientation.placementFacing(face,look,false) == look.opposite)
        }
    }

    private fun microOutlets() {
        val spillway = MicroCell(FLUME_SPILLWAY.word(MicroFace.N))
        for (face in MicroFace.entries) {
            fun outlet(word: Int) = MicroPlacement.pumpOutlet(face,MicroCell(word))
            check(outlet(COPPER_PIPE.word(face)) == face.back)
            check(outlet(COPPER_PIPE.word(face) or (face.bit shl 11)) == null)
            check(outlet(CREATIVE_PUMP.word(face)) == null)
            val port = FLUID_PORT.word(face.back)
            check(outlet(port) == null)
            check(outlet(port or MicroPartDef.MODE) == face.back)
            check(MicroPlacement.pumpOutlet(face,spillway) == if (face == spillway.face) null else face.back)
        }
    }

    private fun wrench() {
        // Independent clockwise cycles for both signs of each targeted axis.
        val cycles = mapOf(
            Direction.Axis.X to listOf(UP,NORTH,DOWN,SOUTH),
            Direction.Axis.Y to listOf(NORTH,EAST,SOUTH,WEST),
            Direction.Axis.Z to listOf(UP,EAST,DOWN,WEST)
        )
        for (face in Direction.entries) for (start in Direction.entries) {
            val cycle = cycles.getValue(face.axis)
            val index = cycle.indexOf(start)
            var facing = start
            for (click in 1..4) {
                facing = CreativePumpOrientation.wrenchRotate(facing,face)
                val expected = if (start.axis == face.axis) start else cycle[(index+click)%4]
                check(facing == expected) { "Wrench $face from $start after $click clicks: $facing instead of $expected" }
            }
            check(facing == start)
        }
    }

    private fun receivers() {
        fun tank(fill: Int, valid: Probe?) = CreativePumpOrientation.acceptsFluid(1,{ 1000 },{ fill }) { _,probe -> probe == valid }
        check(tank(1,null)) // Empty tank accepting simulated insertion.
        check(tank(0,Probe.WATER)) // Full but refillable.
        check(tank(0,Probe.LAVA))
        check(tank(0,Probe.STORED)) // Only the stored custom fluid is valid.
        check(!tank(0,null)) // Drain-only, even with positive capacity.
        check(!CreativePumpOrientation.acceptsFluid(0,{ error("no tanks") },{ 1 }) { _,_ -> true })
        check(!CreativePumpOrientation.acceptsFluid(1,{ 0 },{ error("no capacity") }) { _,_ -> true })
        var simulations = 0
        check(CreativePumpOrientation.acceptsFluid(3,{ if (it == 0) 0 else 1000 },{ simulations++; 0 }) { tank,probe ->
            check(tank != 0)
            tank == 2 && probe == Probe.STORED
        })
        check(simulations == 1)
    }

    @JvmStatic fun main(args: Array<String>) {
        var calls = 0
        check(CreativePumpTransfer.push(1000,{ true }) { q,execute ->
            calls++; if (execute) { check(q == 76); 21 } else 76
        } == 21 && calls == 2)
        check(CreativePumpTransfer.push(50,{ true }) { _,_ -> 900 } == 50)
        check(CreativePumpTransfer.push(50,{ true }) { _,exec -> check(!exec); -1 } == 0)
        var valid = true
        check(CreativePumpTransfer.push(50,{ valid }) { _,exec -> check(!exec); valid = false; 5 } == 0)
        check(CreativePumpTransfer.push(-1,{ true }) { _,_ -> error("invalid transfer") } == 0)
        check(CreativePumpTransfer.pressure(true) == 2000f && CreativePumpTransfer.pressure(false) == 50f)
        for (branches in 1..5) {
            val p = CreativePumpTransfer.pressure(true)
            val split = CreativePumpTransfer.branch(p,branches)
            check(kotlin.math.abs(split*branches-p) < .001f)
        }
        check(CreativePumpTransfer.branch(100f,0) == 0f)
        check(CreativePumpTransfer.branch(Float.NaN,2) == 0f)
        placement()
        microOutlets()
        wrench()
        receivers()
        println("PASS: pump pressures, split conservation, direct simulation and target invalidation")
        println("PASS: pump placement, wrench cycles and receiving tanks")
    }
}
