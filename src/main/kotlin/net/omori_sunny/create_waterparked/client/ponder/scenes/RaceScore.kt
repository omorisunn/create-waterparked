package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.*
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity

/** The same lane as Timing a Swim. Show a second layer above its finish lamp. */
internal fun Story.raceScore() {
    fun block(path: String) = BuiltInRegistries.BLOCK.get(id(path))
    val platform = BlockPos(6, 3, 1)
    val finish = BlockPos(6, 2, 8)
    val lamp = finish.south().above()
    val board = lamp.above()
    val base = block("brass_starting_block").defaultBlockState().setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val pad = block("brass_finish_pad").defaultBlockState().setValue(WATERLOGGED, true)
    val light = block("brass_signal_lamp").defaultBlockState()
    val letter = board.center().add(.0, .0, -.22)
    val start = platform.center().add(.0, .5, .0)
    val entry = Vec3(6.5, 1.9, 5.5)
    val wall = Vec3(6.5, 1.9, 8.68)
    val reader = board.west()

    fun showTimes(vararg times: Pair<String, Long>) {
        world.modifyBlockEntity(board, BrassScoreboardBlockEntity::class.java) { be ->
            val rows = ListTag()
            for ((name, ticks) in times) rows.add(CompoundTag().apply {
                putString("Name", name)
                putLong("Ticks", ticks)
            })
            val tag = CompoundTag().apply {
                putInt("Length", 7)
                put("Rows", rows)
            }
            be.handleUpdateTag(tag, checkNotNull(be.level).registryAccess())
        }
    }

    world.setBlock(platform, base, false)
    show(platform)
    world.setBlock(finish, pad, false)
    place(lamp, light.block)
    beat(letter) {
        line(finish.center(), board.center())
        waitFor(16)
        place(board, block("brass_scoreboard"))
        waitFor(15)
        focus(letter, PonderPalette.BLUE, 1.0)
    }
    beat(start) {
        val swimmer = rider(start, item("brass_stopwatch"))
        click(start)
        waitFor(16)
        world.setBlock(platform, base.setValue(TRIGGERED, true), false)
        move(swimmer, start, entry, 21, arc = 1.85)
        waitFor(10)
        world.setBlock(platform, base, false)
        waitFor(11)
        scene.effects().emitParticles(entry.add(.0, 1.0, .0),
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .2, .0)), 3f, 8)
        move(swimmer, entry, wall, 34)
        waitFor(34)
        world.setBlock(finish, pad.setValue(TRIGGERED, true), false)
        world.setBlock(lamp, light.setValue(LIT, true), false)
        showTimes("Fin" to 55L)
        scene.effects().indicateSuccess(board)
        waitFor(10)
        world.setBlock(finish, pad, false)
        world.setBlock(lamp, light, false)
        remove(swimmer)
    }
    beat(letter) {
        showTimes("Fin" to 55L, "Ray" to 72L)
        waitFor(15)
        showTimes("Fin" to 55L, "Ray" to 72L, "Blu" to 80L)
        waitFor(18)
        showTimes("Blu" to 49L, "Fin" to 55L, "Ray" to 72L)
        scene.effects().indicateSuccess(board)
    }
    beat(letter) {
        click(letter, Items.PAPER)
        waitFor(15)
        val paper = stack(letter, item("race_card"))
        val output = point(4, 3, 9)
        move(paper, letter, output, 24, arc = 1.25)
        waitFor(25)
        focus(output)
        remove(paper, 48)
    }
    val comparator = board.east()
    beat(comparator.center()) {
        world.setBlock(reader, AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.WEST), false)
        show(reader)
        waitFor(12)
        place(comparator.below(), block("cyan_pool_tiles"))
        world.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState()
            .setValue(HORIZONTAL_FACING, Direction.WEST).setValue(POWERED, true), false)
        show(comparator)
        waitFor(15)
        scene.effects().indicateRedstone(comparator)
    }
    beat(letter) {
        click(letter, Items.BRUSH)
        waitFor(15)
        showTimes()
        world.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST), false)
        scene.effects().indicateSuccess(board)
    }
}
