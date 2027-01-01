package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.RINSES
import net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion.SPRAYING

internal fun Story.rinseShower() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val head = BlockPos(5, 5, 9)
    val floor = head.below(3)
    val tap = head.east()
    val pipe = head.above()
    val gauge = head.west()
    val clickPoint = head.center().add(.0, .9, .0)
    val valve = state("brass_rinse_shower").setValue(FACING, Direction.SOUTH)
    val button = Blocks.STONE_BUTTON.defaultBlockState().setValue(FACING, Direction.SOUTH)
    val ceramic = state("white_pool_tiles")
    fun level(count: Int, run: Boolean = false, power: Boolean = false) {
        world.setBlock(head, valve.setValue(RINSES, count).setValue(SPRAYING, run).setValue(POWERED, power), false)
    }
    fun spray(count: Int, powered: Boolean) {
        level(count, true, powered)
        for (offset in listOf(-.15, .0, .15)) {
            scene.effects().emitParticles(head.center().add(offset, -.25, .0),
                scene.effects().simpleParticleEmitter(ParticleTypes.FALLING_WATER, Vec3(.0, -.1, .0)), .6f, 40)
        }
        if (powered) {
            waitFor(20)
            world.setBlock(tap, button, false)
            level(count, run = true)
            waitFor(20)
        } else waitFor(40)
        level(count)
    }

    beat(head.center()) {
        world.setBlock(floor, state("brass_walkway_grate").setValue(HALF, Half.TOP), false)
        show(floor)
        for (height in 1..3) {
            for (x in 0..1) {
                val at = floor.north().east(x).above(height)
                world.setBlock(at, ceramic, false)
                show(at)
            }
            waitFor(4)
        }
        level(0)
        show(head)
        line(floor.above().center(), head.below().center())
    }
    beat(head.center()) {
        click(clickPoint, Items.WATER_BUCKET)
        waitFor(15)
        level(4)
        focus(head.center(), BLUE, 1.05)
    }
    beat(head.below().center()) {
        val guest = rider(Vec3.atBottomCenterOf(floor.above()))
        scene.effects().emitParticles(head.below().center(),
            scene.effects().simpleParticleEmitter(ParticleTypes.FLAME, Vec3(.0, .025, .0)), .5f, 12)
        click(clickPoint)
        waitFor(16)
        spray(3, false)
        remove(guest)
    }
    beat(pipe.center()) {
        val elbow = AllBlocks.FLUID_PIPE.get().defaultBlockState()
            .setValue(PipeBlock.DOWN, true).setValue(PipeBlock.EAST, true)
        world.setBlock(pipe, elbow, false)
        show(pipe)
        world.setBlock(pipe.east(), elbow.setValue(PipeBlock.DOWN, false).setValue(PipeBlock.WEST, true), false)
        show(pipe.east())
        for (y in 1..2) {
            val support = floor.west().above(y)
            world.setBlock(support, ceramic, false)
            show(support)
        }
        world.setBlock(gauge, Blocks.COMPARATOR.defaultBlockState().setValue(FACING, Direction.EAST)
            .setValue(POWERED, true), false)
        show(gauge)
        line(pipe.east().center(), head.center())
        for (count in 4..8) {
            level(count)
            waitFor(6)
        }
        scene.effects().indicateRedstone(gauge)
    }
    beat(tap.center()) {
        world.setBlock(tap, button, false)
        show(tap)
        click(tap.center().add(.0, .8, .0))
        waitFor(15)
        world.setBlock(tap, button.setValue(POWERED, true), false)
        scene.effects().indicateRedstone(tap)
        val blaster = item("brass_water_blaster")
        val guest = rider(Vec3.atBottomCenterOf(floor.above()), blaster)
        overlay.showControls(head.below().center().add(.8, .0, .0), Pointing.DOWN, 40)
            .whileSneaking().withItem(ItemStack(blaster))
        spray(7, true)
        remove(guest)
    }
    beat(head.center()) {
        click(clickPoint, Items.BUCKET)
        waitFor(16)
        level(3)
        waitFor(20)
        line(head.center(), pipe.east().center())
        for (count in 2 downTo 0) {
            level(count)
            waitFor(7)
        }
        world.modifyBlock(gauge, { it.setValue(POWERED, false) }, false)
    }
    beat(head.center()) {
        click(clickPoint, AllItems.WRENCH.get(), sneak = true)
        waitFor(20)
        world.setBlock(head, Blocks.AIR.defaultBlockState(), false)
        stack(head.center(), item("brass_rinse_shower"))
    }
}
