package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ButtonBlock
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SeaGlassGameTests {
    private fun at(x: Int, y: Int, z: Int) = BlockPos(x, y + 1, z)

    @JvmStatic
    @GameTest(template = "seaglass", batch = "quay", timeoutTicks = 180)
    fun lightBothBerths(test: GameTestHelper) {
        val world = test.level
        fun store(blue: Boolean): ItemStack {
            val item = if (blue) ModItems.INFLATABLE_BOAT_1X2 else ModItems.INFLATABLE_BOAT_2X2
            val stack = ItemStack(item).also {
                it.set(DataComponents.CUSTOM_NAME, Component.literal(if (blue) "Spray" else "Coral"))
                it.set(DataComponents.DYED_COLOR, DyedItemColor(if (blue) 0x1bc3c6 else 0xe75338, true))
            }
            val supply = test.getBlockEntity<BarrelBlockEntity>(at(if (blue) 5 else 17, 4, 13))
            check(supply.isEmpty)
            supply.setItem(0, stack.copy())
            return stack
        }

        fun checkPier(x: Int, ready: Boolean) {
            val dock = test.getBlockEntity<BrassRaftDockBlockEntity>(at(x, 3, 13))
            val light = test.getBlockState(at(if (x == 6) 8 else 14, 3, 13))
            check(dock.occupied == ready && light.getValue(LIT) == ready) {
                "Berth $x expected ready=$ready, got ${dock.blockState} and $light"
            }
        }

        fun press(x: Int) {
            val pos = test.absolutePos(at(x, 4, 14))
            val state = world.getBlockState(pos)
            (state.block as ButtonBlock).press(state, world, pos, null)
        }

        fun inspect(x: Int, expected: ItemStack) {
            val pos = test.absolutePos(at(x, 2, 10))
            val vessels = world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, AABB(pos).inflate(1.45))
            check(vessels.size == 1 && ItemStack.matches(vessels.single().createItemStack(), expected)) {
                "Berth $x deployed ${vessels.size} rafts or changed the hull"
            }
        }

        test.runAfterDelay(8) {
            checkPier(6, false)
            checkPier(16, false)
            val blue = store(true)
            test.runAfterDelay(24) {
                checkPier(6, true)
                checkPier(16, false)
                val coral = store(false)
                test.runAfterDelay(24) {
                    checkPier(6, true)
                    checkPier(16, true)
                    press(6)
                    press(16)
                    test.runAfterDelay(14) {
                        inspect(6, blue)
                        inspect(16, coral)
                        checkPier(6, false)
                        checkPier(16, false)
                        test.succeed()
                    }
                }
            }
        }
    }

    @JvmStatic
    @GameTest(template = "seaglass", batch = "quay", timeoutTicks = 120)
    fun printSeaGlass(test: GameTestHelper) {
        test.runAfterDelay(40) {
            val world = test.level
            var dryCost = 0
            var wet = 0
            for (relative in BlockPos.betweenClosed(at(0, 0, 0), at(22, 10, 21))) {
                val pos = test.absolutePos(relative)
                val state = world.getBlockState(pos)
                if (state.isAir) continue
                if (state.fluidState.isSource) wet++
                if (state.`is`(Blocks.WATER)) continue
                check(state.canSurvive(world, pos)) { "Unsupported $state at $relative" }
                val entity = if (state.hasBlockEntity()) world.getBlockEntity(pos) else null
                val bill = ItemRequirement.of(state, entity)
                check(!bill.isInvalid && !bill.isEmpty && bill.requiredItems.size == 1) {
                    "No single-item bill for $state at $relative"
                }
                val stack = bill.requiredItems.single().stack
                check(stack.`is`(state.block.asItem()) && stack.count == 1) { "Unexpected bill $stack for $state" }
                dryCost++
            }
            check(dryCost == 1237 && wet == 344) { "Sea Glass used $dryCost items with $wet sources" }
            test.succeed()
        }
    }
}
