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
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class EntranceGameTests {
    private static final BlockPos LANE = new BlockPos(2, 2, 2);
    private static final String GATE = "brass_turnstile";
    private static final String FLAGS = "pool_pennants";

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("create_waterparked", path);
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(id(name)).orElseThrow();
    }

    private static BlockHitResult hit(BlockPos absolute, Direction side) {
        return new BlockHitResult(Vec3.atCenterOf(absolute).relative(side, .5), side, absolute, false);
    }

    private static void install(GameTestHelper test, BlockPos lane) {
        test.setBlock(lane.below(), Blocks.STONE);
        test.setBlock(lane, block(GATE).defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH));
    }

    private static void status(GameTestHelper test, BlockPos lane, int output) {
        var state = test.getBlockState(lane);
        var pos = test.absolutePos(lane);
        var level = test.getLevel();
        test.assertBlockProperty(lane, OPEN, output > 0);
        test.assertBlockProperty(lane, POWERED, output == 15);
        test.assertTrue(state.hasAnalogOutputSignal() && state.getAnalogOutputSignal(level, pos) == output,
                "Expected comparator output " + output + " from " + state);
        test.assertTrue(state.getCollisionShape(level, pos).isEmpty() == (output > 0), "Passage disagrees with indicator");
    }

    private static void present(GameTestHelper test, Player guest, InteractionHand hand, BlockPos lane) {
        var pass = BuiltInRegistries.ITEM.getOptional(id("waterpark_pass")).orElseThrow();
        var stack = new ItemStack(pass);
        guest.setItemInHand(hand, stack);
        var result = test.getBlockState(lane).useItemOn(stack, test.getLevel(), guest, hand, hit(test.absolutePos(lane), Direction.SOUTH));
        test.assertTrue(result.consumesAction() && stack.getCount() == 1 && guest.getItemInHand(hand) == stack,
                "Pass was ignored or consumed");
    }

    // The first layer of a schematic is one above the GameTest structure block.
    private static BlockPos court(int x, int y, int z) {
        return new BlockPos(x, y + 1, z);
    }

    @GameTest(template = "boardwalk")
    public static void exampleBoardwalk(GameTestHelper test) {
        var lever = court(7, 2, 4);
        var lamp = lever.below();
        var lanes = new BlockPos[]{lamp.west(), lamp.east()};
        test.runAfterDelay(10, () -> {
            int pieces = 0;
            for (var pos : BlockPos.betweenClosed(court(0, 0, 0), court(10, 6, 8)))
                if (!test.getBlockState(pos).isAir()) pieces++;
            test.assertTrue(pieces == 264, "Boardwalk has " + pieces + " pieces");
            for (int x = 5; x <= 9; x++) test.assertBlockPresent(block(FLAGS), court(x, 3, 4));
            for (var lane : lanes) {
                status(test, lane, 0);
                for (int z = 0; z < 9; z++) {
                    if (z != 4) test.assertBlockPresent(Blocks.AIR, court(lane.getX(), 1, z));
                    test.assertBlockPresent(Blocks.AIR, court(lane.getX(), 2, z));
                }
            }
            test.pullLever(lever);
            test.assertBlockProperty(lamp, LIT, true);
            for (var lane : lanes) status(test, lane, 15);
            test.pullLever(lever);
        });
        test.runAfterDelay(22, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            for (var lane : lanes) status(test, lane, 0);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void reusablePass(GameTestHelper test) {
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var second = test.makeMockPlayer(GameType.SURVIVAL);
        var level = test.getLevel();
        var hit = hit(test.absolutePos(LANE), Direction.SOUTH);
        var other = LANE.north();
        install(test, LANE);
        install(test, other);
        var closed = test.getBlockState(LANE);
        closed.useWithoutItem(level, guest, hit);
        var paper = new ItemStack(Items.PAPER);
        guest.setItemInHand(MAIN_HAND, paper);
        test.assertTrue(!closed.useItemOn(paper, level, guest, MAIN_HAND, hit).consumesAction(), "Paper worked as a pass");
        status(test, LANE, 0);

        guest.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        present(test, guest, OFF_HAND, LANE);
        var pass = guest.getOffhandItem().getItem();
        test.assertTrue(guest.getCooldowns().isOnCooldown(pass), "Missing pass cooldown");
        test.assertTrue(closed.useWithoutItem(level, guest, hit) == InteractionResult.PASS, "Main hand masked the off-hand pass");
        status(test, LANE, 8);
        present(test, guest, OFF_HAND, other);
        status(test, other, 0);
        second.setItemInHand(MAIN_HAND, new ItemStack(pass));
        closed.useItemOn(second.getMainHandItem(), level, second, MAIN_HAND, hit);
        present(test, second, MAIN_HAND, LANE);
        test.assertTrue(!second.getCooldowns().isOnCooldown(pass), "Already-open lane charged the second guest");
        present(test, second, MAIN_HAND, other);
        status(test, other, 8);

        // A short bypass during admission must leave the original 40-tick pass timer intact.
        test.setBlock(LANE.west(), Blocks.REDSTONE_BLOCK);
        status(test, LANE, 15);
        test.setBlock(LANE.west(), Blocks.AIR);
        test.runAfterDelay(20, () -> {
            status(test, LANE, 8);
            test.setBlock(other.east(), Blocks.REDSTONE_BLOCK);
        });
        test.runAfterDelay(43, () -> {
            status(test, LANE, 0);
            status(test, other, 15);
            test.setBlock(other.east(), Blocks.AIR);
        });
        test.runAfterDelay(55, () -> {
            status(test, other, 0);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void waitForClearLane(GameTestHelper test) {
        install(test, LANE);
        present(test, test.makeMockPlayer(GameType.SURVIVAL), MAIN_HAND, LANE);
        var piglet = test.spawnWithNoFreeWill(EntityType.PIG, LANE);
        piglet.setBaby(true);
        piglet.setNoAi(true);
        test.runAfterDelay(43, () -> {
            status(test, LANE, 8);
            piglet.discard();
            var cart = test.spawn(EntityType.MINECART, LANE);
            cart.setNoGravity(true);
            test.setBlock(LANE.east(), Blocks.REDSTONE_BLOCK);
            status(test, LANE, 15);
            test.setBlock(LANE.east(), Blocks.AIR);
            test.runAfterDelay(16, () -> {
                status(test, LANE, 8);
                cart.discard();
                test.spawnItem(Items.PAPER, Vec3.atCenterOf(LANE));
            });
        });
        test.runAfterDelay(72, () -> {
            status(test, LANE, 0);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void entranceFittings(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(LANE);
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var rail = block("brass_pool_railing");
        test.setBlock(LANE.west(), rail);
        test.setBlock(LANE.east(), rail);
        install(test, LANE);
        test.assertBlockProperty(LANE.west(), PipeBlock.EAST, true);
        test.assertBlockProperty(LANE.east(), PipeBlock.WEST, true);
        var gate = test.getBlockState(LANE);
        test.assertTrue(gate.is(BlockTags.FENCE_GATES) && gate.is(BlockTags.MINEABLE_WITH_PICKAXE), "Missing turnstile tags");
        guest.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        var use = new UseOnContext(guest, MAIN_HAND, hit(pos, Direction.UP));
        test.assertTrue(AllItems.WRENCH.get().useOn(use).consumesAction(), "Wrench did not turn the gate");
        test.assertBlockProperty(LANE, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(LANE.west(), PipeBlock.EAST, false);
        var wetGate = (SimpleWaterloggedBlock) block(GATE);
        test.assertTrue(wetGate.placeLiquid(level, pos, test.getBlockState(LANE), Fluids.WATER.getSource(false)), "Gate rejected water");
        test.setBlock(LANE.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, LANE);
        test.setBlock(LANE, Blocks.AIR);

        var flags = block(FLAGS);
        var post = block("brass_awning_post");
        test.setBlock(LANE.above(), post.defaultBlockState().setValue(AXIS, Direction.Axis.Z));
        var context = new BlockPlaceContext(guest, MAIN_HAND, new ItemStack(flags), hit(pos.above(), Direction.DOWN));
        var strip = flags.getStateForPlacement(context);
        test.assertTrue(strip != null && strip.getValue(HORIZONTAL_AXIS) == Direction.Axis.Z, "Pennants missed the ridge");
        test.setBlock(LANE, strip);
        test.assertTrue(strip.getCollisionShape(level, pos).isEmpty(), "Pennants blocked a guest");
        test.setBlock(LANE.above(), Blocks.STONE);
        test.assertTrue(AllItems.WRENCH.get().useOn(use).consumesAction(), "Could not turn pennants under ceiling");
        test.assertBlockProperty(LANE, HORIZONTAL_AXIS, Direction.Axis.X);
        var wetFlags = (SimpleWaterloggedBlock) flags;
        test.assertTrue(wetFlags.placeLiquid(level, pos, test.getBlockState(LANE), Fluids.WATER.getSource(false)), "Flags rejected water");
        test.setBlock(LANE.above(), post);
        test.assertBlockPresent(Blocks.WATER, LANE);
        test.assertItemEntityCountIs(flags.asItem(), LANE, 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void entranceTransforms(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(LANE);
        for (var name : new String[]{GATE, FLAGS, "waterpark_pass"})
            test.assertTrue(level.getRecipeManager().byKey(id(name)).isPresent(), "Missing recipe for " + name);
        for (var name : new String[]{GATE, FLAGS}) {
            for (var state : block(name).getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(copy == state && !state.hasBlockEntity(), "Schematic lost state " + state);
                for (var mirror : Mirror.values()) {
                    var turn = Rotation.CLOCKWISE_90;
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                    var moved = transform.apply(copy);
                    test.assertTrue(moved == state.mirror(mirror).rotate(level, pos, turn), "Create transform " + state);
                    if (name.equals(GATE)) {
                        var scanner = state.getValue(HORIZONTAL_FACING).getCounterClockWise();
                        var movedScanner = moved.getValue(HORIZONTAL_FACING).getCounterClockWise();
                        test.assertTrue(turn.rotate(mirror.mirror(scanner)) == movedScanner, "Scanner mirrored onto wrong side");
                    } else {
                        test.assertTrue(moved.getValue(HORIZONTAL_AXIS) != state.getValue(HORIZONTAL_AXIS), "Pennants did not turn");
                    }
                }
            }
        }
        // A schematic can paste a powered gate onto air or replace an existing closed gate.
        var open = block(GATE).defaultBlockState().setValue(OPEN, true);
        test.setBlock(LANE.below(), Blocks.STONE);
        test.setBlock(LANE, open.setValue(POWERED, true));
        var other = LANE.south();
        install(test, other);
        var meter = other.east();
        var probe = test.absolutePos(meter);
        test.setBlock(meter.below(), Blocks.STONE);
        test.setBlock(meter, Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST));
        test.setBlock(other, open);
        test.runAfterDelay(5, () -> {
            status(test, LANE, 0);
            status(test, other, 8);
            test.assertTrue(level.getSignal(probe, Direction.WEST) == 8, "Comparator missed guest entry");
            test.setBlock(other.west(), Blocks.REDSTONE_BLOCK);
        });
        test.runAfterDelay(10, () -> {
            test.assertTrue(level.getSignal(probe, Direction.WEST) == 15, "Comparator missed powered bypass");
            test.setBlock(other.west(), Blocks.AIR);
        });
        test.runAfterDelay(46, () -> {
            status(test, other, 0);
            test.assertTrue(level.getSignal(probe, Direction.WEST) == 0, "Comparator stayed latched");
            test.succeed();
        });
    }
}
