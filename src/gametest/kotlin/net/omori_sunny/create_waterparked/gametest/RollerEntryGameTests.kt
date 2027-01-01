package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.roller.RollerEntry
import java.util.WeakHashMap

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerEntryGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerRetriedLanding(test: GameTestHelper) {
        val entity = ItemEntity(test.level, .5, .0, .5, ItemStack(Items.COPPER_INGOT))
        val origin = test.absolutePos(BlockPos(1, 1, 1))
        val mutable = origin.mutable()
        var measurements = 0
        fun offer(t: Long, cell: BlockPos, facing: Direction, speed: Float, expected: Float, take: Boolean) {
            val accepted = RollerEntry.tryTake(entity, t, cell, facing, { measurements++; speed }) {
                check(it == expected) { "Landing speed $it at $t on $cell facing $facing, expected $expected" }
                take
            }
            check(accepted == take)
        }
        val now = test.level.gameTime
        offer(now, mutable, Direction.EAST, .3f, .3f, false)
        mutable.move(Direction.EAST)
        offer(now + 20, origin, Direction.EAST, .1f, .3f, false)
        offer(now + 40, origin, Direction.EAST, .0f, .3f, false)
        check(measurements == 1)
        offer(now + 61, origin, Direction.EAST, .2f, .2f, false)
        offer(now + 62, origin, Direction.WEST, -.24f, -.24f, false)
        offer(now + 63, mutable, Direction.WEST, -.16f, -.16f, false)
        offer(now, mutable, Direction.WEST, -.4f, -.4f, true)
        offer(now, mutable, Direction.WEST, -.2f, -.2f, true)
        check(measurements == 6)
        if (System.getenv("WATERPARKED_ROLLER_BENCH") == "1") compare(test, origin)
        test.succeed()
    }

    private fun compare(test: GameTestHelper, owner: BlockPos) {
        val drops = Array(64) { ItemEntity(test.level, .5, .0, .5, ItemStack(Items.COPPER_INGOT)) }
        val now = test.level.gameTime
        val old = WeakHashMap<Entity, RollerEntry.Entry>()
        val facing = Direction.EAST
        // Compare the original unconditional cache insert, touch and removal with the
        // same landing sequence. Exclude entity creation, collision and inventory work.
        for (attempts in listOf(1, 4, 16)) {
            benchmarkRollers("landing, $attempts contacts per drop", 4096) { optimized ->
                var sum = 0
                repeat(64 / attempts) {
                    for (drop in drops) for (i in 0 until attempts) {
                        val accept = i + 1 == attempts
                        if (optimized) {
                            RollerEntry.tryTake(drop, now, owner, facing, { if (i == 0) .3f else .0f }) {
                                sum += it.toRawBits()
                                accept
                            }
                        } else {
                            val known = old[drop]
                            val speed = if (known != null && now - known.touchedAt in 0L..20L &&
                                known.owner == owner && known.facing == facing) {
                                known.touchedAt = now
                                known.speed
                            } else {
                                val sample = if (i == 0) .3f else .0f
                                old[drop] = RollerEntry.Entry(sample, now, owner.immutable(), facing)
                                sample
                            }
                            sum += speed.toRawBits()
                            if (accept) old.remove(drop)
                        }
                    }
                }
                sum
            }
        }
    }
}
