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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassTowelRailBlock;
import net.omori_sunny.create_waterparked.content.pool.ChangingCurtainBlock;
import net.omori_sunny.create_waterparked.content.pool.ChangingPartitionBlock;

import java.util.List;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.DoorBlock.FACING;
import static net.minecraft.world.level.block.DoorBlock.HALF;
import static net.minecraft.world.level.block.DoorBlock.HINGE;
import static net.minecraft.world.level.block.DoorBlock.OPEN;
import static net.minecraft.world.level.block.DoorBlock.POWERED;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class CabanaGameTests {
    private static final BlockPos CENTER = new BlockPos(2, 2, 2);
    private static final String PANEL = "brass_changing_partition";
    private static final String RAIL = "brass_towel_rail";
    private static final String RED = "red_changing_curtain";
    private static final String CYAN = "cyan_changing_curtain";
    private static final String YELLOW = "yellow_changing_curtain";

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", name)).orElseThrow();
    }

    private static BlockHitResult hit(GameTestHelper test, BlockPos pos, Direction face) {
        var actual = test.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(actual).relative(face, .5), face, actual, false);
    }

    private static void use(GameTestHelper test, BlockPos pos, Player guest, Direction side) {
        test.useBlock(pos, guest, hit(test, pos, side));
    }

    private static Player hang(GameTestHelper test, BlockPos center, String id) {
        var visitor = test.makeMockPlayer(GameType.SURVIVAL);
        visitor.setYRot(180);
        var cloth = block(id);
        test.setBlock(center.below(), Blocks.STONE);
        test.assertTrue(cloth.asItem() instanceof DoubleHighBlockItem, "Curtain lacks two-block placement item");
        var stack = new ItemStack(cloth);
        visitor.setItemInHand(MAIN_HAND, stack);
        var context = new UseOnContext(visitor, MAIN_HAND, hit(test, center.below(), Direction.UP));
        test.assertTrue(cloth.asItem().useOn(context).consumesAction(), "Could not hang curtain");
        test.assertTrue(stack.isEmpty(), "Hanging a curtain should consume one item");
        visitor.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        test.assertBlockPresent(cloth, center);
        test.assertBlockPresent(cloth, center.above());
        return visitor;
    }

    private static void checkPair(GameTestHelper test, BlockPos center, boolean open, boolean powered) {
        var bottom = test.getBlockState(center);
        var top = test.getBlockState(center.above());
        test.assertTrue(bottom.getBlock() instanceof ChangingCurtainBlock && bottom.is(BlockTags.DOORS), "Curtain was replaced");
        test.assertTrue(bottom.getValue(HALF) == DoubleBlockHalf.LOWER && top == bottom.setValue(HALF, DoubleBlockHalf.UPPER),
                "Mismatched curtain halves at " + center);
        for (var half : List.of(center, center.above())) {
            var state = test.getBlockState(half);
            var pos = test.absolutePos(half);
            var level = test.getLevel();
            test.assertBlockProperty(half, OPEN, open);
            test.assertBlockProperty(half, POWERED, powered);
            test.assertTrue(state.hasAnalogOutputSignal() && state.getAnalogOutputSignal(level, pos) == (open ? 0 : 15),
                    "Bad privacy signal");
            test.assertTrue(state.getCollisionShape(level, pos).isEmpty() && !state.getShape(level, pos).isEmpty(),
                    "Curtain blocks movement or cannot be clicked");
        }
    }

    @GameTest(template = "pool_test")
    public static void drawAndRecover(GameTestHelper test) {
        var player = hang(test, CENTER, RED);
        checkPair(test, CENTER, false, false);
        var first = test.getBlockState(CENTER).getValue(HINGE);
        use(test, CENTER.above(), player, Direction.SOUTH);
        checkPair(test, CENTER, true, false);
        use(test, CENTER, test.makeMockPlayer(GameType.SPECTATOR), Direction.NORTH);
        checkPair(test, CENTER, true, false);
        var wrench = AllItems.WRENCH.get();
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        var ctx = new UseOnContext(player, MAIN_HAND, hit(test, CENTER.above(), Direction.NORTH));
        test.assertTrue(wrench.useOn(ctx).consumesAction(), "Cannot swap curtain end");
        checkPair(test, CENTER, true, false);
        test.assertTrue(test.getBlockState(CENTER).getValue(HINGE) != first, "Gathered end did not swap");
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        use(test, CENTER, player, Direction.NORTH);
        checkPair(test, CENTER, false, false);
        player.setShiftKeyDown(true);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.assertTrue(wrench.useOn(ctx).consumesAction(), "Top-half pickup failed");
        test.assertBlockPresent(Blocks.AIR, CENTER);
        test.assertBlockPresent(Blocks.AIR, CENTER.above());
        test.assertTrue(player.getInventory().countItem(block(RED).asItem()) == 1, "Wrench did not recover a single curtain");
        test.assertItemEntityCountIs(block(RED).asItem(), CENTER, 2, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void changingRoomSignal(GameTestHelper test) {
        var guest = hang(test, CENTER, CYAN);
        var bottom = CENTER.south();
        var top = CENTER.above().north();
        for (var p : List.of(bottom, top)) {
            var direction = p.equals(bottom) ? Direction.NORTH : Direction.SOUTH;
            test.setBlock(p.below(), Blocks.STONE);
            test.setBlock(p.relative(direction.getOpposite()), Blocks.REDSTONE_LAMP);
            var comparator = Blocks.COMPARATOR.defaultBlockState().setValue(FACING, direction);
            test.setBlock(p, comparator);
            Blocks.COMPARATOR.setPlacedBy(test.getLevel(), test.absolutePos(p), comparator, guest, new ItemStack(Blocks.COMPARATOR));
        }
        test.runAtTickTime(8, () -> {
            checkPair(test, CENTER, false, false);
            test.assertBlockProperty(bottom.south(), LIT, true);
            test.assertBlockProperty(top.north(), LIT, true);
            use(test, CENTER.above(), guest, Direction.WEST);
            checkPair(test, CENTER, true, false);
        });
        test.runAtTickTime(18, () -> {
            test.assertBlockProperty(bottom.south(), LIT, false);
            test.assertBlockProperty(top.north(), LIT, false);
            use(test, CENTER, guest, Direction.WEST);
            test.setBlock(CENTER.above().east(), Blocks.REDSTONE_BLOCK);
            checkPair(test, CENTER, true, true);
            use(test, CENTER, guest, Direction.WEST);
            checkPair(test, CENTER, true, true);
            test.setBlock(CENTER.above().east(), Blocks.AIR);
            checkPair(test, CENTER, false, false);
        });
        test.runAtTickTime(27, () -> {
            test.assertBlockProperty(bottom.south(), LIT, true);
            test.assertBlockProperty(top.north(), LIT, true);
            test.setBlock(CENTER, test.getBlockState(CENTER).setValue(POWERED, true).setValue(OPEN, true));
        });
        test.runAtTickTime(30, () -> {
            checkPair(test, CENTER, false, false);
            test.getLevel().destroyBlock(test.absolutePos(CENTER.above()), true);
            test.assertItemEntityCountIs(block(CYAN).asItem(), CENTER, 2, 1);
        });
        test.runAtTickTime(42, () -> {
            test.assertBlockProperty(bottom.south(), LIT, false);
            test.assertBlockProperty(top.north(), LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void accessibleCurtains(GameTestHelper test) {
        var visitor = hang(test, CENTER, RED);
        hang(test, CENTER.east(), YELLOW);
        var level = test.getLevel();
        var floor = test.absolutePos(CENTER);
        var passage = new AABB(floor).expandTowards(1, 1.6, 0).deflate(.01);
        for (var pos : List.of(CENTER, CENTER.east())) {
            test.assertTrue(!level.getBlockCollisions(null, passage).iterator().hasNext(), "No clear tall or double-width passage");
            use(test, pos, visitor, Direction.SOUTH);
            checkPair(test, pos, true, false);
        }
        test.assertTrue(!level.getBlockCollisions(null, passage).iterator().hasNext(), "Track obstructs a tall guest");
        test.setBlock(CENTER.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, CENTER);
        test.assertBlockPresent(Blocks.AIR, CENTER.above());
        test.assertItemEntityCountIs(block(RED).asItem(), CENTER, 2, 1);
        checkPair(test, CENTER.east(), true, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void dryPlacement(GameTestHelper test) {
        test.setBlock(CENTER.below(), Blocks.STONE);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var curtain = new ItemStack(block(RED));
        player.setItemInHand(MAIN_HAND, curtain);
        var ctx = new UseOnContext(player, MAIN_HAND, hit(test, CENTER.below(), Direction.UP));
        for (var ceiling : List.of(Blocks.STONE, Blocks.WATER)) {
            test.setBlock(CENTER.above(), ceiling);
            test.assertTrue(!curtain.getItem().useOn(ctx).consumesAction(), "Placed into a blocked or wet opening");
            test.assertBlockPresent(ceiling, CENTER.above());
            test.assertBlockPresent(Blocks.AIR, CENTER);
        }
        test.setBlock(CENTER.above(), Blocks.AIR);
        test.setBlock(CENTER, Blocks.WATER);
        test.assertTrue(!curtain.getItem().useOn(ctx).consumesAction() && curtain.getCount() == 1, "Failed placement lost a curtain");
        test.assertBlockPresent(Blocks.WATER, CENTER);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void partitionCorners(GameTestHelper test) {
        var panel = block(PANEL);
        var towel = block(RAIL);
        var folded = BrassTowelRailBlock.Companion.getFOLDED();
        test.setBlock(CENTER, panel);
        test.setBlock(CENTER.east(), Blocks.WHITE_CONCRETE);
        test.setBlock(CENTER.north(), panel);
        test.assertBlockProperty(CENTER, PipeBlock.NORTH, true);
        test.assertBlockProperty(CENTER, PipeBlock.EAST, true);
        var player = hang(test, CENTER.west(), CYAN);
        test.assertBlockProperty(CENTER, PipeBlock.WEST, true);
        var mount = CENTER.south();
        test.setBlock(mount, towel.defaultBlockState().setValue(FACING, Direction.SOUTH).setValue(WATERLOGGED, true));
        test.assertBlockProperty(CENTER, PipeBlock.SOUTH, true);
        use(test, mount, player, Direction.SOUTH);
        test.assertBlockProperty(mount, folded, true);
        test.assertBlockProperty(mount, WATERLOGGED, true);
        test.setBlock(CENTER.north(), Blocks.AIR);
        test.assertBlockProperty(CENTER, PipeBlock.NORTH, false);
        test.setBlock(CENTER, Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, mount);
        test.assertItemEntityCountIs(towel.asItem(), mount, 1, 1);
        checkPair(test, CENTER.west(), false, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void boothTransforms(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(CENTER);
        for (var name : List.of(PANEL, RAIL, RED, CYAN, YELLOW)) {
            var piece = block(name);
            test.assertTrue(level.getRecipeManager().byKey(BuiltInRegistries.BLOCK.getKey(piece)).isPresent(), "Missing recipe");
            for (var state : piece.getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(copy == state && !state.hasBlockEntity(), "Lost booth properties");
                if (!(piece instanceof ChangingPartitionBlock))
                    test.assertTrue(state.getCollisionShape(level, pos).isEmpty(), "Tab or towel obstructs a guest");
                for (var mirror : Mirror.values()) {
                    var rot = Rotation.CLOCKWISE_90;
                    var moved = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, rot, mirror).apply(copy);
                    var expected = state.mirror(mirror).rotate(level, pos, rot);
                    test.assertTrue(expected == moved, "Create transform " + state);
                    if (piece instanceof ChangingCurtainBlock) {
                        var hinge = state.getValue(HINGE);
                        test.assertTrue(moved.getValue(HINGE) == (mirror == Mirror.NONE ? hinge :
                                (hinge == DoorHingeSide.LEFT ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)), "Mirrored tab");
                    }
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "pavilion")
    public static void pavilion(GameTestHelper test) {
        var a = new BlockPos(3, 2, 4);
        var b = new BlockPos(9, 2, 4);
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var west = new BlockPos(0, 2, 4);
        var east = new BlockPos(12, 2, 4);
        test.runAtTickTime(8, () -> {
            for (var entry : List.of(a, b)) {
                checkPair(test, entry, true, false);
                var start = test.absolutePos(entry.north(2));
                var passage = new AABB(start).expandTowards(0, 1.6, 5).deflate(.01);
                test.assertTrue(!test.getLevel().getBlockCollisions(null, passage).iterator().hasNext(), "Obstructed aisle");
            }
            test.assertBlockProperty(west, LIT, false);
            test.assertBlockProperty(east, LIT, false);
            use(test, a.above(), guest, Direction.NORTH);
            checkPair(test, a, false, false);
            int posts = 0, towels = 0;
            for (int x = 0; x < 13; x++) for (int z = 3; z < 10; z++) for (int y = 2; y <= 4; y++) {
                var state = test.getBlockState(new BlockPos(x, y, z));
                if (state.getBlock() instanceof ChangingPartitionBlock) posts++;
                if (state.getBlock() instanceof BrassTowelRailBlock) towels++;
            }
            test.assertTrue(posts == 64 && towels == 5, "A partition or rail dropped during placement");
        });
        test.runAtTickTime(18, () -> {
            test.assertBlockProperty(west, LIT, true);
            test.assertBlockProperty(east, LIT, false);
            use(test, a, guest, Direction.SOUTH);
            use(test, b, guest, Direction.NORTH);
        });
        test.runAtTickTime(30, () -> {
            test.assertBlockProperty(west, LIT, false);
            test.assertBlockProperty(east, LIT, true);
            test.succeed();
        });
    }
}
