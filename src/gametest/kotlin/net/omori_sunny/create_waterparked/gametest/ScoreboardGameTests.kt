package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllDisplayTargets
import com.simibubi.create.api.behaviour.display.DisplaySource
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.RaceCard
import net.omori_sunny.create_waterparked.content.park.RaceLine
import net.omori_sunny.create_waterparked.content.park.RaceStart
import net.omori_sunny.create_waterparked.content.park.StopwatchTime
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModDisplaySources
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object ScoreboardGameTests {
    private val start = BlockPos(1, 1, 2)
    private val finish = BlockPos(3, 2, 2)
    private val board = finish.east().above(2)

    private fun state(name: String) = BuiltInRegistries.BLOCK.getOptional(
        ResourceLocation.fromNamespaceAndPath("create_waterparked", name)).orElseThrow().defaultBlockState()

    private fun place(test: GameTestHelper): BrassScoreboardBlockEntity {
        test.setBlock(finish.east(), Blocks.STONE)
        test.setBlock(finish.east().above(), state("brass_signal_lamp"))
        test.setBlock(finish, state("brass_finish_pad").setValue(HORIZONTAL_FACING, Direction.WEST))
        test.setBlock(board, ModBlocks.BRASS_SCOREBOARD.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST))
        return test.getBlockEntity(board) as BrassScoreboardBlockEntity
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun scoredLap(test: GameTestHelper) {
        val level = test.level
        val swimmer = test.makeMockPlayer(GameType.SURVIVAL)
        val watch = ItemStack(ModItems.BRASS_STOPWATCH)
        val feet = Vec3.atBottomCenterOf(test.absolutePos(start.above()))
        val platform = state("brass_starting_block").setValue(HORIZONTAL_FACING, Direction.EAST)
        test.setBlock(start, platform)
        swimmer.setPos(feet)
        swimmer.setOnGround(true)
        swimmer.setItemInHand(OFF_HAND, watch)
        val whenStarted = level.gameTime
        platform.useWithoutItem(level, swimmer, BlockHitResult(feet, Direction.UP, test.absolutePos(start), false))
        val stamp = checkNotNull(watch.get(ModDataComponents.RACE_START))
        val traits = level.registryAccess()
        val saved = ItemStack.parseOptional(traits, watch.save(traits) as CompoundTag)
        check(saved.get(ModDataComponents.RACE_START) == stamp)
        swimmer.setItemInHand(OFF_HAND, ItemStack.EMPTY)
        swimmer.setItemInHand(MAIN_HAND, saved)
        val results = place(test)
        test.runAfterDelay(14) {
            val pad = test.absolutePos(finish)
            val near = Vec3.atBottomCenterOf(pad).add(.36, .0, .0)
            swimmer.cooldowns.removeCooldown(ModItems.BRASS_STOPWATCH)
            swimmer.setPos(near)
            test.getBlockState(finish).entityInside(level, pad, swimmer)
            val elapsed = level.gameTime - whenStarted
            check(!saved.has(ModDataComponents.RACE_START))
            check(results.card == RaceCard(2, listOf(RaceLine(RaceLine.cleanName(swimmer.gameProfile.name), elapsed))))
            val second = test.makeMockPlayer(GameType.SURVIVAL)
            val other = ItemStack(ModItems.BRASS_STOPWATCH)
            other.set(ModDataComponents.RACE_START, stamp.copy(owner = second.uuid))
            other.set(ModDataComponents.STOPWATCH_TIME, StopwatchTime(whenStarted))
            second.setItemInHand(OFF_HAND, other)
            second.setPos(near)
            test.getBlockState(finish).entityInside(level, pad, second)
            check(results.card?.rows?.size == 2) { "Second swimmer failed to post during a finish pulse" }
            val pos = test.absolutePos(board)
            check(test.getBlockState(board).getAnalogOutputSignal(level, pos) == 10)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun onlyAlignedStarts(test: GameTestHelper) {
        val results = place(test)
        val level = test.level
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        val pad = test.absolutePos(finish)
        val pos = test.absolutePos(start)
        val whenStarted = level.gameTime
        val valid = RaceStart(level.dimension().location(), pos, Direction.EAST, player.uuid, whenStarted)
        test.runAfterDelay(10) {
            fun complete(stamp: RaceStart?) {
                val watch = ItemStack(ModItems.BRASS_STOPWATCH)
                watch.set(ModDataComponents.STOPWATCH_TIME, StopwatchTime(whenStarted))
                stamp?.let { watch.set(ModDataComponents.RACE_START, it) }
                player.setItemInHand(OFF_HAND, watch)
                player.cooldowns.removeCooldown(ModItems.BRASS_STOPWATCH)
                player.setPos(Vec3.atBottomCenterOf(pad).add(.36, .0, .0))
                test.getBlockState(finish).entityInside(level, pad, player)
                check(watch.get(ModDataComponents.STOPWATCH_TIME)?.running == false)
                check(!watch.has(ModDataComponents.RACE_START))
            }
            complete(null)
            complete(valid.copy(origin = pos.north()))
            complete(valid.copy(owner = UUID.randomUUID()))
            complete(valid.copy(facing = Direction.WEST))
            complete(valid.copy(tick = whenStarted + 1))
            complete(valid.copy(level = ResourceLocation.withDefaultNamespace("the_nether")))
            test.setBlock(board, test.getBlockState(board).setValue(HORIZONTAL_FACING, Direction.NORTH))
            complete(valid)
            check(results.card == null)
            test.setBlock(board, test.getBlockState(board).setValue(HORIZONTAL_FACING, Direction.WEST))
            complete(valid)
            check(results.card?.length == 2)
            val before = results.card
            complete(valid.copy(origin = pos.west()))
            check(results.card === before)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun scoreboardPrintAndClear(test: GameTestHelper) {
        val results = place(test)
        val level = test.level
        val traits = level.registryAccess()
        val pos = test.absolutePos(board)
        val state = test.getBlockState(board)
        val owner = test.makeMockPlayer(GameType.SURVIVAL)
        val guest = test.makeMockPlayer(GameType.SURVIVAL)
        state.block.setPlacedBy(level, pos, state, owner, ItemStack(state.block))
        val source = ModDisplaySources.RACE_TIMES.get()
        check(source in DisplaySource.getAll(level, pos))
        fun interact(person: Player, held: ItemStack): ItemStack {
            person.setItemInHand(MAIN_HAND, held)
            val hit = BlockHitResult(pos.center, Direction.WEST, pos, false)
            check(state.useItemOn(held, level, person, MAIN_HAND, hit).consumesAction())
            return person.mainHandItem
        }
        check(interact(guest, ItemStack(Items.PAPER)).`is`(Items.PAPER))
        check(state.getAnalogOutputSignal(level, pos) == 0)
        check(results.record(25, owner.uuid, "Blue", 430))
        check(state.getAnalogOutputSignal(level, pos) == 5)
        check(results.record(25, guest.uuid, "Gold", 333))
        check(results.record(25, UUID(1L, 2L), "Tide", 430))
        check(!results.record(25, guest.uuid, "Old", 434))
        check(!results.record(5, guest.uuid, "Short", 33))
        check(state.getAnalogOutputSignal(level, pos) == 15)
        val expected = RaceCard(25, listOf(RaceLine("Gold", 333), RaceLine("Blue", 430), RaceLine("Tide", 430)))
        check(results.card == expected)
        val written = results.saveWithFullMetadata(traits)
        check(written.getUUID("Owner") == owner.uuid)
        val restored = BrassScoreboardBlockEntity(pos, state)
        restored.loadWithComponents(written, traits)
        check(restored.card == expected)
        val view = results.updatePacket.tag
        check(!view.contains("Owner"))
        check(view.getList("Rows", Tag.TAG_COMPOUND.toInt()).none { (it as CompoundTag).contains("Swimmer") })
        val clientCopy = BrassScoreboardBlockEntity(pos, state)
        clientCopy.handleUpdateTag(view, traits)
        check(clientCopy.card == expected)
        val printed = interact(guest, ItemStack(Items.PAPER))
        check(printed.`is`(ModItems.RACE_CARD) && printed.get(ModDataComponents.RACE_CARD) == expected)
        val paper = ItemStack.parseOptional(traits, printed.save(traits) as CompoundTag)
        check(paper.get(ModDataComponents.RACE_CARD) == expected)
        val lines = source.lines(results.card, 8, 26)
        check(lines.size == 3 && lines.first().string == "#1 Gold 0:16.65")
        check(source.lines(results.card, 1, 7).single().string == "0:16.65")
        check(source.lines(results.card, 0, 16).isEmpty())
        interact(guest, ItemStack(Items.BRUSH))
        check(results.card == expected) { "A visitor cleared a placed board" }
        interact(owner, ItemStack(Items.BRUSH))
        check(results.card == null && state.getAnalogOutputSignal(level, pos) == 0)
        clientCopy.handleUpdateTag(results.updatePacket.tag, traits)
        check(clientCopy.card == null)
        check(source.lines(results.card, 3, 26).all { it.string.isEmpty() })
        check(results.record(50, guest.uuid, "Next", 929))
        check(paper.get(ModDataComponents.RACE_CARD) == expected) { "Resetting a board changed an old card" }
        val stack = interact(guest, ItemStack(Items.PAPER, 3))
        check(stack.`is`(Items.PAPER) && stack.count == 2)
        check(guest.inventory.items.any { it.get(ModDataComponents.RACE_CARD)?.length == 50 })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun podiumDisplayLink(test: GameTestHelper) {
        val results = place(test)
        val level = test.level
        val owner = test.makeMockPlayer(GameType.SURVIVAL)
        val link = board.west()
        test.setBlock(link, AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.WEST))
        val be = test.getBlockEntity(link) as DisplayLinkBlockEntity
        val source = ModDisplaySources.RACE_TIMES.get()
        val context = DisplayLinkContext(level, be)
        check(context.getSourceBlockEntity() === results)
        val flaps = DisplayTargetStats(3, 25, AllDisplayTargets.DISPLAY_BOARD.get())
        val sign = DisplayTargetStats(4, 15, AllDisplayTargets.SIGN.get())
        check(source.provideText(context, sign).all { it.string.isEmpty() })
        check(results.record(15, owner.uuid, "Sea", 297))
        check(results.record(15, UUID(4, 2), "Gull", 317))
        check(source.provideText(context, sign).map { it.string } == listOf("#1 Sea 0:14.85", "#2 Gull 0:15.85", ""))
        val rows = source.provideFlapDisplayText(context, flaps).map { line -> line.joinToString("") { it.string } }
        check(rows == listOf("#1 Sea 0:14.85", "#2 Gull 0:15.85", ""))
        check(results.clear(owner))
        check(source.provideFlapDisplayText(context, flaps).flatten().all { it.string.isEmpty() })
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test")
    fun scoreboardMaintenance(test: GameTestHelper) {
        val results = place(test)
        val level = test.level
        val pos = test.absolutePos(board)
        val state = test.getBlockState(board)
        val registries = level.registryAccess()
        state.block.setPlacedBy(level, pos, state, FakePlayerFactory.getMinecraft(level), ItemStack(state.block))
        check(!results.saveWithFullMetadata(registries).contains("Owner"))
        check(results.record(50, UUID(3, 4), "Silver", 22))
        val saved = results.saveWithFullMetadata(registries)
        val rows = saved.getList("Rows", Tag.TAG_COMPOUND.toInt())
        rows.add(rows.getCompound(0).copy().also { it.putLong("Ticks", 6) })
        rows.add(rows.getCompound(0).copy().also { it.remove("Swimmer") })
        rows.add(rows.getCompound(0).copy().also { it.putLong("Ticks", 3) })
        val restored = BrassScoreboardBlockEntity(pos, state)
        restored.loadWithComponents(saved, registries)
        check(restored.card == RaceCard(50, listOf(RaceLine("Silver", 6))))
        saved.putInt("Length", -1)
        restored.loadWithComponents(saved, registries)
        check(restored.card == null)
        test.setBlock(board, state.setValue(WATERLOGGED, true))
        check(results.card?.rows?.single()?.name == "Silver")
        test.setBlock(board.below(), Blocks.AIR)
        check(test.getBlockState(board).fluidState.`is`(Fluids.WATER))
        check(level.getBlockEntity(pos) == null)
        test.succeed()
    }
}
