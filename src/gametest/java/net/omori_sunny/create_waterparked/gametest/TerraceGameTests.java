package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.PoolAwningBlock;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class TerraceGameTests {
    private static final BlockPos CENTER = new BlockPos(2, 2, 2);

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id)).orElseThrow();
    }

    private static void turn(GameTestHelper test, Player player, BlockPos pos) {
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        var result = AllItems.WRENCH.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        test.assertTrue(result.consumesAction(), "Could not wrench " + test.getLevel().getBlockState(pos));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    // Structure blocks sit one cell below the first layer of the loaded schematic.
    private static BlockPos gallery(int x, int y, int z) {
        return new BlockPos(x, y + 1, z);
    }

    @GameTest(template = "breakwater")
    public static void exampleBreakwater(GameTestHelper test) {
        var window = block("brass_pool_window");
        var grate = block("brass_walkway_grate");
        var lever = gallery(8, 8, 10);
        var lamp = gallery(8, 9, 10);
        test.runAfterDelay(15, () -> {
            int occupied = 0;
            int sources = 0;
            int panes = 0;
            for (var pos : BlockPos.betweenClosed(gallery(0, 0, 0), gallery(14, 9, 11))) {
                var state = test.getBlockState(pos);
                if (!state.isAir()) occupied++;
                if (state.getFluidState().isSourceOfType(Fluids.WATER)) sources++;
                if (!state.is(window)) continue;
                panes++;
                for (var side : Direction.values()) {
                    boolean joined = test.getBlockState(pos.relative(side)).is(window);
                    test.assertBlockProperty(pos, PipeBlock.PROPERTY_BY_DIRECTION.get(side), joined);
                }
            }
            test.assertTrue(occupied == 760 && panes == 122 && sources == 175,
                    "Breakwater has " + occupied + " pieces, " + panes + " windows and " + sources + " sources");
            for (var pos : BlockPos.betweenClosed(gallery(7, 1, 0), gallery(9, 3, 10)))
                test.assertBlockPresent(Blocks.AIR, pos);
            for (int x = 4; x <= 12; x++) {
                var bridge = gallery(x, 5, 5);
                test.assertBlockPresent(grate, bridge);
                test.assertBlockProperty(bridge, HALF, Half.TOP);
                test.assertBlockProperty(bridge, WATERLOGGED, true);
            }

            // The lever strongly powers its supporting lamp, retracting the pair of red panels.
            test.pullLever(lever);
            test.assertBlockProperty(lamp, LIT, true);
            for (int z : new int[]{9, 11}) {
                test.assertBlockPresent(block("red_pool_awning"), gallery(8, 9, z));
                test.assertBlockProperty(gallery(8, 9, z), POWERED, true);
                test.assertBlockProperty(gallery(7, 9, z), POWERED, false);
            }
            test.pullLever(lever);
        });
        test.runAfterDelay(25, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            for (int z : new int[]{9, 11}) test.assertBlockProperty(gallery(8, 9, z), POWERED, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void galleryWindow(GameTestHelper test) {
        var window = block("brass_pool_window");
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var pos = test.absolutePos(CENTER);
        test.setBlock(CENTER, window);
        for (var dir : Direction.values()) {
            var side = pos.relative(dir);
            var hit = new BlockHitResult(Vec3.atCenterOf(side), dir, side, false);
            var state = window.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(window), hit));
            test.assertTrue(state != null && state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(dir.getOpposite())),
                    "Missing window connection on placement " + dir);
            test.setBlock(CENTER.relative(dir), state);
            test.assertBlockProperty(CENTER, PipeBlock.PROPERTY_BY_DIRECTION.get(dir), true);
            test.assertTrue(test.getBlockState(CENTER).skipRendering(state, dir), "Unculled inner glass face " + dir);
        }
        for (var dir : Direction.values()) {
            test.setBlock(CENTER.relative(dir), Blocks.AIR);
            test.assertBlockProperty(CENTER, PipeBlock.PROPERTY_BY_DIRECTION.get(dir), false);
        }
        var source = CENTER.west();
        for (var side : new Direction[]{Direction.WEST, Direction.DOWN, Direction.NORTH, Direction.SOUTH})
            test.setBlock(source.relative(side), Blocks.STONE);
        test.setBlock(source, Blocks.WATER);
        test.runAfterDelay(10, () -> {
            var glass = test.getBlockState(CENTER);
            test.assertTrue(glass.is(window) && glass.getFluidState().isEmpty() && glass.isCollisionShapeFullBlock(test.getLevel(), pos),
                    "Viewing wall lost its seal");
            test.assertBlockPresent(Blocks.WATER, source);
            test.assertBlockPresent(Blocks.AIR, CENTER.east());
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void wetGrate(GameTestHelper test) {
        var grate = block("brass_walkway_grate");
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setYRot(0);
        var pos = test.absolutePos(CENTER);
        test.setBlock(CENTER.south(), Blocks.STONE);
        test.setBlock(CENTER, Blocks.WATER);
        for (var half : Half.values()) {
            var click = Vec3.atBottomCenterOf(pos).add(0, half == Half.TOP ? .75 : .25, .5);
            var hit = new BlockHitResult(click, Direction.NORTH, pos.south(), false);
            var state = grate.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(grate), hit));
            test.assertTrue(state != null && state.getValue(HALF) == half && state.getValue(HORIZONTAL_AXIS) == Direction.Axis.Z,
                    "Wrong slat axis or mounting half");
            var shape = state.getCollisionShape(level, pos).bounds();
            test.assertTrue(shape.getYsize() == 3 / 16. && shape.minY == (half == Half.TOP ? 13 / 16. : 0),
                    "Wrong walking surface");
            test.assertTrue(state.skipRendering(state, Direction.NORTH) && !state.skipRendering(state.cycle(HALF), Direction.NORTH),
                    "Grate culling hid an exposed rim");
            test.setBlock(CENTER, state);
            turn(test, player, pos);
            test.assertBlockProperty(CENTER, HORIZONTAL_AXIS, Direction.Axis.X);
            test.assertBlockProperty(CENTER, HALF, half);
            test.assertBlockProperty(CENTER, WATERLOGGED, true);
            var water = (SimpleWaterloggedBlock) grate;
            var bucket = water.pickupBlock(player, level, pos, test.getBlockState(CENTER));
            test.assertTrue(bucket.is(Items.WATER_BUCKET), "No water to recover from grate");
            test.assertTrue(water.placeLiquid(level, pos, test.getBlockState(CENTER), Fluids.WATER.getSource(false)), "Grate rejected water");
            level.destroyBlock(pos, false);
            test.assertBlockPresent(Blocks.WATER, CENTER);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void retractableShade(GameTestHelper test) {
        var awning = block("cyan_pool_awning");
        var post = block("brass_awning_post");
        var rolled = PoolAwningBlock.Companion.getROLLED();
        var pos = test.absolutePos(CENTER);
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        var edge = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0, .5), Direction.NORTH, pos.south(), false);
        // BlockPlaceContext snapshots replaceability. Build it after the support is in place.
        for (var axis : new Direction.Axis[]{Direction.Axis.Z, Direction.Axis.Y}) {
            test.setBlock(CENTER.south(), post.defaultBlockState().setValue(AXIS, axis));
            var attempt = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(awning), edge);
            test.assertTrue(attempt.getClickedPos().equals(pos), "Missed the support face");
            test.assertTrue(awning.getStateForPlacement(attempt) == null, "Mounted on the wrong post axis " + axis);
        }
        test.setBlock(CENTER.south(), post.defaultBlockState().setValue(AXIS, Direction.Axis.X));
        var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(awning), edge);
        test.assertTrue(context.getClickedPos().equals(pos), "Missed the ridge face");
        var open = awning.getStateForPlacement(context);
        test.assertTrue(open != null && open.getValue(HORIZONTAL_FACING) == Direction.NORTH, "Ridge rejected shade");
        test.setBlock(CENTER, open);
        test.assertTrue(!open.propagatesSkylightDown(level, pos) && open.getLightBlock(level, pos) > 0, "Fabric gives no shade");
        test.assertTrue(open.useWithoutItem(level, player, hit).consumesAction(), "Could not retract shade");
        var folded = test.getBlockState(CENTER);
        test.assertTrue(folded.getValue(rolled) && folded.propagatesSkylightDown(level, pos), "Folded canopy still shades the deck");
        for (boolean manual : new boolean[]{true, false}) {
            if (!manual) test.getBlockState(CENTER).useWithoutItem(level, player, hit);
            test.setBlock(CENTER.east(), Blocks.REDSTONE_BLOCK);
            var powered = test.getBlockState(CENTER);
            test.assertTrue(powered.getValue(POWERED) && powered.propagatesSkylightDown(level, pos), "Power did not retract canopy");
            test.assertTrue(powered.useWithoutItem(level, player, hit) == InteractionResult.PASS, "Manual input overrode power");
            test.setBlock(CENTER.east(), Blocks.AIR);
            test.assertBlockProperty(CENTER, POWERED, false);
            test.assertBlockProperty(CENTER, rolled, manual);
            test.assertTrue(test.getBlockState(CENTER).propagatesSkylightDown(level, pos) == manual, "Lost manual shade setting");
        }
        var wet = (SimpleWaterloggedBlock) awning;
        test.assertTrue(wet.placeLiquid(level, pos, test.getBlockState(CENTER), Fluids.WATER.getSource(false)), "Shade rejected water");
        turn(test, player, pos.south());
        test.assertBlockPresent(Blocks.WATER, CENTER);
        test.assertItemEntityCountIs(awning.asItem(), CENTER, 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void terraceTransforms(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var level = test.getLevel();
        for (var id : new String[]{"brass_pool_window", "brass_awning_post", "brass_walkway_grate",
                "red_pool_awning", "cyan_pool_awning", "yellow_pool_awning"}) {
            var piece = block(id);
            test.assertTrue(level.getRecipeManager().byKey(BuiltInRegistries.BLOCK.getKey(piece)).isPresent(), "Missing recipe for " + id);
            for (var state : piece.getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(copy == state && !state.hasBlockEntity(), "Schematic lost state " + state);
                var turned = state.rotate(level, pos, Rotation.CLOCKWISE_90);
                test.assertTrue(turned.rotate(level, pos, Rotation.COUNTERCLOCKWISE_90) == state, "Irreversible rotation " + state);
                for (var mirror : Mirror.values()) {
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_90, mirror);
                    var moved = transform.apply(copy);
                    test.assertTrue(moved == state.mirror(mirror).rotate(level, pos, Rotation.CLOCKWISE_90), "Create transform " + state);
                    if (state.hasProperty(PipeBlock.NORTH)) {
                        for (var side : Direction.values()) {
                            var rotated = Rotation.CLOCKWISE_90.rotate(mirror.mirror(side));
                            test.assertTrue(moved.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(rotated)) ==
                                    state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side)), "Rotated glass seam " + side);
                        }
                    }
                }
            }
        }
        test.succeed();
    }
}
