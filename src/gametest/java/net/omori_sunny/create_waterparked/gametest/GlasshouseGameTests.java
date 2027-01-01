package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassSkylightBlock;
import net.omori_sunny.create_waterparked.content.pool.SkylightProfile;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DRAG;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
import static net.omori_sunny.create_waterparked.content.pool.SkylightProfile.*;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class GlasshouseGameTests {
    private static final BlockPos ORIGIN = new BlockPos(2, 2, 2);
    private static final EnumProperty<SkylightProfile> PROFILE = BrassSkylightBlock.Companion.getPROFILE();

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id))
                .orElseThrow();
    }

    private static BlockState pane(Direction facing, boolean smoked) {
        return block(smoked ? "smoked_brass_skylight" : "brass_skylight").defaultBlockState()
                .setValue(HORIZONTAL_FACING, facing);
    }

    private static BlockState light(Direction.Axis axis) {
        return block("brass_ridge_light").defaultBlockState().setValue(AXIS, axis);
    }

    private static Player builder(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(ORIGIN.south(2))));
        p.setYRot(180);
        return p;
    }

    private static boolean click(GameTestHelper test, Player p, BlockPos pos, Direction face, Vec3 offset) {
        var at = test.absolutePos(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(at).add(offset), face, at, false);
        return p.getMainHandItem().getItem().useOn(new UseOnContext(p, MAIN_HAND, hit)).consumesAction();
    }

    private static boolean high(GameTestHelper test, Player player) {
        return click(test, player, ORIGIN, Direction.UP, new Vec3(0, .35, -.3));
    }

    private static void wrench(GameTestHelper test, Player player, BlockPos pos, boolean sneak) {
        player.setShiftKeyDown(sneak);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        click(test, player, pos, Direction.UP, Vec3.ZERO);
    }

    @GameTest(template = "pool_test")
    public static void buildCourse(GameTestHelper test) {
        var p = builder(test);
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        p.setItemInHand(MAIN_HAND, new ItemStack(block("brass_skylight")));
        test.assertTrue(click(test, p, ORIGIN.below(), Direction.UP, new Vec3(0, .5, 0)), "First slope refused");
        test.assertBlockProperty(ORIGIN, HORIZONTAL_FACING, Direction.NORTH);
        p.setYRot(0);
        p.setItemInHand(MAIN_HAND, new ItemStack(block("smoked_brass_skylight"), 4));
        test.assertTrue(click(test, p, ORIGIN, Direction.EAST, new Vec3(.5, 0, 0)), "Could not widen row");
        test.assertBlockProperty(ORIGIN, PROFILE, JOIN_RIGHT);
        test.assertBlockProperty(ORIGIN.east(), PROFILE, JOIN_LEFT);
        var next = ORIGIN.above().north();
        test.setBlock(next, Blocks.WATER);
        test.assertTrue(high(test, p), "Could not extend uphill");
        test.assertBlockProperty(next, HORIZONTAL_FACING, Direction.NORTH);
        test.assertBlockProperty(next, WATERLOGGED, true);
        test.assertTrue(click(test, p, ORIGIN, Direction.UP, new Vec3(0, -.25, .3)), "Could not extend downhill");
        test.assertBlockProperty(ORIGIN.below().south(), HORIZONTAL_FACING, Direction.NORTH);
        p.setShiftKeyDown(true);
        test.assertTrue(high(test, p), "Sneaking did not bypass extension");
        test.assertBlockProperty(ORIGIN.above(), HORIZONTAL_FACING, Direction.SOUTH);
        test.assertTrue(p.getMainHandItem().isEmpty(), "Wrong number of roof items");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void blockedCourse(GameTestHelper test) {
        var p = builder(test);
        p.setItemInHand(MAIN_HAND, new ItemStack(block("brass_skylight"), 2));
        test.setBlock(ORIGIN, pane(Direction.NORTH, false));
        var target = ORIGIN.above().north();
        test.setBlock(target, Blocks.GLASS);
        test.assertTrue(!high(test, p), "Replaced glass");
        test.assertBlockPresent(Blocks.GLASS, target);
        test.setBlock(target, Fluids.FLOWING_WATER.getFlowing(4, false).createLegacyBlock());
        test.assertTrue(!high(test, p), "Replaced flowing water");
        test.setBlock(target, Blocks.AIR);
        var cow = test.spawn(EntityType.COW, target);
        test.assertTrue(!high(test, p), "Placed a roof through a cow");
        cow.discard();
        p.setPos(Vec3.atCenterOf(test.absolutePos(ORIGIN.south(6))));
        test.assertTrue(!high(test, p), "Extended outside reach");
        test.assertBlockPresent(Blocks.AIR, target);
        test.assertBlockPresent(Blocks.AIR, ORIGIN.above());
        test.assertTrue(p.getMainHandItem().getCount() == 2, "Charged for a failed extension");
        test.succeed();
    }

    private static boolean solidAt(GameTestHelper test, BlockPos pos, double x, double y, double z) {
        var shape = test.getBlockState(pos).getCollisionShape(test.getLevel(), test.absolutePos(pos));
        return Shapes.joinIsNotEmpty(shape, Shapes.box(x, y, z, x + .005, y + .005, z + .005), BooleanOp.AND);
    }

    @GameTest(template = "pool_test")
    public static void pitchAndCorners(GameTestHelper test) {
        test.setBlock(ORIGIN, pane(Direction.NORTH, false));
        test.setBlock(ORIGIN.east(), pane(Direction.NORTH, true));
        test.assertBlockProperty(ORIGIN, PROFILE, JOIN_RIGHT);
        test.assertTrue(solidAt(test, ORIGIN, .2, .8, .2) && !solidAt(test, ORIGIN, .2, .2, .2),
                "Straight slope has no hollow underside");
        test.setBlock(ORIGIN.north(), pane(Direction.EAST, false));
        test.assertBlockProperty(ORIGIN, PROFILE, HIP_RIGHT);
        test.assertTrue(!solidAt(test, ORIGIN, .2, .8, .2) && solidAt(test, ORIGIN, .2, .2, .2),
                "Hip did not slope downward");
        test.setBlock(ORIGIN.west(), pane(Direction.NORTH, false));
        test.assertBlockProperty(ORIGIN, PROFILE, THROUGH);
        test.setBlock(ORIGIN.west(), Blocks.AIR);
        test.assertBlockProperty(ORIGIN, PROFILE, HIP_RIGHT);
        test.setBlock(ORIGIN.north(), Blocks.AIR);
        test.setBlock(ORIGIN.south(), pane(Direction.WEST, true));
        test.assertBlockProperty(ORIGIN, PROFILE, VALLEY_LEFT);
        test.assertTrue(solidAt(test, ORIGIN, .2, .8, .8) && !solidAt(test, ORIGIN, .2, .2, .8),
                "Valley did not return upward");
        test.setBlock(ORIGIN.east(), Blocks.AIR);
        test.assertBlockProperty(ORIGIN, PROFILE, SINGLE);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void walkSlope(GameTestHelper test) {
        var start = ORIGIN.south();
        test.setBlock(start, pane(Direction.NORTH, false));
        test.setBlock(ORIGIN.above(), pane(Direction.NORTH, true));
        var p = builder(test);
        var foot = Vec3.atBottomCenterOf(test.absolutePos(start));
        p.setPos(foot.add(0, .8, .38));
        p.move(MoverType.PLAYER, new Vec3(0, -.9, 0));
        for (int i = 0; i < 12; i++) p.move(MoverType.PLAYER, new Vec3(0, -.08, -.115));
        test.assertTrue(p.getZ() < foot.z - .94 && p.getY() > foot.y + 1.8, "Stuck on a course seam");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void wrenchGlazing(GameTestHelper test) {
        var p = builder(test);
        var wet = pane(Direction.NORTH, true).setValue(WATERLOGGED, true);
        test.setBlock(ORIGIN, wet);
        test.setBlock(ORIGIN.west(), pane(Direction.NORTH, false));
        var cow = test.spawn(EntityType.COW, ORIGIN);
        wrench(test, p, ORIGIN, false);
        test.assertBlockProperty(ORIGIN, HORIZONTAL_FACING, Direction.NORTH);
        cow.discard();
        wrench(test, p, ORIGIN, false);
        test.assertBlockProperty(ORIGIN, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(ORIGIN, PROFILE, SINGLE);
        test.assertBlockProperty(ORIGIN.west(), PROFILE, SINGLE);
        test.assertBlockProperty(ORIGIN, WATERLOGGED, true);
        wrench(test, p, ORIGIN, true);
        test.assertBlockPresent(Blocks.WATER, ORIGIN);
        test.assertTrue(p.getInventory().countItem(wet.getBlock().asItem()) == 1, "Wrong wrench return");
        test.assertItemEntityCountIs(wet.getBlock().asItem(), ORIGIN, 2, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void shadeLevels(GameTestHelper test) {
        var clear = ORIGIN.above(2).west();
        var shade = ORIGIN.above(2).east();
        var level = test.getLevel();
        var pos = test.absolutePos(clear);
        var day = pane(Direction.NORTH, false);
        var night = pane(Direction.NORTH, true);
        test.setBlock(clear, day);
        test.setBlock(shade, night);
        test.assertTrue(day.propagatesSkylightDown(level, pos) && day.getLightBlock(level, pos) == 0,
                "Clear glass blocks daylight");
        test.assertTrue(!night.propagatesSkylightDown(level, pos) && night.getLightBlock(level, pos) == 15,
                "Smoked glass leaked light");
        test.assertTrue(!day.setValue(WATERLOGGED, true).propagatesSkylightDown(level, pos),
                "Ignored the water column");
        test.succeedWhen(() -> {
            int sun = level.getBrightness(LightLayer.SKY, pos.below());
            int dim = level.getBrightness(LightLayer.SKY, test.absolutePos(shade.below()));
            test.assertTrue(sun == 15 && dim > 0 && dim < sun, "Skylight readings " + sun + " and " + dim);
        });
    }

    @GameTest(template = "pool_test")
    public static void continuousStrip(GameTestHelper test) {
        var p = builder(test);
        var lamp = light(Direction.Axis.X);
        test.setBlock(ORIGIN, lamp.setValue(WATERLOGGED, true));
        p.setItemInHand(MAIN_HAND, new ItemStack(lamp.getBlock()));
        test.assertTrue(click(test, p, ORIGIN, Direction.EAST, new Vec3(.5, 0, 0)), "Could not extend light");
        test.assertBlockProperty(ORIGIN.east(), AXIS, Direction.Axis.X);
        test.assertTrue(test.getBlockState(ORIGIN).skipRendering(lamp, Direction.EAST)
                && !lamp.skipRendering(lamp, Direction.NORTH)
                && !lamp.skipRendering(light(Direction.Axis.Z), Direction.EAST), "Incorrect end caps");
        test.assertTrue(lamp.getLightEmission(test.getLevel(), test.absolutePos(ORIGIN)) == 14, "Lamp went dark");
        wrench(test, p, ORIGIN, false);
        test.assertTrue(test.getBlockState(ORIGIN).getValue(AXIS) != Direction.Axis.X, "Beam did not turn");
        test.assertBlockProperty(ORIGIN, WATERLOGGED, true);
        wrench(test, p, ORIGIN, true);
        test.assertBlockPresent(Blocks.WATER, ORIGIN);
        test.assertTrue(p.getInventory().countItem(lamp.getBlock().asItem()) == 1, "Recovered more than one light");
        test.succeed();
    }

    private static void transform(GameTestHelper test, BlockState state, Direction heading) {
        for (var turn : Rotation.values()) for (var mirror : Mirror.values()) {
            var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
            var vector = transform.apply(BlockPos.ZERO.relative(heading)).subtract(transform.apply(BlockPos.ZERO));
            var expected = Direction.fromDelta(vector.getX(), vector.getY(), vector.getZ());
            var changed = transform.apply(state);
            test.assertTrue(expected != null && changed.getValue(WATERLOGGED), "Lost transform or water");
            if (state.hasProperty(AXIS)) {
                test.assertTrue(changed.getValue(AXIS) == expected.getAxis(), "Wrong lamp axis");
            } else {
                test.assertTrue(changed.getValue(HORIZONTAL_FACING) == expected, "Slope faces wrong direction");
                var before = state.getValue(PROFILE);
                test.assertTrue(changed.getValue(PROFILE) == (mirror == Mirror.NONE ? before : before.reflected()),
                        "Incorrect mirrored corner");
            }
        }
    }

    @GameTest(template = "pool_test")
    public static void transformedGlass(GameTestHelper test) {
        for (var dir : Direction.values()) {
            transform(test, light(dir.getAxis()).setValue(WATERLOGGED, true), dir);
            if (!dir.getAxis().isHorizontal()) continue;
            for (var shape : SkylightProfile.values()) for (var smoked : new boolean[] {false, true})
                transform(test, pane(dir, smoked).setValue(PROFILE, shape).setValue(WATERLOGGED, true), dir);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void printGlazing(GameTestHelper test) {
        var level = test.getLevel();
        var at = test.absolutePos(ORIGIN);
        var source = pane(Direction.NORTH, false).setValue(PROFILE, VALLEY_LEFT).setValue(WATERLOGGED, true);
        for (var target : new BlockState[] {source, light(Direction.Axis.Y).setValue(WATERLOGGED, true)}) {
            test.setBlock(ORIGIN, Blocks.AIR);
            BlockHelper.placeSchematicBlock(level, target, at, new ItemStack(target.getBlock()), null);
            test.assertBlockProperty(ORIGIN, WATERLOGGED, false);
            if (target.hasProperty(PROFILE)) test.assertBlockProperty(ORIGIN, PROFILE, SINGLE);
            test.setBlock(ORIGIN, Blocks.WATER);
            BlockHelper.placeSchematicBlock(level, target, at, new ItemStack(target.getBlock()), null);
            test.assertBlockProperty(ORIGIN, WATERLOGGED, true);
            level.destroyBlock(at, true);
            test.assertBlockPresent(Blocks.WATER, ORIGIN);
            test.assertItemEntityCountIs(target.getBlock().asItem(), ORIGIN, 2, 1);
        }
        test.succeed();
    }

    @GameTest(template = "meridian", batch = "glasshouse")
    public static void rebuildMeridianRoof(GameTestHelper test) {
        // Record the finished profiles. The builder supplies only items, directions and clicks.
        var expected = new java.util.LinkedHashMap<BlockPos, BlockState>();
        for (int y = 7; y <= 10; y++) for (int z = 0; z <= 8; z++) for (int x = 0; x <= 14; x++) {
            var target = new BlockPos(x, y, z);
            var state = test.getBlockState(target);
            if (!state.isAir()) expected.put(target, state);
        }
        test.assertTrue(expected.size() == 135, "Missing roof cells");
        for (var pos : expected.keySet()) test.setBlock(pos, Blocks.AIR);
        var p = builder(test);
        for (var entry : expected.entrySet()) {
            var target = entry.getKey();
            var state = entry.getValue();
            if (!state.hasProperty(PROFILE)) continue;
            var dir = state.getValue(HORIZONTAL_FACING);
            p.setYRot(dir.toYRot());
            p.setPos(Vec3.atBottomCenterOf(test.absolutePos(target.relative(dir.getOpposite(), 2).below())));
            p.setItemInHand(MAIN_HAND, new ItemStack(state.getBlock()));
            var source = target.below();
            var point = new Vec3(0, .5, 0);
            if (target.getY() > 7) {
                source = source.relative(dir.getOpposite());
                point = new Vec3(dir.getStepX() * .3, .35, dir.getStepZ() * .3);
            }
            test.assertTrue(click(test, p, source, Direction.UP, point) && p.getMainHandItem().isEmpty(),
                    "Could not extend to " + target);
            test.assertBlockProperty(target, HORIZONTAL_FACING, dir);
        }
        var member = new BlockPos(4, 10, 4);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(member.south(2))));
        p.setItemInHand(MAIN_HAND, new ItemStack(block("brass_ridge_light")));
        test.assertTrue(click(test, p, member.north(), Direction.SOUTH, new Vec3(0, .45, .5)),
                "Could not anchor the first light");
        for (int i = 0; i < 3 && test.getBlockState(member).getValue(AXIS) != Direction.Axis.X; i++)
            wrench(test, p, member, false);
        p.setItemInHand(MAIN_HAND, new ItemStack(block("brass_ridge_light"), 6));
        for (int i = 1; i <= 6; i++) {
            var target = member.east(i);
            p.setPos(Vec3.atBottomCenterOf(test.absolutePos(target.south(2))));
            test.assertTrue(click(test, p, target.west(), Direction.EAST, new Vec3(.5, 0, 0)),
                    "Could not extend ridge to " + target);
        }
        test.assertTrue(p.getMainHandItem().isEmpty(), "Ridge cost changed");
        for (var entry : expected.entrySet()) {
            var actual = test.getBlockState(entry.getKey());
            test.assertTrue(actual == entry.getValue(), "Roof differs at " + entry.getKey() + ": " + actual);
        }
        test.succeed();
    }

    @GameTest(template = "meridian", batch = "glasshouse")
    public static void meridianBaths(GameTestHelper test) {
        // GameTestInfo.placeStructure clears scheduled block ticks, including the vanilla soul sand
        // checks. Refill each bottom source once, exactly as a builder finishing a dry print would.
        for (int x : new int[] {5, 9}) {
            var base = new BlockPos(x, 1, 4);
            test.assertBlockPresent(Blocks.SOUL_SAND, base);
            test.assertTrue(test.getBlockState(base.above()).getFluidState().isSource(), "Dry bubble jet");
            test.setBlock(base.above(), Blocks.AIR);
            test.setBlock(base.above(), Blocks.WATER);
        }
        test.runAfterDelay(32, () -> {
            int cost = 0, wet = 0, clear = 0, smoked = 0, hips = 0, lights = 0;
            var level = test.getLevel();
            var sky = block("brass_skylight");
            var shade = block("smoked_brass_skylight");
            var ridge = block("brass_ridge_light");
            for (var pos : BlockPos.betweenClosed(0, 1, 0, 14, 10, 10)) {
                var state = test.getBlockState(pos);
                if (state.isAir()) continue;
                if (state.getFluidState().isSource()) wet++;
                if (state.is(Blocks.WATER) || state.is(Blocks.BUBBLE_COLUMN)) continue;
                var price = ItemRequirement.of(state, null);
                test.assertTrue(!price.isEmpty() && !price.isInvalid() && price.getRequiredItems().size() == 1,
                        "Printer cost unavailable at " + pos);
                var stack = price.getRequiredItems().getFirst().stack;
                test.assertTrue(stack.is(state.getBlock().asItem()) && stack.getCount() == 1, "Wrong item for " + state);
                cost++;
                if (state.is(ridge)) lights++;
                if (!state.hasProperty(PROFILE)) continue;
                if (state.is(sky)) clear++;
                if (state.is(shade)) smoked++;
                var abs = test.absolutePos(pos);
                var actual = Block.updateFromNeighbourShapes(state, level, abs);
                test.assertTrue(actual == state, "Stale profile at " + pos);
                var profile = state.getValue(PROFILE);
                if (profile == HIP_LEFT || profile == HIP_RIGHT) hips++;
                test.assertTrue(!level.getBlockTicks().hasScheduledTick(abs, state.getBlock()), "Idle roof tick");
            }
            test.assertTrue(cost == 611 && wet == 90 && clear == 72 && smoked == 56 && hips == 16 && lights == 24,
                    "Meridian count mismatch: " + cost + ", " + wet + ", " + clear + ", " + smoked + ", " + hips + ", " + lights);
            for (int x : new int[] {5, 9}) for (int y = 2; y <= 3; y++) {
                var jet = new BlockPos(x, y, 4);
                test.assertBlockPresent(Blocks.BUBBLE_COLUMN, jet);
                test.assertBlockProperty(jet, DRAG, false);
            }
            for (var access : new BlockPos[] {new BlockPos(3, 3, 4), new BlockPos(11, 3, 4), new BlockPos(7, 3, 6)}) {
                test.assertBlockPresent(block("brass_pool_ladder"), access);
                test.assertBlockPresent(Blocks.AIR, access.above());
                test.assertBlockPresent(Blocks.AIR, access.above(2));
            }
            for (var pos : BlockPos.betweenClosed(6, 4, 7, 8, 5, 8)) test.assertBlockPresent(Blocks.AIR, pos);
            test.succeed();
        });
    }
}
