package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.ponder.api.PonderPalette.*
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RotatedPillarBlock.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.*
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.station.SlideInstrument

/** Demonstrate measured arrivals separately from the mounting tutorial shared by all instruments. */
internal fun Story.instrument(a: BlockPos, b: BlockPos, hub: BlockPos, wall: Vec3) {
    val signal = hub.east()
    val pivot = hub.center()
    fun setting(value: Int) {
        click(pivot)
        world.modifyBlockEntity(hub, SlideAttachmentBlockEntity::class.java) {
            it.entry?.data?.putInt(SlideInstrument.SETTING, value)
        }
    }
    fun reading(value: Int) {
        world.modifyBlockEntity(hub, SlideAttachmentBlockEntity::class.java) {
            it.entry?.data?.putInt(SlideInstrument.READING, value)
        }
    }
    fun output(on: Boolean) {
        world.modifyBlock(hub, { it.setValue(POWERED, on) }, false)
        world.modifyBlock(signal, { it.setValue(LIT, on) }, false)
        if (on) scene.effects().indicateRedstone(hub)
    }
    fun flash(ticks: Int = 12) {
        output(true)
        waitFor(ticks)
        output(false)
    }
    fun reader() {
        val pos = hub.west()
        world.setBlock(pos, AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.WEST), false)
        show(pos)
        line(pivot, pos.center(), GREEN)
    }
    fun cross(raft: Boolean = false, reverse: Boolean = false, ticks: Int = 36) {
        val actor = if (raft) boat(wall) else rider(wall)
        val start = if (reverse) .84 else .16
        ride(actor, a, b, start, 1 - start, ticks)
        remove(actor, ticks + 3)
        waitFor(ticks / 2)
    }
    if (lesson != A10) place(signal, Blocks.REDSTONE_LAMP)
    when (lesson) {
        A5 -> {
            beat(wall) { focus(wall); cross(ticks = 58); reading(80) }
            beat(pivot) { setting(16); focus(pivot) }
            beat(signal.center()) { reader(); cross(ticks = 20); reading(220); flash() }
        }
        A6 -> {
            beat(wall) { cross(); focus(signal.center(), RED) }
            beat(pivot) { setting(1); line(pivot, wall) }
            beat(signal.center()) { cross(raft = true); flash() }
        }
        A7 -> {
            beat(wall) { cross(); reading(1); focus(signal.center(), RED) }
            beat(signal.center()) { cross(); reading(0); flash() }
            beat(pivot) { setting(3); waitFor(32); click(pivot, sneak = true) }
        }
        A8 -> {
            beat(wall) { cross(); output(true) }
            beat(signal.center()) { cross(); reading(40); output(true); waitFor(40); output(false) }
            beat(pivot) { setting(3); reader() }
        }
        A9 -> {
            beat(wall) { cross(reverse = true); flash() }
            beat(pivot) { setting(1); scene.effects().indicateSuccess(hub) }
            beat(signal.center()) { cross(); flash() }
        }
        A10 -> {
            val shaft = hub.south()
            val drive = util.select().fromTo(hub, shaft)
            world.setBlock(shaft, AllBlocks.SHAFT.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z), false)
            show(shaft)
            beat(shaft.center()) {
                world.setKineticSpeed(drive, 64f)
                scene.effects().rotationDirectionIndicator(hub)
            }
            beat(wall, 104) {
                val passenger = rider(wall)
                ride(passenger, a, b, .16, .39, 16)
                ride(passenger, a, b, .39, .61, 32, delay = 16)
                ride(passenger, a, b, .61, .84, 16, delay = 48)
                remove(passenger, 67)
            }
            beat(pivot) {
                setting(6)
                waitFor(35)
                world.setKineticSpeed(drive, 0f)
                cross(ticks = 30)
            }
        }
        else -> error(lesson)
    }
}
