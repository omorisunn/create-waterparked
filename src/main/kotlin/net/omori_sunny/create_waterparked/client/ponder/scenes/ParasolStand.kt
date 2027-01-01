package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout
import net.omori_sunny.create_waterparked.content.pool.ParasolMode
import net.omori_sunny.create_waterparked.content.pool.ParasolPiece
import net.omori_sunny.create_waterparked.content.pool.ParasolTrim

internal fun Story.parasolStand() {
    fun state(path: String) = BuiltInRegistries.BLOCK.get(id(path)).defaultBlockState()
    val foot = BlockPos(6, 3, 10)
    val top = foot.above(2)
    val signal = foot.south()
    val socket = foot.center().add(.0, .75, .0)
    val parasol = item("sun_parasol")
    val air = Blocks.AIR.defaultBlockState()
    var trim = ParasolTrim.CYAN

    fun display(mode: ParasolMode) {
        world.setBlock(foot, state("brass_parasol_stand").setValue(ParasolLayout.MODE, mode)
            .setValue(ParasolLayout.TRIM, trim), false)
        for (site in ParasolPiece.entries) {
            if (site == ParasolPiece.BUNDLE) continue // Shares its cell with the crown.
            val part = site.inMode(mode)
            world.setBlock(site.at(foot), part?.let { ParasolLayout.child(it, trim) } ?: air, false)
        }
    }

    beat(foot.center()) {
        for (pos in listOf(foot.west(), foot.east())) {
            world.setBlock(pos, state("red_sun_lounger").setValue(FACING, Direction.SOUTH), false)
            show(pos)
        }
        display(ParasolMode.EMPTY)
        show(foot)
        waitFor(10)
        line(socket, top.center(), BLUE, 56)
    }
    beat(socket) {
        click(socket, parasol)
        waitFor(22)
        display(ParasolMode.FOLDED)
        show(foot.above(), top)
    }
    beat(top.center()) {
        val a = top.center().add(-1.5, .0, -1.5)
        val b = top.center().add(1.5, .0, 1.5)
        for (corner in listOf(a.add(3.0, .0, .0), a.add(.0, .0, 3.0))) {
            line(a, corner)
            line(b, corner)
        }
        click(socket)
        waitFor(25)
        display(ParasolMode.OPEN)
        for (part in ParasolPiece.entries) if (part.outer) show(part.at(foot))
    }
    beat(foot.above().center()) {
        click(socket, Items.RED_DYE)
        waitFor(26)
        trim = ParasolTrim.RED
        display(ParasolMode.OPEN)
    }
    beat(signal.center()) {
        place(signal, Blocks.REDSTONE_BLOCK)
        waitFor(12)
        display(ParasolMode.PAUSED)
        waitFor(36)
        world.setBlock(signal, air, true)
        waitFor(10)
        display(ParasolMode.OPEN)
    }
    beat(foot.center()) {
        click(socket, sneak = true)
        waitFor(22)
        display(ParasolMode.EMPTY)
        val to = socket.add(2.0, .2, .0)
        val returned = stack(socket, parasol)
        move(returned, socket, to, 24, arc = .65)
        focus(to, BLUE, .8, 58)
    }
}
