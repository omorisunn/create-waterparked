package net.omori_sunny.create_waterparked.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassScoreboardBlockEntity;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class WaterfrontGameTests {
    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(x, y + 1, z);
    }

    /** Sweep a standing player between tile centers and make sure the paving never ends. */
    private static void path(GameTestHelper test, int x, int z, int toX, int toZ) {
        var level = test.getLevel();
        var from = test.absolutePos(at(x, 1, z));
        var end = test.absolutePos(at(toX, 1, toZ));
        var min = BlockPos.min(from, end);
        var max = BlockPos.max(from, end);
        var aisle = new AABB(min.getX() + .2, min.getY(), min.getZ() + .2,
                max.getX() + .8, max.getY() + 1.8, max.getZ() + .8);
        test.assertTrue(!level.getBlockCollisions(null, aisle).iterator().hasNext(),
                "Obstructed path from " + x + "," + z + " to " + toX + "," + toZ);
        for (var floor : BlockPos.betweenClosed(min.below(), max.below())) {
            var state = level.getBlockState(floor);
            var shape = state.getCollisionShape(level, floor);
            test.assertTrue(!shape.isEmpty() && shape.max(Direction.Axis.Y) >= .5 && state.getFluidState().isEmpty(),
                    "Missing paving at " + floor);
        }
    }

    @GameTest(template = "waterfront", batch = "waterfront", timeoutTicks = 180)
    public static void waterfront(GameTestHelper test) {
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var level = test.getLevel();
        var stopwatch = BuiltInRegistries.ITEM.getOptional(
                ResourceLocation.fromNamespaceAndPath("create_waterparked", "brass_stopwatch")).orElseThrow();
        var raceStart = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(
                ResourceLocation.fromNamespaceAndPath("create_waterparked", "race_start")).orElseThrow();
        var entrance = at(32, 2, 25);
        var curtain = at(50, 1, 27);
        test.runAfterDelay(20, () -> {
            for (int z : new int[]{9, 13}) {
                var board = at(40, 4, z);
                test.assertBlockProperty(board, HORIZONTAL_FACING, Direction.WEST);
                test.assertBlockProperty(board, WATERLOGGED, false);
                test.assertBlockProperty(board.below(), LIT, false);
                test.assertTrue(test.getBlockEntity(board) instanceof BrassScoreboardBlockEntity display &&
                        display.getCard() == null, "Pre-filled or missing board at " + board);
            }
            test.pullLever(entrance);
            path(test, 31, 26, 31, 22);
            path(test, 31, 22, 38, 22);
            path(test, 38, 22, 38, 24);
            path(test, 38, 24, 46, 24);
            path(test, 46, 24, 46, 25);
            path(test, 46, 25, 56, 25);
            for (int x : new int[]{50, 56}) path(test, x, 25, x, 30);
            path(test, 50, 25, 50, 21);
            path(test, 50, 21, 48, 21);
            path(test, 48, 21, 48, 18);
            path(test, 48, 18, 43, 18);
            path(test, 43, 18, 43, 20);
            path(test, 43, 20, 31, 20);
            test.pullLever(entrance);
            test.useBlock(curtain, guest, new BlockHitResult(Vec3.atCenterOf(test.absolutePos(curtain)),
                    Direction.NORTH, test.absolutePos(curtain), false));

            // Simulate the two endpoints of an actual timed swim in the northern lane.
            var start = at(24, 3, 9);
            var feet = Vec3.atBottomCenterOf(test.absolutePos(start.above()));
            guest.setPos(feet);
            guest.setOnGround(true);
            guest.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(stopwatch));
            var hit = new BlockHitResult(feet, Direction.UP, test.absolutePos(start), false);
            test.assertTrue(test.getBlockState(start).useWithoutItem(level, guest, hit).consumesAction(), "Launch failed");
            test.assertTrue(guest.getOffhandItem().has(raceStart), "Stopwatch did not record the lane start");
        });
        test.runAfterDelay(48, () -> {
            var end = at(39, 2, 9);
            var pad = test.absolutePos(end);
            // A mock player does not tick with the level. Advance the watch cooldown for the elapsed lap.
            for (int tick = 20; tick < 48; tick++) guest.getCooldowns().tick();
            guest.setPos(Vec3.atBottomCenterOf(pad).add(.36, .0, .0));
            test.getBlockState(end).entityInside(level, pad, guest);
            test.assertTrue(!guest.getOffhandItem().has(raceStart), "Finish pad missed the running watch");
            var north = (BrassScoreboardBlockEntity) test.getBlockEntity(at(40, 4, 9));
            var south = (BrassScoreboardBlockEntity) test.getBlockEntity(at(40, 4, 13));
            var result = north.getCard();
            test.assertTrue(result != null && result.getLength() == 15 && result.getRows().size() == 1,
                    "North board missed the 15 m swim");
            test.assertTrue(south.getCard() == null, "Swim leaked into the other lane");
            test.assertBlockProperty(at(47, 1, 27), LIT, true);
            test.assertBlockProperty(at(59, 1, 27), LIT, false);
        });
        test.runAfterDelay(100, () -> {
            int sources = 0, built = 0;
            for (var pos : BlockPos.betweenClosed(at(0, 0, 0), at(59, 13, 35))) {
                var state = test.getBlockState(pos);
                if (!state.isAir() && !state.is(Blocks.WATER)) built++;
                if (state.getFluidState().isSourceOfType(Fluids.WATER)) sources++;
            }
            test.assertTrue(built == 3836 && sources == 444, "Waterfront has " + built + " pieces and " + sources + " sources");
            test.succeed();
        });
    }
}
