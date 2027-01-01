package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import net.omori_sunny.create_waterparked.content.parkwork.DiveArc
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.omori_sunny.create_waterparked.content.parkwork.machine

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object TwinDiveGameTests {
    // GameTest structures start one block above the structure block.
    private fun at(x: Int,y: Int,z: Int) = BlockPos(x,y+1,z)

    @JvmStatic
    @GameTest(template = "twin_dive", batch = "twin_dive", timeoutTicks = 245, skyAccess = true)
    fun twinDivesFromPrintedTanks(test: GameTestHelper) {
        val level = test.level
        val plates = listOf(4,10).map { test.absolutePos(at(4,2,it)) }
        val guests = plates.map {
            test.makeMockPlayer(GameType.ADVENTURE).apply {
                abilities.mayBuild = false
                setPos(Vec3.atBottomCenterOf(it.above()))
                setOnGround(true)
            }
        }
        fun forwardBoth(held: Boolean) {
            for (guest in guests) {
                if (held) check(DivingPlatform.input(guest,1,DivingPlatform.Action.ENTER,level.gameTime))
                val action = if (held) DivingPlatform.Action.CHARGE else DivingPlatform.Action.RELEASE
                check(DivingPlatform.input(guest,1,action,level.gameTime))
            }
        }
        fun lamps(lit: Boolean) {
            for (plate in plates) for (pos in listOf(plate.north(),plate.south()))
                check(level.getBlockState(pos).getValue(LIT) == lit) { "Lamp at $pos should be $lit" }
        }
        fun checkLaunch(ticks: Int) {
            val arc = DiveArc.charged(1,DiveAim.marker(ticks.toDouble()))
            for (guest in guests)
                check(guest.deltaMovement == Vec3(arc.forward,arc.lift,0.0)) { "Charge $ticks did not launch a guest" }
            lamps(true)
        }

        test.runAfterDelay(14) {
            var solids = 0
            var sources = 0
            for (p in BlockPos.betweenClosed(at(0,0,0),at(13,8,14))) {
                val pos = test.absolutePos(p)
                val state = level.getBlockState(pos)
                if (state.isAir) continue
                if (state.`is`(Blocks.WATER)) {
                    check(state.fluidState.isSource) { "Leak at $p" }
                    sources++
                } else {
                    solids += FixtureSupply.cost(level,pos)
                }
            }
            check(solids == 524 && sources == 72) { "Printed $solids items and $sources sources" }
            lamps(false)
            for (p in plates) {
                val tap = p.below().west()
                FixtureSupply.fill(test,tap,tap.west(2))
            }
        }
        for (tick in 15L..119L) test.runAfterDelay(tick) {
            for (p in plates) {
                val tank = p.below()
                val circuit = FixtureSupply.incoming(level,tank,Direction.WEST)
                val stored = FixtureSupply.stored(level,tank)+checkNotNull(level.machine(p)).cycle.water
                check(stored+circuit == 1000 && (tick < 119 || circuit == 0)) { "$tank at $tick: $stored + $circuit" }
            }
        }
        val prime = 100L
        test.runAfterDelay(prime+28) {
            for (plate in plates) check(level.machine(plate)?.analog == 15)
            forwardBoth(true)
        }
        test.runAfterDelay(prime+61) { forwardBoth(false) }
        test.runAfterDelay(prime+65) { checkLaunch(33) }
        test.runAfterDelay(prime+87) {
            lamps(false)
            for (plate in plates) check(level.machine(plate)?.analog == 15)
            guests.forEach { it.deltaMovement = Vec3.ZERO }
            forwardBoth(true)
        }
        test.runAfterDelay(prime+100) { forwardBoth(false) }
        test.runAfterDelay(prime+104) { checkLaunch(13) }
        test.runAfterDelay(prime+121) {
            lamps(false)
            for (plate in plates) check(level.machine(plate)?.analog == 0)
            test.succeed()
        }
    }
}
