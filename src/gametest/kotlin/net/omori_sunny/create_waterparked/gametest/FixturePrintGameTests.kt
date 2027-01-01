package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.BucketItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate

/** Play the same courses as the raw-template tests after a real Survival
 * print. The only manual step here is adding the pool and wheel water.
 * Device priming and gameplay stay in the original tests. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FixturePrintGameTests {
    internal fun GameTestHelper.build(name: String,items: Int,sources: Int) {
        val origin = absolutePos(BlockPos(0,1,0))
        printFromBarrels(name,origin,absolutePos(BlockPos(24,1,19)),items)
        val id = ResourceLocation.fromNamespaceAndPath("create_waterparked","structure/$name")
        val file = level.server.resourceManager.open(id).use {
            NbtIo.readCompressed(it,NbtAccounter.create(8L*1024*1024))
        }
        val palette = file.getList("palette",Tag.TAG_COMPOUND.toInt())
        val blocks = file.getList("blocks",Tag.TAG_COMPOUND.toInt())
        val bucket = Items.WATER_BUCKET as BucketItem
        val player = makeMockPlayer(GameType.SURVIVAL)
        var filled = 0
        for (i in blocks.indices) {
            val block = blocks.getCompound(i)
            val state = palette.getCompound(block.getInt("state"))
            val water = state.getString("Name") == "minecraft:water"
            val wet = state.getCompound("Properties").getString("waterlogged") == "true"
            if (!water && !wet) continue
            val pos = block.getList("pos",Tag.TAG_INT.toInt())
            val at = origin.offset(pos.getInt(0),pos.getInt(1),pos.getInt(2))
            if (!level.getFluidState(at).isSource) {
                val hit = BlockHitResult(Vec3.atBottomCenterOf(at),Direction.UP,at.below(),false)
                check(bucket.emptyContents(player,level,at,hit,ItemStack(bucket)) && level.getFluidState(at).isSource) {
                    "$name failed to fill $pos inside ${level.getBlockState(at)}"
                }
            }
            filled++
        }
        check(filled == sources) { "$name expected $sources water sources, found $filled" }
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 150,skyAccess = true)
    fun printDiveLoop(test: GameTestHelper) {
        test.build("dive_loop.nbt",125,36)
        DivingPlatformGameTests.oneBalloonKeepsTwoDivesRunning(test)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 250,skyAccess = true)
    fun printTwinDive(test: GameTestHelper) {
        test.build("twin_dive.nbt",524,76)
        TwinDiveGameTests.twinDivesFromPrintedTanks(test)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 340,skyAccess = true)
    fun printBallServe(test: GameTestHelper) {
        test.build("ball_serve.nbt",495,60)
        BallServePoolGameTests.serveAndReturnOneBallThroughThePrintedNet(test)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 490,skyAccess = true)
    fun printBallReturn(test: GameTestHelper) {
        test.build("ball_return.nbt",574,44)
        BallReturnGameTests.wheelhouseReturnsOneBall(test)
    }

    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 2030,skyAccess = true)
    fun printSplashGate(test: GameTestHelper) {
        test.build("splashgate.nbt",603,2)
        SplashGateGameTests.runSplashGate(test)
    }
}
