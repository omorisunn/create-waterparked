package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.RED
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BedPart
import net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock.Companion.FLEX
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock.Flex
import net.omori_sunny.create_waterparked.content.parkwork.DiveAim
import net.omori_sunny.create_waterparked.content.pool.SpringboardFlight

internal fun Story.springboard() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val base = BlockPos(6, 3, 9)
    val tip = base.north()
    val foot = state("brass_springboard")
    val plank = foot.setValue(BED_PART, BedPart.HEAD)
    val rail = state("brass_deck_handrail")
    val stripe = tip.center()
    fun flex(phase: Flex) = world.setBlock(tip, plank.setValue(FLEX, phase), false)

    beat(point(6, 2, 6)) {
        val a = Vec3(5.0, 3.05, 3.0)
        val b = Vec3(8.0, 3.05, 9.0)
        for (corner in listOf(Vec3(a.x, a.y, b.z), Vec3(b.x, b.y, a.z))) {
            line(a, corner, ticks = 72)
            line(b, corner, ticks = 72)
        }
        line(a, a.add(.0, -2.0, .0), ticks = 72)
        line(b, b.add(.0, -2.0, .0), ticks = 72)
    }
    beat(stripe) {
        world.setBlock(base, foot, false)
        flex(Flex.REST)
        show(tip, base)
        waitFor(10)
        for (side in listOf(Direction.WEST, Direction.EAST)) {
            val pos = base.relative(side)
            world.setBlock(pos, rail.setValue(FACING, side), false)
            show(pos)
        }
        focus(stripe, BLUE, 1.05)
    }
    beat(base.center()) {
        val obstacle = tip.north(2).above(2)
        place(obstacle, Blocks.GLASS)
        focus(obstacle.center(), RED, 1.1)
        waitFor(38)
        world.setBlock(obstacle, Blocks.AIR.defaultBlockState(), true)
        line(point(5, 3, 4), point(5, 8, 4))
        focus(stripe, size = 1.05)
    }

    val guest = rider(base.center())
    beat(stripe) {
        move(guest, base.center(), stripe, 20)
        waitFor(20)
        flex(Flex.LOADED)
        focus(stripe, BLUE, 1.05)
    }
    val path = divePath(stripe)
    beat(stripe) {
        chargeJump(guest,stripe,DiveAim.FULL)
        flex(Flex.REBOUND)
        // Half speed makes the spring action visible. The rider follows the same unsteered arc.
        animate(40) { scene, tick ->
            val a = tick / 2
            val point = if (tick % 2 == 0) path[a] else path[a].lerp(path[a + 1], .5)
            scene.resolve(guest)?.ifPresent { it.setPos(point) }
        }
        waitFor(7)
        flex(Flex.SETTLING)
        waitFor(29)
        flex(Flex.REST)
        scene.effects().emitParticles(path.last().add(.0, .3, .0),
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .15, .0)), 2f, 8)
    }
    beat(base.center()) {
        move(guest, path.last(), path.last().add(3.0, .0, .0), 30)
        waitFor(32)
        click(base.center().add(.0, .9, .0), AllItems.WRENCH.get(), sneak = true)
        waitFor(20)
        world.setBlock(tip, Blocks.AIR.defaultBlockState(), false)
        world.setBlock(base, Blocks.AIR.defaultBlockState(), true)
        remove(guest)
    }
}

private fun divePath(start: Vec3) = buildList {
    add(start)
    var velocity = SpringboardFlight.impulse(Direction.NORTH)
    repeat(20) { tick ->
        add(last().add(velocity))
        val drag = if (tick == 0) .6 * .91 else .91
        velocity = Vec3(.0, (velocity.y - .08) * .98, velocity.z * drag)
    }
}
