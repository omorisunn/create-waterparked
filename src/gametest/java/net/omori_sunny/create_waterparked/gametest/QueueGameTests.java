package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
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
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.QueueAlignment;

import java.util.List;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import net.omori_sunny.create_waterparked.content.pool.BrassSwingGateBlock;
import static net.omori_sunny.create_waterparked.content.pool.QueuePostBlock.Companion;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class QueueGameTests {
    private static final BlockPos LANE = new BlockPos(2, 2, 2);
    private static final String GATE = "brass_swing_gate";
    private static final String RED = "red_queue_post", CYAN = "cyan_queue_post", YELLOW = "yellow_queue_post";

    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", path))
                .orElseThrow();
    }

    private static Player builder(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(LANE.south(2))));
        return player;
    }

    private static BlockHitResult hit(GameTestHelper test, BlockPos pos) {
        var absolute = test.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(absolute).relative(Direction.UP, .5), Direction.UP, absolute, false);
    }

    private static boolean use(GameTestHelper test, Player player, BlockPos pos) {
        return player.getMainHandItem().getItem().useOn(new UseOnContext(player, MAIN_HAND, hit(test, pos))).consumesAction();
    }

    private static void install(GameTestHelper test, BlockPos pos, String id) {
        test.setBlock(pos.below(), Blocks.STONE);
        test.setBlock(pos, block(id));
    }

    private static void status(GameTestHelper test, boolean open, boolean held, boolean powered) {
        var state = test.getBlockState(LANE);
        var pos = test.absolutePos(LANE);
        var level = test.getLevel();
        test.assertBlockProperty(LANE, OPEN, open);
        test.assertBlockProperty(LANE, POWERED, powered);
        test.assertBlockProperty(LANE, BrassSwingGateBlock.Companion.getHELD(), held);
        test.assertTrue(state.getCollisionShape(level, pos).isEmpty() == open, "Wrong passage collision");
        test.assertTrue(state.getAnalogOutputSignal(level, pos) == (open ? 15 : 0), "Wrong open signal");
    }

    private static void recipe(GameTestHelper test, String target, int count, ItemStack... cells) {
        var level = test.getLevel();
        var input = CraftingInput.of(3, 3, List.of(cells));
        var match = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
        var out = match.value().assemble(input, level.registryAccess());
        test.assertTrue(out.is(block(target).asItem()) && out.getCount() == count, "Unexpected crafting result " + out);
    }

    @GameTest(template = "pool_test")
    public static void queueRecipes(GameTestHelper test) {
        var p = new ItemStack(block("brass_awning_post"));
        var n = AllItems.BRASS_NUGGET.asStack();
        var b = AllItems.BRASS_SHEET.asStack();
        var i = new ItemStack(Items.IRON_NUGGET);
        var air = ItemStack.EMPTY;
        recipe(test, RED, 4, n, new ItemStack(Items.RED_WOOL), n, p, air, p, n, air, n);
        recipe(test, CYAN, 4, n, new ItemStack(Items.CYAN_WOOL), n, p, air, p, n, air, n);
        recipe(test, YELLOW, 4, n, new ItemStack(Items.YELLOW_WOOL), n, p, air, p, n, air, n);
        recipe(test, GATE, 1, new ItemStack(block(RED)), air, new ItemStack(block(CYAN)),
                b, new ItemStack(Items.REDSTONE), b, i, air, i);
        for (var id : new String[]{RED, CYAN, YELLOW, GATE}) {
            var state = block(id).defaultBlockState();
            boolean gate = id.equals(GATE);
            test.assertTrue(state.is(BlockTags.MINEABLE_WITH_PICKAXE) &&
                    state.is(gate ? BlockTags.FENCE_GATES : BlockTags.FENCES), "Missing vanilla tag " + id);
            test.assertTrue(state.is(gate ? Tags.Blocks.FENCE_GATES : Tags.Blocks.FENCES) &&
                    new ItemStack(block(id)).is(gate ? Tags.Items.FENCE_GATES : Tags.Items.FENCES), "Missing common tag " + id);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void queueLinks(GameTestHelper test) {
        var player = builder(test);
        install(test, LANE, RED);
        install(test, LANE.west(), CYAN);
        install(test, LANE.east(), YELLOW);
        install(test, LANE.north(), CYAN);
        install(test, LANE.south(), RED);
        for (var side : Direction.Plane.HORIZONTAL)
            test.assertBlockProperty(LANE, PipeBlock.PROPERTY_BY_DIRECTION.get(side), true);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.assertTrue(use(test, player, LANE), "Cannot dial E-W");
        test.assertBlockProperty(LANE, Companion.getALIGNMENT(), QueueAlignment.EAST_WEST);
        test.assertBlockProperty(LANE, EAST, true);
        test.assertBlockProperty(LANE.east(), WEST, true);
        test.assertBlockProperty(LANE, NORTH, false);
        test.assertBlockProperty(LANE.north(), SOUTH, false);
        var baby = test.spawnWithNoFreeWill(EntityType.PIG, LANE);
        baby.setBaby(true);
        baby.setNoAi(true);
        baby.setPos(Vec3.atBottomCenterOf(test.absolutePos(LANE)).add(0, 0, -.5));
        test.assertTrue(!use(test, player, LANE), "Clipped a guest into a rope");
        test.assertBlockProperty(LANE, Companion.getALIGNMENT(), QueueAlignment.EAST_WEST);
        baby.discard();
        test.assertTrue(use(test, player, LANE), "Cannot dial N-S");
        test.assertBlockProperty(LANE, Companion.getALIGNMENT(), QueueAlignment.NORTH_SOUTH);
        test.assertBlockProperty(LANE, NORTH, true);
        test.assertBlockProperty(LANE.east(), WEST, false);
        test.assertTrue(use(test, player, LANE), "Cannot reset");
        test.assertBlockProperty(LANE, Companion.getALIGNMENT(), QueueAlignment.AUTO);
        test.assertBlockProperty(LANE.east(), WEST, true);
        test.setBlock(LANE.west(), Blocks.AIR);
        test.assertBlockProperty(LANE, WEST, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void ropeDyeAndPickup(GameTestHelper test) {
        var player = builder(test);
        var level = test.getLevel();
        test.setBlock(LANE.below(), Blocks.STONE);
        test.setBlock(LANE, Blocks.WATER);
        install(test, LANE.east(), YELLOW);
        player.setItemInHand(MAIN_HAND, new ItemStack(block(CYAN)));
        test.assertTrue(use(test, player, LANE.below()), "Failed to place in water");
        test.assertBlockProperty(LANE, WATERLOGGED, true);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.assertTrue(use(test, player, LANE), "No lock");
        for (var dye : new net.minecraft.world.item.Item[]{Items.BLACK_DYE, Items.RED_DYE}) {
            player.setItemInHand(MAIN_HAND, new ItemStack(dye, 2));
            for (int i = 0; i < 2; i++)
                test.getBlockState(LANE).useItemOn(player.getMainHandItem(), level, player, MAIN_HAND, hit(test, LANE));
            test.assertTrue(player.getMainHandItem().getCount() == (dye == Items.RED_DYE ? 1 : 2), "Wrong dye cost");
        }
        test.assertBlockPresent(block(RED), LANE);
        test.assertBlockProperty(LANE, EAST, true);
        test.assertBlockProperty(LANE, WATERLOGGED, true);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        test.assertTrue(use(test, player, LANE), "No pickup");
        test.assertBlockPresent(Blocks.WATER, LANE);
        test.assertBlockProperty(LANE.east(), WEST, false);
        var bag = player.getInventory();
        var recovered = bag.items.stream().filter(s -> s.is(block(RED).asItem())).findFirst().orElseThrow();
        var settings = recovered.get(DataComponents.BLOCK_STATE);
        test.assertTrue(settings != null && settings.properties().size() == 1
                && settings.get(Companion.getALIGNMENT()) == QueueAlignment.EAST_WEST, "Lost axis or carried a stale end");
        test.assertTrue(bag.countItem(block(RED).asItem()) == 1, "Wrong pickup count");
        test.setBlock(LANE.east(), Blocks.AIR);
        install(test, LANE.north(), YELLOW);
        player.setShiftKeyDown(false);
        player.setItemInHand(MAIN_HAND, recovered.copy());
        recovered.shrink(1);
        test.assertTrue(use(test, player, LANE.below()), "Could not place saved axis");
        test.assertBlockProperty(LANE, Companion.getALIGNMENT(), QueueAlignment.EAST_WEST);
        test.assertBlockProperty(LANE, NORTH, false);
        test.assertBlockProperty(LANE, EAST, false);
        test.setBlock(LANE.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, LANE);
        test.assertItemEntityCountIs(block(RED).asItem(), LANE, 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void swingAndPower(GameTestHelper test) {
        var player = builder(test);
        install(test, LANE, GATE);
        test.setBlock(LANE, block(GATE).defaultBlockState().setValue(HORIZONTAL_FACING, Direction.SOUTH));
        var meter = LANE.east();
        test.setBlock(meter.below(), Blocks.STONE);
        test.setBlock(meter, Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST));
        test.useBlock(LANE, player);
        test.assertBlockProperty(LANE, HORIZONTAL_FACING, Direction.NORTH);
        status(test, true, true, false);
        test.runAfterDelay(4, () -> {
            test.assertTrue(test.getLevel().getSignal(test.absolutePos(meter), Direction.WEST) == 15, "No open signal");
            test.setBlock(LANE.west(), Blocks.REDSTONE_BLOCK);
            test.useBlock(LANE, player);
            status(test, true, true, true);
            test.setBlock(LANE.west(), Blocks.AIR);
            status(test, true, true, false);
            test.useBlock(LANE, player);
            status(test, false, false, false);
        });
        test.runAfterDelay(10, () -> {
            test.assertTrue(test.getLevel().getSignal(test.absolutePos(meter), Direction.WEST) == 0, "Latched output");
            player.setPos(Vec3.atBottomCenterOf(test.absolutePos(LANE.north(2))));
            test.useBlock(LANE, player);
            test.assertBlockProperty(LANE, HORIZONTAL_FACING, Direction.SOUTH);
            status(test, true, true, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void holdForGuests(GameTestHelper test) {
        var player = builder(test);
        install(test, LANE, GATE);
        test.useBlock(LANE, player);
        var child = test.spawnWithNoFreeWill(EntityType.PIG, LANE);
        child.setBaby(true);
        child.setNoAi(true);
        test.useBlock(LANE, player);
        status(test, true, false, false);
        test.runAfterDelay(11, () -> {
            status(test, true, false, false);
            test.useBlock(LANE, player);
            child.discard();
        });
        test.runAfterDelay(22, () -> {
            status(test, true, true, false);
            test.useBlock(LANE, player);
            status(test, false, false, false);
            test.setBlock(LANE.west(), Blocks.REDSTONE_BLOCK);
            status(test, true, false, true);
            var cart = test.spawn(EntityType.MINECART, LANE);
            cart.setNoGravity(true);
            test.setBlock(LANE.west(), Blocks.AIR);
            status(test, true, false, false);
            test.runAfterDelay(11, () -> {
                status(test, true, false, false);
                test.setBlock(LANE.west(), Blocks.REDSTONE_BLOCK);
                cart.discard();
                test.spawnItem(Items.PAPER, Vec3.atCenterOf(LANE));
            });
        });
        test.runAfterDelay(46, () -> {
            status(test, true, false, true);
            test.setBlock(LANE.west(), Blocks.AIR);
            status(test, false, false, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void queueGateConnections(GameTestHelper test) {
        install(test, LANE.west(), RED);
        install(test, LANE.east(), "brass_pool_railing");
        install(test, LANE.north(), YELLOW);
        install(test, LANE, GATE);
        var player = builder(test);
        var pos = test.absolutePos(LANE);
        var level = test.getLevel();
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.setBlock(LANE, block(GATE).defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH));
        test.assertBlockProperty(LANE.west(), EAST, true);
        test.assertBlockProperty(LANE.east(), WEST, true);
        test.assertBlockProperty(LANE.north(), SOUTH, false);
        test.assertTrue(use(test, player, LANE), "Cannot turn gate");
        test.assertBlockProperty(LANE.west(), EAST, false);
        test.assertBlockProperty(LANE.east(), WEST, false);
        test.assertBlockProperty(LANE.north(), SOUTH, true);
        var gate = (SimpleWaterloggedBlock) block(GATE);
        test.assertTrue(gate.placeLiquid(level, pos, test.getBlockState(LANE), Fluids.WATER.getSource(false)), "Dry gate");
        test.setBlock(LANE.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, LANE);
        install(test, LANE, "brass_turnstile");
        test.setBlock(LANE, block("brass_turnstile").defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH));
        test.assertBlockProperty(LANE.west(), EAST, true);
        test.assertBlockProperty(LANE.north(), SOUTH, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void copiedQueue(GameTestHelper test) {
        var level = test.getLevel();
        var at = test.absolutePos(LANE);
        for (var name : new String[]{RED, CYAN, YELLOW, GATE}) {
            var type = block(name);
            for (var state : type.getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(state == copy && !state.hasBlockEntity(), "Queue backup mismatch");
                var cost = ItemRequirement.of(state, null);
                test.assertTrue(!cost.isInvalid() && cost.getRequiredItems().size() == 1 &&
                        cost.getRequiredItems().getFirst().matches(new ItemStack(type)), "Wrong cost");
                for (var rotation : Rotation.values()) for (var mirror : Mirror.values()) {
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, rotation, mirror);
                    var next = transform.apply(state);
                    test.assertTrue(next == state.mirror(mirror).rotate(level, at, rotation), "Lost transformation");
                    if (name.equals(GATE)) {
                        var facing = state.getValue(HORIZONTAL_FACING);
                        test.assertTrue(next.getValue(HORIZONTAL_FACING) == rotation.rotate(mirror.mirror(facing)), "Wrong hinge");
                    } else {
                        var axis = Companion.getALIGNMENT();
                        for (var side : Direction.Plane.HORIZONTAL) {
                            var turned = rotation.rotate(mirror.mirror(side));
                            test.assertTrue(state.getValue(axis).allows(side) == next.getValue(axis).allows(turned), "Wrong dial");
                            var links = PipeBlock.PROPERTY_BY_DIRECTION;
                            test.assertTrue(state.getValue(links.get(side)) == next.getValue(links.get(turned)), "Broken end");
                        }
                    }
                }
            }
        }
        test.setBlock(LANE.below(), Blocks.STONE);
        test.setBlock(LANE, Blocks.WATER);
        var stale = block(RED).defaultBlockState().setValue(NORTH, true);
        BlockHelper.placeSchematicBlock(level, stale, at, new ItemStack(block(RED)), null);
        var lane = LANE.south();
        test.setBlock(lane.below(), Blocks.STONE);
        test.setBlock(lane, block(GATE).defaultBlockState().setValue(POWERED, true).setValue(OPEN, true));
        test.setBlock(LANE.west(), block(CYAN));
        test.setBlock(LANE.east(), block(GATE));
        test.runAfterDelay(3, () -> {
            test.assertBlockProperty(LANE, NORTH, false);
            test.assertBlockProperty(LANE, WATERLOGGED, true);
            test.assertBlockProperty(lane, OPEN, false);
            test.assertBlockProperty(lane, POWERED, false);
            test.assertBlockPresent(Blocks.AIR, LANE.west());
            test.assertBlockPresent(Blocks.AIR, LANE.east());
            test.succeed();
        });
    }
}
