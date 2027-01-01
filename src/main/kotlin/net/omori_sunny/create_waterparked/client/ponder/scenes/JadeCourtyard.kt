package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN
import net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.UP
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.FloatingLotusLanternBlock.Companion.BLOOM
import net.omori_sunny.create_waterparked.content.pool.LotusBloom

internal fun Story.jadeCourtyard() {
    fun block(name: String) = BuiltInRegistries.BLOCK.get(id(name))
    val planter = block("glazed_pool_planter").defaultBlockState()
    val trellis = block("brass_vine_trellis").defaultBlockState()
    val lotus = block("floating_lotus_lantern")
    val reservoir = BlockPos(4, 3, 7)
    val frame = reservoir.east(3).above()
    val indicator = reservoir.west()
    val comparator = Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST)
    val lamps = listOf(4, 6, 8).map { BlockPos(it, 3, 4) }

    fun bloom(pos: BlockPos, bloom: LotusBloom) {
        world.setBlock(pos, lotus.defaultBlockState().setValue(BLOOM, bloom), false)
    }

    beat(reservoir.east().center()) {
        for (x in 3..8)
            world.setBlock(BlockPos(x, 2, 7), block("white_pool_tiles").defaultBlockState(), false)
        for (i in 0..4) {
            val cell = reservoir.east(i)
            world.setBlock(cell, planter.setValue(WEST, i > 0).setValue(EAST, i < 4), false)
        }
        show(reservoir, reservoir.east(4))
        waitFor(14)
        click(reservoir.east().center().add(.0, .7, .0), Items.PINK_TULIP)
        waitFor(16)
        place(reservoir.east().above(), Blocks.PINK_TULIP)
        place(reservoir.east(2).above(), Blocks.FERN)
    }
    beat(indicator.center()) {
        world.setBlock(indicator, comparator, false)
        show(indicator)
        click(reservoir.center().add(.0, .8, .0), Items.WATER_BUCKET)
        waitFor(18)
        world.setBlock(reservoir, planter.setValue(EAST, true).setValue(WATERLOGGED, true), false)
        world.setBlock(indicator, comparator.setValue(POWERED, true), false)
        scene.effects().indicateRedstone(indicator)
        focus(reservoir.center().add(.0, .0, -.5), BLUE, .75)
    }
    beat(frame.center()) {
        world.setBlock(frame, trellis.setValue(UP, true), false)
        world.setBlock(frame.above(), trellis.setValue(DOWN, true), false)
        show(frame, frame.above())
        waitFor(10)
        val wing = frame.east()
        world.setBlock(wing, trellis, false)
        show(wing)
        click(wing.center().add(.0, .65, .0), AllItems.WRENCH.get())
        waitFor(20)
        world.setBlock(wing, trellis.setValue(HORIZONTAL_AXIS, Direction.Axis.Z), false)
        line(frame.center().add(.0, -.45, -.3), frame.center().add(.0, 1.55, -.3), GREEN)
    }
    beat(lamps.first().center()) {
        click(lamps.first().center(), lotus)
        waitFor(16)
        for (pos in lamps) {
            bloom(pos, LotusBloom.BUD)
            show(pos)
            waitFor(6)
        }
        line(lamps.first().south().west().center(), lamps.last().south().east().center(), BLUE)
    }
    beat(lamps[1].center()) {
        val start = lamps.first().west().center().add(.0, -.69, .0)
        val raft = boat(start)
        move(raft, start, start.add(6.0, .0, .0), 48)
        remove(raft, 50)
        for (pos in lamps) {
            bloom(pos, LotusBloom.OPEN)
            waitFor(16)
        }
        waitFor(12)
        for (pos in lamps) {
            bloom(pos, LotusBloom.BUD)
            waitFor(16)
        }
    }
    beat(lamps[1].center()) {
        val fixed = lamps[1]
        click(fixed.center().add(.0, .5, .0))
        waitFor(16)
        bloom(fixed, LotusBloom.PINNED)
        focus(fixed.center().add(.0, -.37, .0), GREEN, 1.0)
        waitFor(30)
        click(fixed.center().add(.0, .5, .0))
        waitFor(16)
        bloom(fixed, LotusBloom.BUD)
    }
}
