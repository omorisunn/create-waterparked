package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlock.Companion.TRAY
import net.omori_sunny.create_waterparked.content.food.ShaverTray

internal fun Story.iceShaver() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val machine = BlockPos(2, 3, 2)
    val shaft = machine.east()
    val drive = util.select().fromTo(machine, shaft)
    val tray = machine.center().add(.0, -.18, .45)
    val intake = machine.above()
    val outlet = machine.below()
    val meter = machine.west()
    val brake = machine.north()
    val counter = state("cyan_pool_tiles")
    val body = state("brass_ice_shaver").setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val pipe = Blocks.HOPPER.defaultBlockState()
    val readout = Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST)
    fun fill(content: ShaverTray, power: Boolean = false) {
        world.setBlock(machine, body.setValue(TRAY, content).setValue(POWERED, power), false)
    }
    fun shave(result: ShaverTray) {
        world.setKineticSpeed(drive, 64f)
        scene.effects().emitParticles(tray,
            scene.effects().simpleParticleEmitter(ParticleTypes.SNOWFLAKE, Vec3(.0, .018, .0)), .32f, 72)
        waitFor(75)
        fill(result)
    }

    beat(machine.center()) {
        world.setBlock(outlet, counter, false)
        show(outlet)
        fill(ShaverTray.EMPTY)
        show(machine)
        waitFor(12)
        world.setBlock(shaft, AllBlocks.SHAFT.get().defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), false)
        show(shaft)
        line(shaft.center(), meter.center())
    }
    beat(intake.center()) {
        for (ingredient in listOf(Items.SNOWBALL, Items.PAPER, Items.SWEET_BERRIES)) {
            click(intake.center(), ingredient)
            val start = intake.above().center()
            val piece = stack(start, ingredient)
            move(piece, start, machine.center(), 24)
            remove(piece, 25)
            waitFor(31)
        }
        fill(ShaverTray.LOADED)
    }
    beat(tray) {
        shave(ShaverTray.BERRY)
        click(tray.add(.0, .8, .0))
        waitFor(16)
        val serving = stack(tray, item("berry_snow_cone"))
        move(serving, tray, tray.add(.0, .65, 1.2), 22)
        fill(ShaverTray.EMPTY)
        remove(serving, 66)
    }
    beat(outlet.center()) {
        val display = listOf("berry", "glow", "melon").mapIndexed { i, flavour ->
            stack(intake.center().add((i - 1) * 1.45, .0, .25), item(flavour + "_snow_cone"))
        }
        waitFor(90)
        for (serving in display) remove(serving)
    }
    beat(intake.center()) {
        world.setBlock(intake, pipe, false)
        show(intake)
        waitFor(12)
        line(intake.above().center(), machine.center())
        for ((i, ingredient) in listOf(Items.SNOWBALL, Items.PAPER, Items.MELON_SLICE).withIndex()) {
            val start = intake.above().center().add((i - 1) * .8, .0, .0)
            val actor = stack(start, ingredient)
            move(actor, start, intake.center(), 20)
            remove(actor, 21)
        }
        waitFor(23)
        fill(ShaverTray.LOADED)
        shave(ShaverTray.MELON)
        focus(tray)
    }
    beat(meter.center()) {
        world.setBlock(meter.below(), counter, false)
        show(meter.below())
        world.setBlock(meter, readout.setValue(POWERED, true), false)
        show(meter)
        scene.effects().indicateRedstone(meter)
        waitFor(25)
        place(brake, Blocks.REDSTONE_BLOCK)
        fill(ShaverTray.MELON, true)
        scene.effects().indicateRedstone(machine)
    }
    beat(outlet.center()) {
        world.setBlock(outlet, pipe, false)
        waitFor(10)
        val serving = stack(tray, item("melon_snow_cone"))
        move(serving, tray, outlet.center(), 18)
        remove(serving, 19)
        fill(ShaverTray.EMPTY, true)
        line(machine.center(), outlet.center())
        world.setBlock(meter, readout, false)
    }
    beat(machine.center()) {
        world.setBlock(brake, Blocks.AIR.defaultBlockState(), false)
        fill(ShaverTray.EMPTY)
        world.setKineticSpeed(drive, 0f)
        click(machine.above().center(), sneak = true)
        waitFor(42)
        click(machine.above().center(), AllItems.WRENCH.get(), sneak = true)
        waitFor(16)
        world.setBlock(machine, Blocks.AIR.defaultBlockState(), false)
        stack(machine.center(), item("brass_ice_shaver"))
    }
}
