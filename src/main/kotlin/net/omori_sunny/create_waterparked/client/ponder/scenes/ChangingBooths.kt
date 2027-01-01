package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.DoorHingeSide
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassTowelRailBlock

internal fun Story.changingBooths() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val red = BlockPos(5, 3, 9)
    val cyan = red.east(2)
    val hook = cyan.east(2).above()
    val rail = hook.south()
    fun partition(pos: BlockPos, complete: Boolean = true, withRail: Boolean = false) {
        val west = pos.west()
        val east = pos.east()
        val panel = state("brass_changing_partition")
            .setValue(PipeBlock.WEST, pos.x > 3 && (complete || west.x != 5 && west.x != 7))
            .setValue(PipeBlock.EAST, pos.x < 9 && (complete || east.x != 5 && east.x != 7))
            .setValue(PipeBlock.SOUTH, withRail)
        world.setBlock(pos, panel, false)
    }
    fun curtain(pos: BlockPos, open: Boolean = false, right: Boolean = false, powered: Boolean = false) {
        val cloth = state(if (pos == red) "red_changing_curtain" else "cyan_changing_curtain")
            .setValue(DoorBlock.OPEN, open).setValue(POWERED, powered)
            .setValue(DoorBlock.HINGE, if (right) DoorHingeSide.RIGHT else DoorHingeSide.LEFT)
        world.setBlock(pos, cloth, false)
        world.setBlock(pos.above(), cloth.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), false)
    }
    beat(red.center()) {
        for (x in listOf(3, 4, 6, 8, 9)) {
            val bottom = BlockPos(x, 3, 9)
            for (pos in listOf(bottom, bottom.above())) partition(pos, complete = false)
            show(bottom, bottom.above())
            waitFor(5)
        }
        focus(red.center().add(.0, .5, .0), BLUE, .95)
    }
    beat(red.above().center()) {
        for (opening in listOf(red, cyan)) {
            for (side in listOf(opening.west(), opening.east())) {
                partition(side)
                partition(side.above())
            }
            curtain(opening)
            show(opening, opening.above())
            waitFor(14)
        }
        click(red.above().center())
        waitFor(17)
        curtain(red, open = true)
    }
    val tab = red.center().add(-.34, .25, .15)
    beat(tab) {
        focus(tab)
        waitFor(20)
        click(tab)
        waitFor(15)
        curtain(red)
        focus(red.center().add(.3, .25, .15), BLUE)
        waitFor(23)
        curtain(red, open = true)
    }
    beat(red.above().center()) {
        click(red.above().center().add(.0, .4, .0), AllItems.WRENCH.get())
        waitFor(18)
        curtain(red, open = true, right = true)
        line(tab, tab.add(.68, .0, .0))
    }
    val meter = cyan.south()
    val lamp = meter.south()
    beat(meter.center()) {
        val comparator = Blocks.COMPARATOR.defaultBlockState().setValue(FACING, Direction.NORTH)
        val indicator = state("brass_signal_lamp")
        world.setBlock(meter, comparator.setValue(POWERED, true), false)
        world.setBlock(lamp, indicator.setValue(LIT, true), false)
        show(meter, lamp)
        waitFor(32)
        val switch = cyan.above(2)
        place(switch, Blocks.REDSTONE_BLOCK)
        curtain(cyan, open = true, powered = true)
        world.setBlock(meter, comparator, false)
        world.setBlock(lamp, indicator, false)
        scene.effects().indicateRedstone(switch)
    }
    beat(rail.center()) {
        partition(hook, withRail = true)
        val towel = state("brass_towel_rail").setValue(FACING, Direction.SOUTH)
        world.setBlock(rail, towel, false)
        show(rail)
        waitFor(16)
        click(rail.center().add(.0, .75, .0))
        waitFor(12)
        world.setBlock(rail, towel.setValue(BrassTowelRailBlock.FOLDED, true), false)
        scene.effects().indicateSuccess(rail)
    }
}
