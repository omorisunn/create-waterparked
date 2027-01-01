package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.food.BrassIceShaverBlockEntity;
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardEntity;
import net.omori_sunny.create_waterparked.content.pool.DirectoryArrow;
import net.omori_sunny.create_waterparked.content.pool.ParkDestination;

import java.util.HashSet;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import static net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardBlock.Companion;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class LilyWalkGameTests {
    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(x, y + 1, z); // GameTest places the first row one block above its origin.
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create_waterparked", name));
    }

    private static void materials(GameTestHelper test) {
        var world = test.getLevel();
        var checked = new HashSet<BlockState>();
        var boards = block("brass_directory_board");
        var benches = block("slatted_pool_bench");
        var lamps = block("floating_lotus_lantern");
        int pieces = 0, springs = 0, signs = 0, seats = 0, flowers = 0;
        var min = at(0, 0, 0);
        var max = at(50, 14, 19);
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var state = test.getBlockState(pos);
            if (state.isAir()) {
                boolean stair = pos.getZ() >= 18 && (Math.abs(pos.getX() - 9) <= 1
                        || Math.abs(pos.getX() - 27) <= 1 || Math.abs(pos.getX() - 43) <= 1);
                if (pos.getY() <= 3 && !(stair && pos.getY() > 20 - pos.getZ()))
                    test.fail("Missing footing", pos);
                continue;
            }
            if (state.getFluidState().isSourceOfType(Fluids.WATER)) springs++;
            if (state.is(Blocks.WATER)) continue;
            var abs = test.absolutePos(pos);
            if (!state.canSurvive(world, abs)) test.fail("Unsupported " + state, pos);
            if (state.hasBlockEntity() || checked.add(state)) {
                var cost = ItemRequirement.of(state, state.hasBlockEntity() ? world.getBlockEntity(abs) : null);
                if (cost.isInvalid() || cost.isEmpty() || cost.getRequiredItems().size() != 1)
                    test.fail("Unprintable " + state, pos);
                var stack = cost.getRequiredItems().getFirst().stack;
                if (!stack.is(state.getBlock().asItem()) || stack.getCount() != 1)
                    test.fail("Unexpected cost for " + state, pos);
            }
            if (state.is(boards)) signs++;
            if (state.is(benches)) seats++;
            if (state.is(lamps)) flowers++;
            pieces++;
        }
        test.assertTrue(pieces == 3893 && springs == 168, "Found " + pieces + " pieces and " + springs + " sources");
        test.assertTrue(seats == 20 && signs == 11 && flowers == 18, "Missing park furniture");
        var bounds = AABB.encapsulatingFullBlocks(test.absolutePos(min), test.absolutePos(max));
        test.assertTrue(world.getEntitiesOfClass(ItemEntity.class, bounds).isEmpty(), "Fixtures dropped after printing");
    }

    // Sweep a 0.6 by 1.8 player across the continuous area between all these tile centers.
    private static void path(GameTestHelper test, int x1, int x2, int z1, int z2, int y) {
        var world = test.getLevel();
        var a = test.absolutePos(at(x1, y, z1));
        var b = test.absolutePos(at(x2, y, z2));
        for (var tile : BlockPos.betweenClosed(a, b))
            if (!world.getBlockState(tile).isFaceSturdy(world, tile, Direction.UP))
                test.fail("Gap in path", test.relativePos(tile));
        var from = Vec3.atBottomCenterOf(a.above());
        var to = Vec3.atBottomCenterOf(b.above()).add(0, 1.8, 0);
        test.assertTrue(world.noCollision(new AABB(from, to).inflate(.3, 0, .3)), "Blocked walk from " + a + " to " + b);
    }

    private static void stairs(GameTestHelper test, int center, int z, int y) {
        for (int step = 0; step < 3; step++) for (int x = center - 1; x <= center + 1; x++) {
            var pos = at(x, y + step, z - step);
            test.assertBlockPresent(block("white_pool_tile_stairs"), pos);
            test.assertBlockProperty(pos, HORIZONTAL_FACING, Direction.NORTH);
            for (int i = 1; i <= 3; i++) test.assertBlockPresent(Blocks.AIR, pos.above(i));
        }
    }

    private static void board(GameTestHelper test, BlockPos pos, ParkDestination icon, DirectoryArrow arrow, DyeColor enamel) {
        test.assertBlockProperty(pos, Companion.getDESTINATION(), icon);
        test.assertBlockProperty(pos, Companion.getARROW(), arrow);
        BrassDirectoryBoardEntity sign = test.getBlockEntity(pos);
        test.assertTrue(sign.getEnamel() == enamel, "Wrong enamel at " + pos);
    }

    private static void route(GameTestHelper test) {
        for (int x : new int[]{9, 27, 43}) stairs(test, x, 19, 0);
        stairs(test, 27, 5, 3);
        path(test, 26, 28, 6, 16, 2);
        path(test, 26, 28, 1, 2, 5);
        path(test, 13, 50, 8, 10, 2);
        path(test, 42, 44, 8, 16, 2);
        path(test, 8, 10, 16, 16, 2);
        path(test, 8, 10, 1, 10, 2);
        board(test, at(26, 6, 12), ParkDestination.POOL, DirectoryArrow.LEFT, DyeColor.CYAN);
        board(test, at(27, 6, 12), ParkDestination.STAIRS, DirectoryArrow.UP, DyeColor.BLUE);
        board(test, at(28, 6, 12), ParkDestination.FOOD, DirectoryArrow.RIGHT, DyeColor.YELLOW);
        board(test, at(41, 4, 11), ParkDestination.POOL, DirectoryArrow.LEFT, DyeColor.CYAN);
        board(test, at(45, 4, 11), ParkDestination.FOOD, DirectoryArrow.UP, DyeColor.YELLOW);
        for (int x : new int[]{4, 9, 14}) for (int z : new int[]{11, 15}) {
            var head = at(x, 2, z);
            var out = z == 11 ? Direction.NORTH : Direction.SOUTH;
            for (var ladder : new BlockPos[]{head, head.below()}) {
                test.assertBlockPresent(block("brass_pool_ladder"), ladder);
                test.assertBlockProperty(ladder, WATERLOGGED, true);
                test.assertBlockProperty(ladder, HORIZONTAL_FACING, out.getOpposite());
            }
            test.assertBlockPresent(block("yellow_pool_tiles"), head.relative(out));
            for (int i = 1; i <= 2; i++) {
                test.assertBlockPresent(Blocks.AIR, head.above(i));
                test.assertBlockPresent(Blocks.AIR, head.relative(out).above(i));
            }
        }
        for (var pos : BlockPos.betweenClosed(at(2, 1, 12), at(16, 2, 14)))
            test.assertBlockPresent(Blocks.WATER, pos);
    }

    @GameTest(template = "lily_walk", batch = "lily_walk")
    public static void threeStops(GameTestHelper test) {
        test.runAfterDelay(16, () -> {
            route(test);
            for (int x : new int[]{39, 43, 47}) {
                var machine = at(x, 4, 7);
                test.assertBlockPresent(block("brass_ice_shaver"), machine);
                test.assertBlockProperty(machine, HORIZONTAL_FACING, Direction.SOUTH);
                test.assertBlockPresent(AllBlocks.HAND_CRANK.get(), machine.east());
                test.assertBlockProperty(machine.east(), FACING, Direction.EAST);
                var guest = test.makeMockPlayer(GameType.SURVIVAL);
                guest.setPos(Vec3.atBottomCenterOf(test.absolutePos(machine.south().below())));
                for (var part : new BlockPos[]{machine, machine.east()})
                    test.assertTrue(guest.canInteractWithBlock(test.absolutePos(part), 0), "Out of reach " + part);
                test.useBlock(machine.east(), guest);
            }
        });
        test.runAfterDelay(20, () -> {
            for (int x : new int[]{39, 43, 47}) {
                BrassIceShaverBlockEntity shaver = test.getBlockEntity(at(x, 4, 7));
                test.assertTrue(shaver.getEmpty() && Math.abs(shaver.getSpeed()) == 32, "Disconnected shaver at " + x);
            }
        });
        test.runAfterDelay(48, () -> {
            materials(test);
            test.succeed();
        });
    }
}
