package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.river.SprintPhase

/** Show two passes in real time. The side lamp stays dark until a crew lands the second shot. */
internal fun Story.riverSprint() {
    val target = BlockPos(6, 3, 1)
    val dial = target.center().relative(Direction.SOUTH, .51)
    val from = Vec3(3.1, 2.82, 4.5)
    val to = Vec3(9.9, 2.82, 4.5)
    val marker = ModBlocks.BRASS_RIVER_SPRINT_TARGET.get().defaultBlockState()
        .setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val jet = BlockPos(1, 2, 4)
    val spindle = jet.north()
    val drive = util.select().fromTo(jet, spindle)
    val lamps = BuiltInRegistries.BLOCK.get(id("brass_tide_lamp")).defaultBlockState()
    val comparator = Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST)
    val blaster = ModItems.BRASS_WATER_BLASTER

    fun update(phase: SprintPhase) {
        world.setBlock(target, marker.setValue(PHASE, phase), false)
        for (n in 0..4)
            world.setBlock(target.above(n + 1), lamps.setValue(POWER, (phase.progress - 3 * n).coerceAtLeast(0)), false)
        world.setBlock(target.east(), comparator.setValue(POWERED, phase != SprintPhase.IDLE), false)
        world.setBlock(target.west(), Blocks.REDSTONE_LAMP.defaultBlockState().setValue(LIT, phase.won), false)
    }

    fun shoot(origin: Vec3) {
        line(origin, dial, BLUE, 9)
        scene.effects().emitParticles(dial, scene.effects().simpleParticleEmitter(
            ParticleTypes.SPLASH, Vec3(.0, .07, .09)), .8f, 6)
    }

    fun pass(raft: Actor, assisted: Boolean) {
        val duration = if (assisted) 68 else 36
        val firstShot = from.add(.0, 1.15, -.25)
        val lastShot = to.add(.0, 1.15, -.25)
        shoot(firstShot)
        update(SprintPhase.TO_RIGHT)
        world.setKineticSpeed(drive, if (assisted) 18f else 32f)
        move(raft, from, to, duration)
        if (assisted) {
            val bank = Vec3(3.0, 4.0, 9.25)
            click(bank, ModItems.WATER_BALLOON)
            waitFor(18)
            shoot(bank)
        }
        waitFor(duration - 5 - if (assisted) 18 else 0)
        update(SprintPhase.HIT_RIGHT)
        focus(dial, GREEN, .55, 14)
        waitFor(5)
        shoot(lastShot)
        update(if (assisted) SprintPhase.SILVER else SprintPhase.GOLD)
        scene.effects().indicateRedstone(target.west())
        waitFor(40)
        update(SprintPhase.IDLE)
        world.setKineticSpeed(drive, 0f)
        remove(raft)
    }

    beat(dial) {
        update(SprintPhase.IDLE)
        show(target.west(), target.east())
        world.setBlock(jet, ModBlocks.BRASS_CURRENT_JET.get().defaultBlockState()
            .setValue(HORIZONTAL_FACING, Direction.EAST), false)
        world.setBlock(spindle, AllBlocks.SHAFT.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z), false)
        line(dial, dial.relative(Direction.SOUTH, 5.0), BLUE, 78)
    }
    lateinit var raft: Actor
    beat(from) {
        raft = boat(from)
        click(from.add(.0, 1.15, .0), blaster)
        for (x in listOf(4.5, 8.5))
            line(Vec3(x, 2.92, 2.0), Vec3(x, 2.92, 7.0), GREEN, 80)
    }
    beat(dial) { pass(raft, assisted = false) }
    beat(from) {
        val family = boat(from, wide = true)
        waitFor(14)
        pass(family, assisted = true)
    }
    beat(target.west().center()) {
        show(target.above(), target.above(5))
        for (result in listOf(SprintPhase.GOLD, SprintPhase.SILVER, SprintPhase.BRONZE)) {
            update(result)
            scene.effects().indicateRedstone(target.west())
            waitFor(40)
            update(SprintPhase.IDLE)
            waitFor(8)
        }
    }
    beat(target.east().center()) {
        for (state in listOf(SprintPhase.TO_RIGHT, SprintPhase.HIT_RIGHT, SprintPhase.IDLE)) {
            update(state)
            waitFor(24)
        }
    }
}
