package net.omori_sunny.create_waterparked.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class PoolGameTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("create_waterparked", path);
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(id(name)).orElseThrow();
    }

    // GameTestHelper measures from the structure block one block beneath the schematic.
    private static BlockPos deck(int x, int y, int z) {
        return new BlockPos(x, y + 1, z);
    }

    @GameTest(template = "lookout")
    public static void exampleLookout(GameTestHelper test) {
        var lamp = deck(3, 8, 0);
        var lever = deck(3, 8, 1);
        var button = deck(4, 6, 4);
        var bell = deck(5, 6, 4);
        test.runAfterDelay(5, () -> {
            int occupied = 0;
            for (var pos : BlockPos.betweenClosed(deck(0, 0, 0), deck(6, 13, 6)))
                if (!test.getBlockState(pos).isAir()) occupied++;
            test.assertTrue(occupied == 205, "Expected 205 lookout pieces, got " + occupied);
            for (int y = 1; y <= 5; y++)
                test.assertBlockPresent(block("brass_pool_ladder"), deck(3, y, 5));
            test.assertBlockPresent(Blocks.AIR, deck(3, 6, 5));
            test.assertBlockPresent(block("brass_pool_sign"), deck(3, 5, 0));
            test.assertBlockProperty(lamp, BlockStateProperties.LIT, false);
            test.pullLever(lever);
            test.assertBlockProperty(lamp, BlockStateProperties.LIT, true);
            test.assertBlockProperty(bell, BlockStateProperties.NOTEBLOCK_INSTRUMENT, NoteBlockInstrument.BELL);
            test.pressButton(button);
            test.assertBlockProperty(bell, BlockStateProperties.POWERED, true);
            test.pullLever(lever);
        });
        test.runAfterDelay(30, () -> {
            test.assertBlockProperty(lamp, BlockStateProperties.LIT, false);
            test.assertBlockProperty(bell, BlockStateProperties.POWERED, false);
            test.succeed();
        });
    }

    @GameTest(template = "tideway")
    public static void examplePool(GameTestHelper test) {
        // Load the actual downloadable schematic. Let unsupported fittings and any leaks
        // settle before checking that the two lanes are still complete.
        test.runAfterDelay(15, () -> {
            int pieces = 0;
            int water = 0;
            for (var pos : BlockPos.betweenClosed(deck(0, 0, 0), deck(20, 6, 15))) {
                var state = test.getBlockState(pos);
                if (!state.isAir()) pieces++;
                if (state.getFluidState().isSourceOfType(Fluids.WATER)) water++;
            }
            for (int x = 3; x <= 17; x++) {
                var pos = deck(x, 3, 6);
                test.assertBlockPresent(block("floating_lane_rope"), pos);
                test.assertBlockProperty(pos, BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X);
            }
            for (int z : new int[]{4, 8}) {
                var start = deck(2, 3, z);
                var end = deck(17, 2, z);
                test.assertBlockPresent(block("brass_starting_block"), start);
                test.assertBlockProperty(start, BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
                test.assertBlockPresent(block("brass_finish_pad"), end);
                test.assertBlockProperty(end, BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
                test.assertBlockProperty(end, BlockStateProperties.WATERLOGGED, true);
                test.assertBlockPresent(block("brass_signal_lamp"), end.above().east());
                test.assertBlockProperty(end.above().east(), BlockStateProperties.LIT, false);
                for (int x = 2; x < 7; x++) for (int y = 4; y <= 6; y++)
                    test.assertBlockPresent(Blocks.AIR, deck(x, y, z));
            }
            for (int z : new int[]{3, 9}) for (int y : new int[]{1, 2})
                test.assertBlockPresent(block("brass_pool_ladder"), deck(17, y, z));
            for (var pos : java.util.List.of(deck(6, 4, 12), deck(14, 4, 12),
                    deck(0, 4, 6), deck(20, 4, 6))) test.assertBlockPresent(block("brass_pool_sign"), pos);
            test.assertTrue(pieces == 1016, "Expected 1016 occupied cells, got " + pieces);
            test.assertTrue(water == 210, "Expected 210 water sources, got " + water);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void tileFamilies(GameTestHelper test) {
        var level = test.getLevel();
        var pos = new BlockPos(2, 1, 2);
        for (DyeColor color : DyeColor.values()) {
            String prefix = color.getSerializedName() + "_pool_tile";
            for (String suffix : new String[]{"s", "_slab", "_stairs"}) {
                String path = prefix + suffix;
                var block = block(path);
                var state = block.defaultBlockState();
                test.assertTrue(block.asItem() != Items.AIR, "Missing item " + path);
                test.assertTrue(state.is(BlockTags.MINEABLE_WITH_PICKAXE), "Missing tool tag " + path);
                test.assertTrue(level.getRecipeManager().byKey(id(path)).isPresent(), "Missing recipe " + path);
                test.assertTrue(level.getRecipeManager().byKey(id(path + "_from_stonecutting")).isPresent(),
                        "Missing stonecutting recipe " + path);
                if (!suffix.equals("s")) {
                    var wet = state.setValue(BlockStateProperties.WATERLOGGED, true);
                    test.setBlock(pos, wet);
                    test.assertTrue(test.getBlockState(pos).getFluidState().is(Fluids.WATER), "Dry " + path);
                }
            }
            var slab = block(prefix + "_slab").defaultBlockState()
                    .setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE);
            var drops = Block.getDrops(slab, level, test.absolutePos(pos), null, null, new ItemStack(Items.DIAMOND_PICKAXE));
            test.assertTrue(drops.size() == 1 && drops.getFirst().getCount() == 2 &&
                    drops.getFirst().is(slab.getBlock().asItem()), "Incorrect double slab loot " + color);
        }
        for (String gear : new String[]{"brass_depth_gauge", "rescue_ring"}) {
            test.assertTrue(BuiltInRegistries.ITEM.containsKey(id(gear)), "Missing item " + gear);
            test.assertTrue(level.getRecipeManager().byKey(id(gear)).isPresent(), "Missing recipe " + gear);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void signalLamp(GameTestHelper test) {
        var lamp = new BlockPos(2, 1, 2);
        test.setBlock(lamp, block("brass_signal_lamp"));
        test.assertBlockProperty(lamp, BlockStateProperties.LIT, false);
        test.setBlock(lamp.east(), Blocks.REDSTONE_BLOCK);
        test.assertBlockProperty(lamp, BlockStateProperties.LIT, true);
        test.setBlock(lamp.east(), Blocks.AIR);
        test.runAfterDelay(6, () -> {
            test.assertBlockProperty(lamp, BlockStateProperties.LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void raceStart(GameTestHelper test) {
        var level = test.getLevel();
        var pos = new BlockPos(1, 1, 2);
        var absolute = test.absolutePos(pos);
        var platform = block("brass_starting_block").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        test.setBlock(pos, platform);
        test.setBlock(pos.north(), block("brass_signal_lamp"));

        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var spectator = test.makeMockPlayer(GameType.SPECTATOR);
        var feet = Vec3.atBottomCenterOf(absolute.above());
        var hit = new BlockHitResult(feet, Direction.UP, absolute, false);
        player.setPos(feet);
        player.setOnGround(true);
        spectator.setPos(feet);
        spectator.setOnGround(true);
        test.assertTrue(platform.useWithoutItem(level, spectator, hit) == InteractionResult.PASS, "Launched spectator");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        test.assertTrue(platform.useWithoutItem(level, player, hit) == InteractionResult.PASS, "Launched with held item");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setOnGround(false);
        test.assertTrue(platform.useWithoutItem(level, player, hit) == InteractionResult.PASS, "Launched airborne player");
        player.setOnGround(true);
        test.setBlock(pos.above(3), Blocks.STONE);
        test.assertTrue(platform.useWithoutItem(level, player, hit) == InteractionResult.FAIL, "Ignored a low ceiling");
        test.assertTrue(player.getDeltaMovement().lengthSqr() == 0, "A rejected start gave the player speed");
        test.assertBlockProperty(pos, BlockStateProperties.TRIGGERED, false);
        test.setBlock(pos.above(3), Blocks.AIR);

        test.assertTrue(platform.useWithoutItem(level, player, hit).consumesAction(), "Clear launch rejected");
        var impulse = player.getDeltaMovement();
        test.assertTrue(impulse.x > 0.7 && impulse.y > 0.5 && impulse.z == 0 && player.hurtMarked,
                "Unexpected launch velocity " + impulse);
        test.assertBlockProperty(pos, BlockStateProperties.TRIGGERED, true);
        test.assertBlockProperty(pos.north(), BlockStateProperties.LIT, true);
        var active = test.getBlockState(pos);
        test.assertTrue(active.getSignal(level, absolute, Direction.NORTH) == 15, "Launch did not send signal");
        test.assertTrue(active.useWithoutItem(level, player, hit) == InteractionResult.FAIL, "Double launch");
        test.runAfterDelay(8, () -> test.assertBlockProperty(pos, BlockStateProperties.TRIGGERED, true));
        test.runAfterDelay(12, () -> test.assertBlockProperty(pos, BlockStateProperties.TRIGGERED, false));
        test.runAfterDelay(16, () -> {
            test.assertBlockProperty(pos.north(), BlockStateProperties.LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void laneCorners(GameTestHelper test) {
        var facing = BlockStateProperties.HORIZONTAL_FACING;
        var corner = block("lane_corner_tiles").defaultBlockState();
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            var state = corner.setValue(facing, dir);
            test.assertTrue(state.rotate(Rotation.CLOCKWISE_90).getValue(facing) == dir.getClockWise(),
                    "Corner did not turn clockwise");
            for (Mirror mirror : Mirror.values()) {
                var reflected = state.mirror(mirror);
                var after = reflected.getValue(facing);
                var expected = java.util.Set.of(mirror.mirror(dir.getOpposite()), mirror.mirror(dir.getClockWise()));
                test.assertTrue(expected.equals(java.util.Set.of(after.getOpposite(), after.getClockWise())),
                        "Reflection moved a connection to the wrong side");
                test.assertTrue(reflected.mirror(mirror) == state, "Double mirror changed the corner");
            }
        }
        test.succeed();
    }
}
