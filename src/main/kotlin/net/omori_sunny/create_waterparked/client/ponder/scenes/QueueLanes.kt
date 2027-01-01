package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH
import net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassSwingGateBlock.Companion.HELD
import net.omori_sunny.create_waterparked.content.pool.QueueAlignment
import net.omori_sunny.create_waterparked.content.pool.QueuePostBlock.Companion.ALIGNMENT

internal fun Story.queueLanes() {
    fun block(path: String) = BuiltInRegistries.BLOCK.get(id(path)).defaultBlockState()
    val dial = BlockPos(5, 3, 6)
    val gate = dial.east(2)
    val signal = gate.east()
    val light = signal.east()
    val red = block("red_queue_post")
    val cyan = block("cyan_queue_post")
    val yellow = block("yellow_queue_post")
    val closed = block("brass_swing_gate").setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val open = closed.setValue(OPEN, true)
    val hinge = gate.center().add(.4, .32, -.16)

    fun links(mode: QueueAlignment, dyed: Boolean = false, toGate: Boolean = false) {
        val across = mode.allows(Direction.EAST)
        val along = mode.allows(Direction.NORTH)
        val center = if (dyed) yellow else red
        world.setBlock(dial, center.setValue(ALIGNMENT, mode).setValue(WEST, across)
            .setValue(EAST, across).setValue(NORTH, along), false)
        world.setBlock(dial.north(), red.setValue(SOUTH, along), false)
        world.setBlock(dial.east(), cyan.setValue(WEST, across).setValue(EAST, toGate), false)
    }

    beat(dial.west(2).center()) {
        val tiles = block("white_pool_tiles")
        for (x in 2..10) for (z in 4..8) world.setBlock(BlockPos(x, 2, z), tiles, false)
        world.setBlock(dial.west(2), red.setValue(NORTH, true).setValue(EAST, true), false)
        world.setBlock(dial.west(2).north(), red.setValue(SOUTH, true), false)
        world.setBlock(dial.west(), block("brass_turnstile").setValue(HORIZONTAL_FACING, Direction.NORTH), false)
        links(QueueAlignment.AUTO)
        show(dial.west(2).north(), dial.east())
        focus(dial.west().center(), BLUE, 1.0)
    }
    beat(dial.center()) {
        for (mode in listOf(QueueAlignment.EAST_WEST, QueueAlignment.NORTH_SOUTH, QueueAlignment.AUTO)) {
            click(dial.center().add(.0, .9, .0), AllItems.WRENCH.get())
            waitFor(14)
            links(mode)
            waitFor(19)
        }
    }
    beat(dial.center()) {
        click(dial.center().add(.0, .9, .0), Items.YELLOW_DYE)
        waitFor(18)
        links(QueueAlignment.AUTO, dyed = true)
        focus(dial.center().add(.0, .16, -.31), size = .4)
    }
    beat(hinge) {
        links(QueueAlignment.AUTO, dyed = true, toGate = true)
        world.setBlock(gate, closed, false)
        show(gate)
        waitFor(16)
        click(hinge.add(.0, .6, .0))
        waitFor(18)
        world.setBlock(gate, open.setValue(HELD, true), false)
        waitFor(32)
        click(hinge.add(.0, .6, .0))
        waitFor(16)
        world.setBlock(gate, closed, false)
    }
    val start = Vec3.atBottomCenterOf(gate.north(2))
    val middle = Vec3.atBottomCenterOf(gate)
    val guest = rider(start)
    beat(signal.center()) {
        place(signal, Blocks.REDSTONE_BLOCK)
        waitFor(10)
        world.setBlock(gate, open.setValue(POWERED, true), false)
        focus(hinge, BLUE)
        move(guest, start, middle, 32)
    }
    beat(hinge) {
        val reader = Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST)
        val lamp = block("brass_signal_lamp")
        world.setBlock(signal, reader.setValue(POWERED, true), false)
        world.setBlock(light, lamp.setValue(LIT, true), false)
        show(light)
        world.setBlock(gate, open, false)
        focus(hinge)
        waitFor(34)
        move(guest, middle, Vec3.atBottomCenterOf(gate.south(2)), 30)
        waitFor(22)
        world.setBlock(gate, closed, false)
        world.setBlock(signal, reader, false)
        world.setBlock(light, lamp, false)
        remove(guest, 20)
    }
}
