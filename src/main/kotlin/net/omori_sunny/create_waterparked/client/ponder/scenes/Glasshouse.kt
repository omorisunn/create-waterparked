package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassSkylightBlock.Companion.PROFILE
import net.omori_sunny.create_waterparked.content.pool.SkylightProfile

internal fun Story.glasshouse() {
    fun block(name: String) = BuiltInRegistries.BLOCK.get(id(name))
    val clear = block("brass_skylight")
    val smoked = block("smoked_brass_skylight")
    val lamp = block("brass_ridge_light")
    val tile = block("white_pool_tiles").defaultBlockState()
    val first = BlockPos(5, 5, 4)
    val corner = first.west(2)
    val panels = mutableMapOf<BlockPos, BlockState>()
    val drawn = mutableMapOf<BlockPos, BlockState>()

    fun pane(pos: BlockPos, uphill: Direction, shade: Boolean = false) {
        panels[pos] = (if (shade) smoked else clear).defaultBlockState().setValue(FACING, uphill)
    }
    fun redraw() {
        // The scene editor writes states directly. Resolve joints just as a placed block would.
        for ((pos, panel) in panels) {
            val facing = panel.getValue(FACING)
            fun neighbor(side: Direction) = panels[pos.relative(side)]?.getValue(FACING)
            val shape = SkylightProfile.resolve(facing, neighbor(facing.counterClockWise),
                neighbor(facing.clockWise), neighbor(facing), neighbor(facing.opposite))
            val state = panel.setValue(PROFILE, shape)
            if (drawn.put(pos, state) !== state) world.setBlock(pos, state, false)
        }
    }

    beat(first.center()) {
        for (x in 3..9) for (z in listOf(4, 8)) {
            if (x == 3 || x == 9) {
                world.setBlock(BlockPos(x, 2, z), tile, false)
                world.setBlock(BlockPos(x, 3, z), tile, false)
            }
            world.setBlock(BlockPos(x, 4, z), tile, false)
        }
        pane(first, Direction.SOUTH)
        redraw()
        show(BlockPos(3, 3, 3), BlockPos(9, 6, 8))
        waitFor(12)
        line(first.center().add(.0, -.4, -.48), first.center().add(.0, .65, .57))
    }
    beat(first.above().south().center()) {
        click(first.center().add(.0, .52, .33), clear)
        waitFor(18)
        pane(first.above().south(), Direction.SOUTH)
        redraw()
        waitFor(10)
        for (x in listOf(4, 6, 7, 8, 9)) {
            pane(BlockPos(x, 5, 4), Direction.SOUTH)
            redraw()
            waitFor(4)
        }
    }
    beat(corner.center()) {
        click(corner.center().add(.0, .6, .0), clear, sneak = true)
        waitFor(16)
        pane(corner, Direction.EAST)
        redraw()
        waitFor(18)
        click(corner.center().add(.0, .6, .0), AllItems.WRENCH.get())
        waitFor(16)
        pane(corner, Direction.SOUTH)
        redraw()
    }
    beat(corner.south().center()) {
        pane(corner.south(), Direction.EAST)
        redraw()
        focus(corner.center(), GREEN, 1.1)
        waitFor(24)
        val valley = BlockPos(9, 5, 3)
        pane(valley, Direction.EAST)
        redraw()
        focus(valley.south().center(), BLUE, 1.1)
        waitFor(32)
        panels.remove(valley)
        world.setBlock(valley, Blocks.AIR.defaultBlockState(), false)
        redraw()
    }
    beat(first.east().center()) {
        click(first.east().center().add(.0, .6, .0), smoked)
        waitFor(16)
        for (i in 0..1) {
            for (x in (3 + i)..(9 - i)) for (z in (4 + i)..(8 - i)) {
                val uphill = when {
                    z == 4 + i -> Direction.SOUTH
                    z == 8 - i -> Direction.NORTH
                    x == 3 + i -> Direction.EAST
                    x == 9 - i -> Direction.WEST
                    else -> continue
                }
                pane(BlockPos(x, 5 + i, z), uphill, x == 6)
            }
            redraw()
            waitFor(12)
        }
        focus(first.east().center(), BLUE, 1.1)
    }
    beat(BlockPos(6, 6, 6).center()) {
        val beam = lamp.defaultBlockState().setValue(AXIS, Direction.Axis.X)
        for (x in 5..7) {
            world.setBlock(BlockPos(x, 6, 6), beam, false)
            waitFor(6)
        }
        for (x in listOf(3, 9)) world.setBlock(BlockPos(x, 3, 4), lamp.defaultBlockState(), false)
        for (x in 4..8) {
            world.setBlock(BlockPos(x, 2, 3), beam.setValue(WATERLOGGED, true), false)
            waitFor(3)
        }
        scene.effects().indicateSuccess(BlockPos(6, 6, 6))
    }
}
