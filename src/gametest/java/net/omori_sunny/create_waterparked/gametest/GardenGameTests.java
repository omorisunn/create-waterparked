package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.schematic.state.SchematicStateFilter;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.FloatingLotusLanternBlock;
import net.omori_sunny.create_waterparked.content.pool.LotusBloom;
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.MOISTURE;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.UP;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST;
import static net.omori_sunny.create_waterparked.content.pool.LotusBloom.*;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class GardenGameTests {
    private static final BlockPos BED = new BlockPos(2, 2, 2);
    private static final BlockPos FLOWER = BED.above();
    private static final EnumProperty<LotusBloom> BLOOM = FloatingLotusLanternBlock.Companion.getBLOOM();

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id))
                .orElseThrow();
    }

    private static Block planter() { return block("glazed_pool_planter"); }
    private static Block screen() { return block("brass_vine_trellis"); }
    private static Block lotus() { return block("floating_lotus_lantern"); }

    private static Player builder(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(FLOWER.south(2))));
        p.setYRot(180);
        return p;
    }

    private static boolean use(GameTestHelper test, Player p, BlockPos pos, Direction face) {
        var at = test.absolutePos(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(at).relative(face, .5), face, at, false);
        return p.getMainHandItem().getItem().useOn(new UseOnContext(p, MAIN_HAND, hit)).consumesAction();
    }

    private static void wrench(GameTestHelper test, Player p, BlockPos pos, boolean sneak) {
        p.setShiftKeyDown(sneak);
        p.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        use(test, p, pos, Direction.UP);
    }

    private static void craft(GameTestHelper test, Block target, int count, ItemStack... stacks) {
        var grid = CraftingInput.of(3, stacks.length / 3, java.util.List.of(stacks));
        var level = test.getLevel();
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
        var result = recipe.value().assemble(grid, level.registryAccess());
        test.assertTrue(result.is(target.asItem()) && result.getCount() == count, "Wrong output for " + target);
    }

    @GameTest(template = "pool_test")
    public static void gardenRecipes(GameTestHelper test) {
        var nugget = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", "brass_nugget"));
        var tiles = block("white_pool_tiles");
        var post = block("brass_awning_post");
        var empty = ItemStack.EMPTY;
        craft(test, planter(), 2,
                new ItemStack(Items.DIRT), new ItemStack(nugget), new ItemStack(Items.DIRT),
                new ItemStack(tiles), new ItemStack(block("cyan_pool_tiles")), new ItemStack(tiles));
        craft(test, screen(), 4,
                empty, new ItemStack(Items.OAK_LEAVES), empty,
                new ItemStack(post), new ItemStack(Items.IRON_BARS), new ItemStack(post),
                empty, new ItemStack(Items.FLOWERING_AZALEA_LEAVES), empty);
        craft(test, lotus(), 2,
                new ItemStack(Items.POPPY), empty, new ItemStack(Items.PINK_TULIP),
                new ItemStack(nugget), new ItemStack(block("brass_pool_lamp")), new ItemStack(nugget),
                new ItemStack(Items.LILY_PAD), empty, new ItemStack(Items.LILY_PAD));
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void plantAndPick(GameTestHelper test) {
        var p = builder(test);
        var world = test.getLevel();
        var at = test.absolutePos(FLOWER);
        test.setBlock(BED.below(), Blocks.STONE);
        p.setItemInHand(MAIN_HAND, new ItemStack(planter(), 2));
        test.assertTrue(use(test, p, BED.below(), Direction.UP), "First planter refused");
        test.assertTrue(use(test, p, BED, Direction.EAST), "Could not extend bed");
        test.assertBlockProperty(BED, EAST, true);
        test.assertBlockProperty(BED.east(), WEST, true);
        for (var plant : new Block[]{Blocks.FERN, Blocks.SHORT_GRASS, Blocks.PINK_TULIP}) {
            p.setItemInHand(MAIN_HAND, new ItemStack(plant));
            test.assertTrue(use(test, p, BED, Direction.UP) && p.getMainHandItem().isEmpty(), "Cannot plant " + plant);
            test.assertBlockPresent(plant, FLOWER);
            if (plant != Blocks.PINK_TULIP) test.setBlock(FLOWER, Blocks.AIR);
        }
        for (var plant : new Block[]{Blocks.OAK_SAPLING, Blocks.WHEAT})
            test.assertTrue(!plant.defaultBlockState().canSurvive(world, at), "Unsafe planting support " + plant);
        world.destroyBlock(at.below(), true);
        test.assertBlockPresent(Blocks.AIR, FLOWER);
        test.assertItemEntityCountIs(Items.PINK_TULIP, FLOWER, 2, 1);
        test.assertItemEntityCountIs(planter().asItem(), BED, 2, 1);
        test.assertBlockProperty(BED.east(), WEST, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void reservoir(GameTestHelper test) {
        var p = builder(test);
        var world = test.getLevel();
        var at = test.absolutePos(BED);
        var bed = (SimpleWaterloggedBlock) planter();
        test.setBlock(BED, planter());
        test.setBlock(BED.east(), planter());
        test.setBlock(BED.south().below(), Blocks.STONE);
        test.setBlock(BED.south(), Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH));
        test.setBlock(BED.south(2), Blocks.REDSTONE_LAMP);
        test.setBlock(BED.west(), Blocks.FARMLAND);
        test.setBlock(FLOWER, Blocks.CORNFLOWER);
        test.assertTrue(bed.placeLiquid(world, at, test.getBlockState(BED), Fluids.WATER.getSource(false)),
                "Water refused");
        test.assertTrue(!bed.placeLiquid(world, at, test.getBlockState(BED), Fluids.WATER.getSource(false)),
                "Duplicate fill");
        test.assertTrue(test.getBlockState(BED).getAnalogOutputSignal(world, at) == 15, "Missing fill signal");
        test.getBlockState(BED.west()).randomTick(world, at.west(), world.random);
        test.assertBlockProperty(BED.west(), MOISTURE, 7);
        test.runAfterDelay(12, () -> {
            test.assertBlockProperty(BED.east(), WATERLOGGED, false);
            test.assertBlockPresent(Blocks.AIR, BED.north());
            test.assertBlockProperty(BED.south(), POWERED, true);
            test.assertBlockProperty(BED.south(2), LIT, true);
            test.assertBlockPresent(Blocks.AIR, BED.below());
            test.assertTrue(bed.pickupBlock(p, world, at, test.getBlockState(BED)).is(Items.WATER_BUCKET),
                    "Lost source");
            test.assertTrue(bed.pickupBlock(p, world, at, test.getBlockState(BED)).isEmpty(), "Extra source");
            test.assertTrue(test.getBlockState(BED).getAnalogOutputSignal(world, at) == 0, "Stale signal");
            test.assertBlockPresent(Blocks.CORNFLOWER, FLOWER);
        });
        test.runAfterDelay(20, () -> {
            test.assertBlockProperty(BED.south(), POWERED, false);
            test.assertBlockProperty(BED.south(2), LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void climbAndTurn(GameTestHelper test) {
        var p = builder(test);
        test.setBlock(BED.below(), Blocks.STONE);
        test.setBlock(BED, Blocks.WATER);
        p.setItemInHand(MAIN_HAND, new ItemStack(screen(), 2));
        test.assertTrue(use(test, p, BED.below(), Direction.UP), "Trellis refused underwater");
        p.setYRot(90);
        test.assertTrue(use(test, p, BED, Direction.UP), "Cannot extend trellis");
        test.assertBlockProperty(BED, HORIZONTAL_AXIS, Direction.Axis.X);
        test.assertBlockProperty(BED, WATERLOGGED, true);
        test.assertBlockProperty(BED, UP, true);
        test.assertBlockProperty(FLOWER, DOWN, true);
        var climber = builder(test);
        climber.setPos(Vec3.atBottomCenterOf(test.absolutePos(BED)).add(0, 0, .39));
        test.assertTrue(climber.onClimbable() && test.getLevel().noCollision(climber), "Unclimbable vine face");
        var animal = EntityType.CHICKEN.create(test.getLevel());
        animal.setPos(climber.position());
        test.assertTrue(test.getLevel().addFreshEntity(animal), "Missing obstruction");
        wrench(test, p, BED, false);
        test.assertBlockProperty(BED, HORIZONTAL_AXIS, Direction.Axis.X);
        animal.discard();
        wrench(test, p, BED, false);
        test.assertBlockProperty(BED, HORIZONTAL_AXIS, Direction.Axis.Z);
        test.assertBlockProperty(BED, UP, false);
        test.assertBlockProperty(FLOWER, DOWN, false);
        wrench(test, p, BED, true);
        test.assertBlockPresent(Blocks.WATER, BED);
        test.assertTrue(p.getInventory().countItem(screen().asItem()) == 1, "Trellis refund");
        test.succeed();
    }

    private static void placeSurface(GameTestHelper test, Block support, Block fixture) {
        var p = builder(test);
        p.setXRot(40);
        p.setItemInHand(MAIN_HAND, new ItemStack(fixture));
        test.setBlock(BED, support == planter() ? support.defaultBlockState().setValue(WATERLOGGED, true)
                : support.defaultBlockState());
        var result = p.getMainHandItem().use(test.getLevel(), p, MAIN_HAND);
        test.assertTrue(result.getResult().consumesAction() && p.getMainHandItem().isEmpty(), "Placement " + fixture);
        test.assertBlockPresent(fixture, FLOWER);
    }

    @GameTest(template = "pool_test")
    public static void surfaceItems(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(BED);
        var rope = block("floating_lane_rope");
        placeSurface(test, Blocks.WATER, rope);
        var p = builder(test);
        wrench(test, p, FLOWER, true);
        test.assertTrue(p.getInventory().countItem(rope.asItem()) == 1, "Lane rope refund");
        placeSurface(test, Blocks.WATER, lotus());
        wrench(test, p, FLOWER, true);
        test.assertTrue(p.getInventory().countItem(lotus().asItem()) == 1, "Lotus refund");
        test.assertBlockPresent(Blocks.WATER, BED);
        placeSurface(test, planter(), lotus());
        ((SimpleWaterloggedBlock) planter()).pickupBlock(p, world, at, test.getBlockState(BED));
        test.assertBlockPresent(Blocks.AIR, FLOWER);
        test.assertItemEntityCountIs(lotus().asItem(), FLOWER, 2, 1);
        test.succeed();
    }

    private static void pool(GameTestHelper test) {
        for (int y = 1; y <= 2; y++) for (int x = 0; x <= 4; x++) for (int z = 0; z <= 4; z++)
            test.setBlock(new BlockPos(x, y, z), x == 0 || x == 4 || z == 0 || z == 4 ? Blocks.STONE : Blocks.WATER);
        test.setBlock(FLOWER, lotus());
    }

    @GameTest(template = "pool_test")
    public static void swimmerLightsRoute(GameTestHelper test) {
        pool(test);
        var swimmer = builder(test);
        swimmer.setPose(Pose.SWIMMING);
        swimmer.setSprinting(true);
        var at = test.absolutePos(FLOWER);
        swimmer.setPos(Vec3.atBottomCenterOf(at).add(-.84, -.52, 0));
        swimmer.baseTick();
        swimmer.baseTick();
        test.assertTrue(swimmer.isInWater() && swimmer.getPose() == Pose.SWIMMING, "Swim pose");
        swimmer.move(MoverType.PLAYER, new Vec3(.64, 0, 0));
        test.assertBlockProperty(FLOWER, BLOOM, OPEN);
        test.assertTrue(test.getBlockState(FLOWER).getCollisionShape(test.getLevel(), at).isEmpty(), "Solid flower");
        test.assertTrue(test.getLevel().getLightEmission(at) == 14, "Missing light");
        test.runAfterDelay(28, () -> test.assertBlockProperty(FLOWER, BLOOM, OPEN));
        test.runAfterDelay(35, () -> test.assertBlockProperty(FLOWER, BLOOM, FADING));
        test.runAfterDelay(64, () -> {
            test.assertBlockProperty(FLOWER, BLOOM, BUD);
            test.assertTrue(test.getLevel().getLightEmission(at) == 3, "Stale light");
            test.assertTrue(!test.getLevel().getBlockTicks().hasScheduledTick(at, lotus()), "Idle timer");
            test.succeed();
        });
    }

    private static boolean toggle(GameTestHelper test, Player p) {
        var at = test.absolutePos(FLOWER);
        var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
        return test.getBlockState(FLOWER).useWithoutItem(test.getLevel(), p, hit).consumesAction();
    }

    @GameTest(template = "pool_test")
    public static void pinAndRelease(GameTestHelper test) {
        pool(test);
        var world = test.getLevel();
        var at = test.absolutePos(FLOWER);
        var p = builder(test);
        var state = test.getBlockState(FLOWER);
        state.entityInside(world, at, p);
        state.entityInside(world, at, EntityType.ITEM.create(world));
        state.entityInside(world, at, EntityType.COD.create(world));
        test.assertBlockProperty(FLOWER, BLOOM, BUD);
        p.setItemInHand(MAIN_HAND, new ItemStack(Items.STICK));
        test.assertTrue(!toggle(test, p), "Wrong hand");
        test.assertTrue(!toggle(test, test.makeMockPlayer(GameType.SPECTATOR)), "Spectator pin");
        p.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        var boat = EntityType.BOAT.create(world);
        boat.setPos(Vec3.atBottomCenterOf(at).add(0, -.15, 0));
        state.entityInside(world, at, boat);
        test.assertBlockProperty(FLOWER, BLOOM, OPEN);
        test.assertTrue(toggle(test, p), "Cannot pin");
        test.runAfterDelay(33, () -> {
            test.assertBlockProperty(FLOWER, BLOOM, PINNED);
            test.assertTrue(toggle(test, p), "Cannot release");
            test.assertBlockProperty(FLOWER, BLOOM, BUD);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void supportAndCopy(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(BED);
        var bud = lotus().defaultBlockState();
        var filter = (SchematicStateFilter) lotus();
        for (var bloom : LotusBloom.values()) {
            var cleaned = filter.filterStates(null, bud.setValue(BLOOM, bloom));
            test.assertTrue(cleaned.getValue(BLOOM) == (bloom == PINNED ? PINNED : BUD), "Copied timer");
        }
        for (var base : new BlockState[]{Blocks.STONE.defaultBlockState(), planter().defaultBlockState(),
                Fluids.FLOWING_WATER.getFlowing(4, false).createLegacyBlock(),
                screen().defaultBlockState().setValue(WATERLOGGED, true)}) {
            test.setBlock(BED, base);
            test.assertTrue(!bud.canSurvive(world, at.above()), "Invalid surface " + base);
        }
        for (var b : new Block[]{screen(), planter()}) {
            var target = b.defaultBlockState().setValue(WATERLOGGED, true);
            test.setBlock(BED, Blocks.AIR);
            BlockHelper.placeSchematicBlock(world, target, at, new ItemStack(b), null);
            test.assertBlockProperty(BED, WATERLOGGED, false);
            test.setBlock(BED, Blocks.WATER);
            BlockHelper.placeSchematicBlock(world, target, at, new ItemStack(b), null);
            test.assertBlockProperty(BED, WATERLOGGED, true);
            world.destroyBlock(at, true);
            test.assertBlockPresent(Blocks.WATER, BED);
            test.assertItemEntityCountIs(b.asItem(), BED, 2, 1);
        }
        test.setBlock(BED, Blocks.STONE);
        BlockHelper.placeSchematicBlock(world, bud, at.above(), new ItemStack(lotus()), null);
        test.runAfterDelay(4, () -> {
            test.assertBlockPresent(Blocks.AIR, FLOWER);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void gardenTransforms(GameTestHelper test) {
        for (var turn : Rotation.values()) for (var mirror : Mirror.values()) {
            var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
            for (var dir : Direction.Plane.HORIZONTAL) {
                var vector = transform.apply(BlockPos.ZERO.relative(dir)).subtract(transform.apply(BlockPos.ZERO));
                var moved = Direction.fromDelta(vector.getX(), 0, vector.getZ());
                var key = PipeBlock.PROPERTY_BY_DIRECTION.get(dir);
                for (var b : new Block[]{planter(), block("brass_pool_window")}) {
                    var state = transform.apply(b.defaultBlockState().setValue(key, true));
                    for (var side : Direction.Plane.HORIZONTAL)
                        test.assertTrue(state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side)) == (moved == side),
                                "Misplaced planter or window side");
                }
                var panel = screen().defaultBlockState().setValue(HORIZONTAL_AXIS, dir.getAxis())
                        .setValue(UP, true).setValue(WATERLOGGED, true);
                var result = transform.apply(panel);
                test.assertTrue(result.getValue(HORIZONTAL_AXIS) == moved.getAxis() && result.getValue(UP)
                        && result.getValue(WATERLOGGED), "Lost panel orientation or water");
            }
        }
        test.succeed();
    }

    @GameTest(template = "pool_test", timeoutTicks = 155)
    public static void renewWhileOccupied(GameTestHelper test) {
        pool(test);
        var at = test.absolutePos(FLOWER);
        var hull = ModEntityTypes.INSTANCE.getINFLATABLE_BOAT_1X2().create(test.getLevel());
        hull.setPos(Vec3.atBottomCenterOf(at).add(0, -.19, 0));
        test.assertTrue(test.getLevel().addFreshEntity(hull), "Missing hull");
        test.runAfterDelay(65, () -> {
            test.assertBlockProperty(FLOWER, BLOOM, OPEN);
            hull.discard();
        });
        test.runAfterDelay(132, () -> {
            test.assertBlockProperty(FLOWER, BLOOM, BUD);
            test.succeed();
        });
    }

    @GameTest(template = "jade", batch = "garden")
    public static void gardenExits(GameTestHelper test) {
        test.runAfterDelay(12, () -> {
            for (int x = 2; x <= 16; x++) for (int z = 5; z <= 7; z++) {
                for (int y = 2; y <= 3; y++) {
                    var pos = new BlockPos(x, y, z);
                    test.assertBlockPresent(Blocks.WATER, pos);
                    test.assertTrue(test.getBlockState(pos).getFluidState().isSource(), "Broken current line");
                }
                for (int y = 4; y <= 6; y++) test.assertBlockPresent(Blocks.AIR, new BlockPos(x, y, z));
            }
            for (int x : new int[]{4, 9, 14}) for (int z : new int[]{4, 8}) {
                var out = z == 4 ? Direction.NORTH : Direction.SOUTH;
                var top = new BlockPos(x, 3, z);
                for (var pos : new BlockPos[]{top, top.below()}) {
                    test.assertBlockPresent(block("brass_pool_ladder"), pos);
                    test.assertBlockProperty(pos, HORIZONTAL_FACING, out.getOpposite());
                    test.assertBlockProperty(pos, WATERLOGGED, true);
                }
                var edge = top.relative(out);
                test.assertBlockPresent(block("yellow_pool_tiles"), edge);
                for (int i = 1; i <= 2; i++) {
                    test.assertBlockPresent(Blocks.AIR, top.above(i));
                    test.assertBlockPresent(Blocks.AIR, edge.above(i));
                }
            }
            for (var p : BlockPos.betweenClosed(0, 1, 0, 18, 10, 12)) {
                var state = test.getBlockState(p);
                test.assertTrue(state.canSurvive(test.getLevel(), test.absolutePos(p)), "Unsupported " + p);
                if (state.is(planter())) for (var side : Direction.Plane.HORIZONTAL)
                    test.assertTrue(state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side))
                            == test.getBlockState(p.relative(side)).is(planter()), "Broken planter " + p);
            }
            for (int x : new int[]{0, 18}) test.assertBlockProperty(new BlockPos(x, 5, 6), BLOOM, PINNED);
            test.succeed();
        });
    }

    // Refit the end wall with a real drive. The course stays unobstructed in the published example.
    private static void ride(GameTestHelper test, boolean large) {
        var jet = new BlockPos(1, 3, 6);
        var motor = jet.south();
        test.setBlock(jet, block("brass_current_jet").defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST));
        test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(FACING, Direction.NORTH));
        CreativeMotorBlockEntity engine = test.getBlockEntity(motor);
        engine.generatedSpeed.setValue(32);
        var middle = new BlockPos(6, 4, 6);
        test.setBlock(middle, lotus());
        test.setBlock(middle.north(), lotus());
        var types = ModEntityTypes.INSTANCE;
        var type = large ? types.getINFLATABLE_BOAT_2X2() : types.getINFLATABLE_BOAT_1X2();
        var hull = type.create(test.getLevel());
        hull.setYRot(-90);
        hull.setPos(Vec3.atBottomCenterOf(test.absolutePos(jet.east(2))).add(0, .8, 0));
        test.assertTrue(test.getLevel().addFreshEntity(hull), "Missing raft");
        double start = hull.getX();
        test.runAfterDelay(48, () -> {
            test.assertTrue(hull.getX() > start + 4, "Flower blocked current");
            test.assertTrue(test.getBlockState(middle).getValue(BLOOM) != BUD, "Hull missed lantern");
            test.assertTrue((test.getBlockState(middle.north()).getValue(BLOOM) != BUD) == large,
                    "Lantern did not match hull width");
            for (int x = 2; x <= 16; x++) {
                var water = new BlockPos(x, 3, 6);
                test.assertBlockPresent(Blocks.WATER, water);
                test.assertTrue(test.getBlockState(water).getFluidState().isSource(), "Jet lost source");
            }
            hull.discard();
            test.succeed();
        });
    }

    @GameTest(template = "jade", batch = "garden")
    public static void tandemLotusRun(GameTestHelper test) {
        ride(test, false);
    }

    @GameTest(template = "jade", batch = "garden")
    public static void familyLotusRun(GameTestHelper test) {
        ride(test, true);
    }
}
