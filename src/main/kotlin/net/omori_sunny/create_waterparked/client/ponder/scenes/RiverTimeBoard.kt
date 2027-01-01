package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.trains.display.FlapDisplayBlockEntity
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.river.RiverSprint
import net.omori_sunny.create_waterparked.content.river.SprintPhase

/** The lamp follows the target directly. Locking the Display Link only holds the board. */
internal fun Story.riverTimeBoard() {
    val target = BlockPos(5, 3, 9)
    val dial = target.center().relative(Direction.NORTH, .51)
    val lamp = target.west()
    val mount = target.east()
    val switch = mount.east()
    val panel = BlockPos(9, 4, 9)
    val gear = panel.east()
    val marker = ModBlocks.BRASS_RIVER_SPRINT_TARGET.get().defaultBlockState()
        .setValue(HORIZONTAL_FACING, Direction.NORTH)
    val link = AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.EAST)
    val lever = Blocks.LEVER.defaultBlockState().setValue(ATTACH_FACE, AttachFace.FLOOR)
        .setValue(HORIZONTAL_FACING, Direction.NORTH)

    fun indicate(phase: SprintPhase) {
        world.setBlock(target, marker.setValue(PHASE, phase), false)
        world.setBlock(lamp, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(LIT, phase.won), false)
    }

    fun send(ticks: Int) {
        world.flashDisplayLink(mount)
        line(mount.center(), panel.center(), GREEN, 15)
        world.setDisplayBoardText(panel, 0, Component.literal("A " + RiverSprint.time(ticks)))
    }

    fun pass(ticks: Int, locked: Boolean) {
        val from = Vec3(2.9, 2.82, 6.5)
        val to = Vec3(8.1, 2.82, 6.5)
        val raft = boat(from)
        waitFor(12)
        line(from.add(.0, 1.0, .0), dial, BLUE, 8)
        indicate(SprintPhase.TO_LEFT)
        if (!locked) send(0)
        move(raft, from, to, ticks)
        waitFor(ticks - 4)
        indicate(SprintPhase.HIT_LEFT)
        waitFor(4)
        line(to.add(.0, 1.0, .0), dial, BLUE, 8)
        indicate(if (ticks <= 40) SprintPhase.GOLD else SprintPhase.SILVER)
        scene.effects().indicateRedstone(lamp)
        if (locked) {
            waitFor(8)
            click(switch.center())
            world.setBlock(switch, lever, false)
            world.setBlock(mount, link, false)
        }
        send(ticks)
        waitFor(RiverSprint.HOLD - if (locked) 8 else 0)
        indicate(SprintPhase.IDLE)
        remove(raft)
    }

    scene.scaleSceneView(.67f)
    beat(gear.center()) {
        indicate(SprintPhase.IDLE)
        show(lamp, target)
        val board = AllBlocks.DISPLAY_BOARD.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH)
        for (pos in listOf(panel, panel.west())) {
            place(pos.below(), AllBlocks.ANDESITE_CASING.get())
            world.setBlock(pos, board, false)
            // Virtual worlds don't elect a multiblock controller on the server.
            world.modifyBlockEntity(pos, FlapDisplayBlockEntity::class.java) {
                it.isController = pos == panel
                it.xSize = if (it.isController) 2 else 1
                it.initDefaultSections()
            }
            show(pos)
        }
        world.setBlock(gear, AllBlocks.COGWHEEL.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z), false)
        world.setBlock(gear.south(), AllBlocks.SHAFT.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z), false)
        show(gear, gear.south())
        world.setKineticSpeed(util.select().fromTo(gear, gear.south()), 32f)
        world.setKineticSpeed(util.select().position(panel), -32f)
        world.setKineticSpeed(util.select().position(panel.west()), 32f)
        world.dyeDisplayBoard(panel, 0, DyeColor.LIME)
        scene.effects().rotationDirectionIndicator(gear)
    }
    beat(mount.center()) {
        val item = AllBlocks.DISPLAY_LINK.get()
        click(panel.center(), item)
        waitFor(28)
        click(target.center(), item)
        world.setBlock(mount, link, false)
        show(mount)
        line(panel.center(), mount.center(), BLUE, 52)
    }
    beat(panel.center()) {
        click(mount.center())
        waitFor(24)
        send(0)
        focus(panel.center(), GREEN, 1.05)
    }
    beat(lamp.center()) { pass(36, false) }
    beat(switch.center()) {
        world.setBlock(switch, lever, false)
        show(switch)
        waitFor(12)
        click(switch.center())
        world.setBlock(switch, lever.setValue(POWERED, true), false)
        world.setBlock(mount, link.setValue(POWERED, true), false)
        pass(64, true)
    }
}
