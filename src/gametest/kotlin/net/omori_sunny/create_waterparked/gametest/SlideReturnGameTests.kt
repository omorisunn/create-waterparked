package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity.State
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorInteraction
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation.Supply
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SlideReturnGameTests {
    @JvmStatic
    @GameTest(template = "current_basin", batch = "print_slide_return", timeoutTicks = 810)
    fun printSlideReturn(test: GameTestHelper) =
        Circuit(test, Mirror.NONE, Rotation.NONE).run()

    @JvmStatic
    @GameTest(template = "current_basin", batch = "print_slide_return", timeoutTicks = 810)
    fun mirrorSlideReturn(test: GameTestHelper) =
        Circuit(test, Mirror.FRONT_BACK, Rotation.CLOCKWISE_90).run()

    @JvmStatic
    @GameTest(template = "current_basin", batch = "print_slide_return", timeoutTicks = 810)
    fun westSlideReturn(test: GameTestHelper) =
        Circuit(test, Mirror.NONE, Rotation.CLOCKWISE_180).run()

    @JvmStatic
    @GameTest(template = "current_basin", batch = "print_slide_return", timeoutTicks = 810)
    fun southSlideReturn(test: GameTestHelper) =
        Circuit(test, Mirror.FRONT_BACK, Rotation.COUNTERCLOCKWISE_90).run()

    private class Circuit(val test: GameTestHelper, val mirror: Mirror, val turn: Rotation) {
        val level = test.level
        val far = map(BlockPos(16, 4, 8))
        val origin = test.absolutePos(BlockPos(1 - minOf(0, far.x), 1, 1 - minOf(0, far.z)))
        val high = pos(3, 3, 3)
        val low = pos(8, 2, 3)
        val lever = pos(7, 1, 1)
        val player = FakePlayerFactory.get(level, GameProfile(UUID(444, 201L + turn.ordinal), "SlideReturn"))
        val cells = mutableListOf<MicroCell>()
        fun map(p: BlockPos) = StructureTemplate.transform(p, mirror, turn, BlockPos.ZERO)
        fun pos(x: Int, y: Int, z: Int) = origin.offset(map(BlockPos(x, y, z)))
        fun anchor(p: BlockPos) = level.getBlockEntity(p) as WaterslideAnchorBlockEntity
        fun hit(p: BlockPos) = BlockHitResult(Vec3.atBottomCenterOf(p.above()), Direction.UP, p, false)
        fun clickLever(powered: Boolean) {
            player.setPos(Vec3.atCenterOf(lever.above()))
            check(level.getBlockState(lever).useWithoutItem(level, player, hit(lever)).consumesAction())
            check(level.getBlockState(lever).getValue(POWERED) == powered)
        }

        fun print() {
            val gun = test.absolutePos(BlockPos(18, 1, 18))
            val stock = gun.west()
            level.setBlockAndUpdate(stock, Blocks.BARREL.defaultBlockState())
            level.setBlockAndUpdate(gun, AllBlocks.SCHEMATICANNON.defaultState)
            val barrel = level.getBlockEntity(stock) as BarrelBlockEntity
            val cannon = level.getBlockEntity(gun) as SchematicannonBlockEntity
            cannon.loadExample("slide_return.nbt",origin,mirror,turn)
            check(!cannon.hasCreativeCrate && cannon.blocksToPlace == 196) { "Expected 196 targets, got ${cannon.blocksToPlace}" }
            val list = cannon.checklist
            fun item(part: MicroPartDef) = MicroRegistry.itemsByPart.getValue(part).get()
            fun paid(part: MicroPartDef) = list.getRequiredAmount(item(part))
            check(list.required.values.sum() == 231 && paid(COPPER_PIPE) == 38 && paid(RETURN_DRAIN) == 9 &&
                paid(BRASS_PUMP) == 1 && paid(FLUID_PORT) == 1 && paid(CREATIVE_PUMP) == 0) { "Bill ${list.required}" }
            // Supply the bill exactly, withholding the pump for the first pass.
            var slot = 0
            for ((part, count) in list.required) {
                if (part === item(BRASS_PUMP)) continue
                val rest = ItemStack(part, count)
                while (!rest.isEmpty) barrel.setItem(slot++, rest.split(rest.maxStackSize))
            }
            val visual = mutableMapOf<BlockPos, RenderLayout>()
            var resumed = false
            cannon.state = State.RUNNING
            var ticks = 0
            // Advance just the cannon and its projectiles. The 196 shots
            // finish inside one world tick before we connect the slide.
            while (cannon.state != State.STOPPED || cannon.flyingBlocks.isNotEmpty()) {
                check(++ticks <= 5000) { "Stuck printing: ${cannon.statusMsg}" }
                val count = cannon.blocksPlaced
                cannon.tick()
                if (cannon.state == State.PAUSED) {
                    check(!resumed && cannon.missingItem?.item === item(BRASS_PUMP)) { "Stopped at ${cannon.statusMsg}, ${cannon.missingItem}" }
                    check(level.isEmptyBlock(pos(7, 1, 2))) { "Printed the pump before paying for it" }
                    barrel.setItem(slot, ItemStack(item(BRASS_PUMP)))
                    resumed = true
                }
                if (cannon.blocksPlaced > count) {
                    cannon.printer.handleCurrentTarget({ at, _, be ->
                        if (be is MicroWaterparkBlockEntity)
                            visual[at] = checkNotNull(be.modelData.get(MicroWaterparkBlockEntity.LAYOUT))
                    }, { _, _ -> error("Unexpected entity in schematic") })
                }
            }
            check(resumed && barrel.isEmpty && AllItems.EMPTY_SCHEMATIC.isIn(cannon.inventory.getStackInSlot(1)))
            check(cannon.remainingFuel == cannon.shotsPerGunpowder - 196 && visual.size == 14)
            for ((at, expected) in visual) {
                val live = level.getBlockEntity(at) as MicroWaterparkBlockEntity
                check(!live.readOnly)
                live.grid.each { _, c -> cells.add(c) }
                live.refreshLinks()
                check(live.modelData.get(MicroWaterparkBlockEntity.LAYOUT) == expected) { "Preview mismatch $at" }
            }
            check(cells.size == 49 && cells.all { it.water == 0 }) { "Wrong count or wet hardware" }
            level.removeBlock(gun, false)
            level.removeBlock(stock, false)
        }

        fun connect() {
            check(listOf(high, low).all { anchor(it).legCount() == 0 && !anchor(it).hasWater() }) { "Expected two free dry anchors" }
            SlidePlacementGameTests.connect(player, high, low)
            check(listOf(high, low).all { anchor(it).legCount() == 1 })
            clickLever(true)
            player.setPos(Vec3.atCenterOf(high.above()))
            player.setItemInHand(MAIN_HAND, ItemStack(Items.WATER_BUCKET))
            val event = PlayerInteractEvent.RightClickBlock(player, MAIN_HAND, high, hit(high))
            WaterslideAnchorInteraction.onRightClickBlock(event)
            check(event.isCanceled && player.mainHandItem.`is`(Items.BUCKET) && anchor(high).waterAmount() == 1000)
            player.setItemInHand(MAIN_HAND, ItemStack.EMPTY)
        }

        // A GameTest server reuses its world. Never leave a live slide
        // feeding later tests, including the all-dry publication checks.
        fun clear() {
            level.removeBlock(lever, false)
            level.removeBlock(high, false)
            level.removeBlock(low, false)
        }

        fun later(ticks: Long, run: () -> Unit) {
            test.runAfterDelay(ticks) {
                try {
                    run()
                } catch (failure: Throwable) {
                    clear()
                    throw failure
                }
            }
        }

        /** Jump from the lane arrow and let the normal server scan acquire
         * a rider. Test the actual upper opening and lower exit together. */
        inner class Ride {
            private val rider = checkNotNull(EntityType.PIG.create(level))
            private val start = Vec3.atBottomCenterOf(pos(1, 4, 3))
            private val forward = Vec3.atLowerCornerOf(low.subtract(high)).multiply(1.0, .0, 1.0).normalize()
            private var entered = false
            private var completed = false

            init {
                // Suppress wandering but keep the normal jump and collision physics.
                checkNotNull(rider.getAttribute(Attributes.MOVEMENT_SPEED)).baseValue = 0.0
                rider.setPos(start)
                rider.deltaMovement = forward.scale(.31).add(.0, .42, .0)
                check(level.addFreshEntity(rider))
            }

            fun observe(age: Int) {
                if (completed) return
                val active = PlayerSlideController.isSliding(rider)
                entered = entered || active
                if (age < 100 && (active || !entered) && rider.isAlive) return
                val progress = rider.position().subtract(start).dot(forward)
                val ok = rider.isAlive && entered && !active && progress >= 6.5
                rider.discard()
                completed = true
                check(ok) { "$turn at $age ticks, advanced $progress blocks, entered=$entered, active=$active" }
            }
        }

        fun run() {
            print()
            later(8) {
                connect()
                val pump = cells.single { it.part == BRASS_PUMP }
                val drains = cells.filter { it.part == RETURN_DRAIN }
                val landing = level.getBlockEntity(pos(11, 1, 3)) as MicroWaterparkBlockEntity
                val centre = checkNotNull(landing.grid[4])
                check(centre.part == RETURN_DRAIN)
                val space = Water.spaceKey(MainSlideSpaceAccess(level))
                val key = SlideEdgeKey(space, high, low)
                val rider by lazy { Ride() }
                var initial = 0L
                var expected = 0.0
                var lastTick = 0L
                var stop = 0L
                fun sample(t: Int) {
                    val volume = anchor(high).waterAmount() + anchor(low).waterAmount() + cells.sumOf { it.water }
                    val captured = drains.sumOf { it.splashedIn }
                    fun detail(): String {
                        val jet = Water.field(key)?.exits?.singleOrNull()
                        val hit = jet?.flight?.lastOrNull()?.position?.subtract(Vec3.atLowerCornerOf(origin))
                        return "$turn t=$t volume=$volume anchor=${anchor(high).waterAmount()} pump=${pump.power} " +
                            "moved=${pump.throughput} drain=$captured initial=$initial expected=$expected " +
                            "centre=${centre.water} impact=$hit tick=${level.gameTime} prev=$lastTick"
                    }
                    check(volume == 1000) { detail() }
                    if (t == 120) {
                        check(captured > 0L && pump.throughput > 0 && pump.power == 15) { detail() }
                        initial = captured
                        expected = anchor(high).waterDrainAccum()
                    }
                    // Run both observations on a single tick callback. A scheduled
                    // rider callback must not delay a volume sample or vice versa.
                    if (t in 150..250) rider.observe(t - 150)
                    if (t in 121..600) {
                        check(level.gameTime == lastTick + 1 && captured - initial == expected.toLong()) { detail() }
                    }
                    if (t in 120..<600) when (Water.supply(space, high, level.gameTime)) {
                        Supply.RUNNING -> expected += 2.5
                        Supply.STARTING -> Unit
                        Supply.OFFLINE -> expected = expected.toLong().toDouble()
                    }
                    lastTick = level.gameTime
                    when (t) {
                        240 -> clickLever(false)
                        248 -> stop = pump.throughput
                        320 -> {
                            check(pump.power == 0 && pump.throughput == stop && centre.water in 180..220) { detail() }
                            clickLever(true)
                        }
                        600 -> check(captured - initial in 1175L..1200L) { detail() } // 24 s less at most one 10-tick pause
                        720 -> {
                            check(pump.power == 15 && pump.throughput > 1000 && captured > 1000 &&
                                captured == centre.splashedIn && anchor(high).hasWater()) { detail() }
                            clear()
                            test.succeed()
                            return
                        }
                    }
                    later(1) { sample(t + 1) }
                }
                later(1) { sample(1) }
            }
        }
    }
}
