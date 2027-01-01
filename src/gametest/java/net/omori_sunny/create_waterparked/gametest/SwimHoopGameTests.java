package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.HoopContacts;
import net.omori_sunny.create_waterparked.content.pool.HoopFrame;
import net.omori_sunny.create_waterparked.content.pool.HoopPiece;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class SwimHoopGameTests {
    private static final BlockPos ROOT = new BlockPos(2, 2, 2);
    private static final BlockPos SENSOR = ROOT.above();
    private static final HoopFrame FRAME = HoopFrame.INSTANCE;

    private static Block hoop() {
        return BuiltInRegistries.BLOCK.getOptional(
                ResourceLocation.fromNamespaceAndPath("create_waterparked", "brass_swim_hoop")).orElseThrow();
    }

    private static Player builder(GameTestHelper test, BlockPos root) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(root.south(2))));
        p.setYRot(180);
        p.setItemInHand(MAIN_HAND, new ItemStack(hoop()));
        return p;
    }

    private static boolean place(GameTestHelper test, Player p, BlockPos root) {
        var floor = test.absolutePos(root.below());
        var hit = new BlockHitResult(Vec3.atCenterOf(floor).add(0, .5, 0), Direction.UP, floor, false);
        return p.getMainHandItem().getItem().useOn(new UseOnContext(p, MAIN_HAND, hit)).consumesAction();
    }

    private static void wrench(GameTestHelper test, Player player, BlockPos pos, boolean sneak) {
        var at = test.absolutePos(pos);
        player.setShiftKeyDown(sneak);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.SOUTH, at, false);
        AllItems.WRENCH.get().useOn(new UseOnContext(player, MAIN_HAND, hit));
    }

    private static void pool(GameTestHelper test) {
        for (var pos : BlockPos.betweenClosed(0, 1, 0, 4, 4, 4))
            test.setBlock(pos, pos.getY() == 1 ? Blocks.STONE : Blocks.WATER);
        test.setBlock(ROOT.below(), Blocks.REDSTONE_LAMP);
    }

    private static Player setup(GameTestHelper test) {
        pool(test);
        var p = builder(test, ROOT);
        test.assertTrue(place(test, p, ROOT) && p.getMainHandItem().isEmpty(), "Could not place hoop in pool");
        frame(test, ROOT, Direction.NORTH, true);
        return p;
    }

    private static void frame(GameTestHelper test, BlockPos root, Direction facing, boolean wet) {
        for (var piece : HoopPiece.values()) {
            var pos = piece.at(root, facing);
            test.assertBlockPresent(hoop(), pos);
            test.assertBlockProperty(pos, HORIZONTAL_FACING, facing);
            test.assertBlockProperty(pos, FRAME.getPIECE(), piece);
            test.assertBlockProperty(pos, WATERLOGGED, wet);
            var state = test.getBlockState(pos);
            var box = state.getCollisionShape(test.getLevel(), test.absolutePos(pos));
            test.assertTrue(box.isEmpty() == (piece == HoopPiece.CENTER), "Misplaced rim collision at " + pos);
        }
    }

    private static Player swimmer(GameTestHelper test, Vec3 center) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPose(Pose.SWIMMING);
        p.setSprinting(true);
        p.setPos(center.add(0, -.3, 0));
        // Vanilla records the previous eye fluid at the start of each tick.
        p.baseTick();
        p.baseTick();
        test.assertTrue(p.isSwimming() && p.isUnderWater() && p.getPose() == Pose.SWIMMING, "Not submerged");
        test.assertTrue(Math.abs(p.getBbWidth() - .6) < .001 && Math.abs(p.getBbHeight() - .6) < .001,
                "Unexpected swimming dimensions");
        return p;
    }

    private static void contact(GameTestHelper test, Player p, double x, double y, double z) {
        var pos = test.absolutePos(SENSOR);
        p.setPos(Vec3.atCenterOf(pos).add(x, y - .3, z));
        test.getBlockState(SENSOR).entityInside(test.getLevel(), pos, p);
    }

    private static void swim(GameTestHelper test, boolean reverse, double across, double rise) {
        var gate = Vec3.atCenterOf(test.absolutePos(SENSOR));
        int sign = reverse ? -1 : 1;
        var p = swimmer(test, gate.add(across, rise, -.9 * sign));
        for (int step = 1; step <= 10; step++) {
            p.move(MoverType.PLAYER, new Vec3(0, 0, .18 * sign));
            test.assertTrue(Math.abs(p.getZ() - gate.z - (.18 * step - .9) * sign) < .002, "Rim blocked swimmer");
            if (step <= 6) test.assertBlockProperty(ROOT, TRIGGERED, false);
        }
        test.assertBlockProperty(ROOT, TRIGGERED, true);
        test.assertBlockProperty(ROOT.below(), LIT, true);
    }

    @GameTest(template = "pool_test")
    public static void bothDirections(GameTestHelper test) {
        setup(test);
        swim(test, false, 0, 0);
        test.runAfterDelay(9, () -> test.assertBlockProperty(ROOT, TRIGGERED, true));
        test.runAfterDelay(11, () -> test.assertBlockProperty(ROOT, TRIGGERED, false));
        test.runAfterDelay(16, () -> {
            test.assertBlockProperty(ROOT.below(), LIT, false);
            swim(test, true, 0, 0);
        });
        test.runAfterDelay(28, () -> {
            test.assertBlockProperty(ROOT, TRIGGERED, false);
            test.assertTrue(!test.getLevel().getBlockTicks().hasScheduledTick(test.absolutePos(ROOT), hoop()),
                    "Idle foot still ticking");
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void powerThroughFloor(GameTestHelper test) {
        setup(test);
        var lamp = ROOT.below().east();
        test.setBlock(ROOT.below(), Blocks.STONE);
        test.setBlock(lamp, Blocks.REDSTONE_LAMP);
        var p = swimmer(test, Vec3.atCenterOf(test.absolutePos(SENSOR)));
        for (double depth : new double[] {-.55, -.15, .15, .55}) contact(test, p, 0, 0, depth);
        test.assertBlockProperty(lamp, LIT, true);
        test.runAfterDelay(16, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void swimmingClearance(GameTestHelper test) {
        setup(test);
        swim(test, false, .65, 0);
        test.runAfterDelay(16, () -> swim(test, true, -.65, 0));
        test.runAfterDelay(32, () -> swim(test, true, .35, .35));
        test.runAfterDelay(48, () -> {
            swim(test, false, 0, -.64);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void invalidPasses(GameTestHelper test) {
        setup(test);
        var pos = test.absolutePos(SENSOR);
        var gate = Vec3.atCenterOf(pos);
        var p = swimmer(test, gate);
        var ball = test.spawn(EntityType.SNOWBALL, SENSOR);
        test.getBlockState(SENSOR).entityInside(test.getLevel(), pos, ball);
        ball.discard();
        for (double depth : new double[] {-.5, 0, .5}) contact(test, p, .73, 0, depth);
        for (double depth : new double[] {-.5, 0, .5}) contact(test, p, .51, .43, depth);
        contact(test, p, 0, 0, -.5);
        contact(test, p, 0, 0, 0);
        contact(test, p, 0, 0, -.5); // Back out.
        p.setSwimming(false); // A crawling player can have the same 0.6 × 0.6 pose.
        for (double depth : new double[] {-.5, 0, .5}) contact(test, p, 0, 0, depth);
        p.setSwimming(true);
        contact(test, p, 0, 0, -.5);
        contact(test, p, 0, 1.15, 0); // Surface above the opening.
        contact(test, p, 0, 0, .5);
        var respawn = swimmer(test, gate);
        respawn.setId(p.getId());
        contact(test, respawn, 0, 0, 0);
        contact(test, respawn, 0, 0, -.5);
        test.assertBlockProperty(ROOT, TRIGGERED, false);
        test.assertTrue(HoopContacts.Companion.pending(test.getLevel(), pos) == 1, "Expected one pending visit");
        test.runAfterDelay(9, () -> {
            test.assertTrue(HoopContacts.Companion.pending(test.getLevel(), pos) == 0, "Stale crossing retained");
            contact(test, respawn, 0, 0, .5);
            for (int i = 0; i < 20; i++) contact(test, respawn, 0, 0, 0);
            test.assertBlockProperty(ROOT, TRIGGERED, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void turnAndRecover(GameTestHelper test) {
        var p = setup(test);
        test.setBlock(SENSOR.north(), Blocks.GLASS);
        wrench(test, p, SENSOR.east(), false);
        frame(test, ROOT, Direction.NORTH, true);
        test.assertBlockPresent(Blocks.GLASS, SENSOR.north());
        test.setBlock(SENSOR.north(), Blocks.WATER);
        wrench(test, p, SENSOR.east(), false);
        frame(test, ROOT, Direction.EAST, true);
        for (var part : HoopPiece.values()) {
            if (part.getSide() == 0) continue;
            test.assertBlockPresent(Blocks.WATER, part.at(ROOT, Direction.NORTH));
        }
        wrench(test, p, SENSOR.north(), true);
        for (var part : HoopPiece.values()) {
            var state = test.getBlockState(part.at(ROOT, Direction.EAST));
            test.assertTrue(state.is(Blocks.WATER) && state.getFluidState().isSource(), "Wrench lost water");
        }
        test.assertTrue(p.getInventory().countItem(hoop().asItem()) == 1, "Wrench did not recover exactly one hoop");
        test.assertItemEntityCountIs(hoop().asItem(), ROOT, 3, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void refusedAssembly(GameTestHelper test) {
        var p = builder(test, ROOT);
        test.setBlock(ROOT.below(), Blocks.OAK_FENCE);
        test.assertTrue(!place(test, p, ROOT), "Partial support accepted");
        test.setBlock(ROOT.below(), Blocks.STONE);
        var corner = SENSOR.above().west();
        test.setBlock(corner, Blocks.GLASS);
        test.assertTrue(!place(test, p, ROOT), "Overwrote a corner");
        test.assertBlockPresent(Blocks.GLASS, corner);
        test.setBlock(corner, Fluids.FLOWING_WATER.getFlowing(4, false).createLegacyBlock());
        test.assertTrue(!place(test, p, ROOT), "Replaced flowing water");
        test.setBlock(corner, Blocks.AIR);
        var cow = test.spawn(EntityType.COW, SENSOR.east());
        test.assertTrue(!place(test, p, ROOT), "Placed a rim inside a mob");
        cow.discard();
        var stack = p.getMainHandItem();
        stack.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(FRAME.getPIECE(), HoopPiece.CENTER));
        test.assertTrue(!place(test, p, ROOT), "Item component created free sensor");
        stack.remove(DataComponents.BLOCK_STATE);
        test.assertTrue(stack.getCount() == 1, "Failed placement charged the player");
        for (var part : HoopPiece.values()) test.assertBlockNotPresent(hoop(), part.at(ROOT, Direction.NORTH));
        test.assertTrue(place(test, p, ROOT), "Dry display rejected");
        frame(test, ROOT, Direction.NORTH, false);
        var dry = test.makeMockPlayer(GameType.SURVIVAL);
        dry.setPose(Pose.SWIMMING);
        dry.setSwimming(true);
        for (double depth : new double[] {-.5, 0, .5}) contact(test, dry, 0, 0, depth);
        test.assertBlockProperty(ROOT, TRIGGERED, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void sourceRecovery(GameTestHelper test) {
        setup(test);
        test.setBlock(ROOT.below(), Blocks.AIR);
        for (var part : HoopPiece.values()) test.assertBlockPresent(Blocks.WATER, part.at(ROOT, Direction.NORTH));
        test.assertItemEntityCountIs(hoop().asItem(), ROOT, 3, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void rimMining(GameTestHelper test) {
        setup(test);
        test.getLevel().destroyBlock(test.absolutePos(SENSOR.west()), true);
        for (var part : HoopPiece.values()) test.assertBlockPresent(Blocks.WATER, part.at(ROOT, Direction.NORTH));
        test.assertItemEntityCountIs(hoop().asItem(), ROOT, 3, 1);
        var p = builder(test, ROOT);
        test.assertTrue(place(test, p, ROOT), "Could not rebuild after mining");
        var at = SENSOR.east();
        var state = test.getBlockState(at);
        state.onDestroyedByPlayer(test.getLevel(), test.absolutePos(at), p, false, state.getFluidState());
        test.assertItemEntityCountIs(hoop().asItem(), ROOT, 3, 1);
        test.assertBlockPresent(Blocks.WATER, ROOT);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void hoopPrinting(GameTestHelper test) {
        setup(test);
        var level = test.getLevel();
        var base = test.absolutePos(ROOT);
        var foot = test.getBlockState(ROOT);
        for (var piece : HoopPiece.values()) {
            var pos = piece.at(base, Direction.NORTH);
            var state = level.getBlockState(pos);
            var cost = ItemRequirement.of(state, null);
            if (piece == HoopPiece.BASE)
                test.assertTrue(!cost.isInvalid() && cost.getRequiredItems().size() == 1 &&
                        cost.getRequiredItems().getFirst().matches(new ItemStack(hoop())), "Missing item cost");
            else test.assertTrue(cost.isInvalid(), "Free-standing rim in schematic");
            test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos), "Movable frame");
            for (var turn : Rotation.values()) for (var mirror : Mirror.values()) {
                var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                var moved = transform.apply(state);
                var parent = moved.getValue(FRAME.getPIECE()).base(transform.apply(pos), moved.getValue(HORIZONTAL_FACING));
                test.assertTrue(parent.equals(transform.apply(base)), "Wrong frame after a schematic transform");
            }
        }
        level.destroyBlock(base, false);
        BlockHelper.placeSchematicBlock(level, foot.setValue(TRIGGERED, true), base, new ItemStack(hoop()), null);
        frame(test, ROOT, Direction.NORTH, true);
        test.assertBlockProperty(ROOT, TRIGGERED, false);
        var turned = foot.setValue(HORIZONTAL_FACING, Direction.EAST);
        BlockHelper.placeSchematicBlock(level, turned, base, new ItemStack(hoop()), null);
        frame(test, ROOT, Direction.EAST, true);
        for (var piece : HoopPiece.values()) {
            if (piece.getSide() != 0) test.assertBlockPresent(Blocks.WATER, piece.at(ROOT, Direction.NORTH));
        }
        level.destroyBlock(base, false);
        for (var part : HoopPiece.values()) test.setBlock(part.at(ROOT, Direction.NORTH), Blocks.AIR);
        BlockHelper.placeSchematicBlock(level, foot, base, new ItemStack(hoop()), null);
        frame(test, ROOT, Direction.NORTH, false);
        test.succeed();
    }

    private static void auditCourse(GameTestHelper test) {
        int materials = 0;
        int wet = 0;
        int water = 0;
        int generated = 0;
        for (var pos : BlockPos.betweenClosed(0, 1, 0, 22, 8, 10)) {
            var state = test.getBlockState(pos);
            if (state.isAir()) continue;
            if (state.is(Blocks.WATER)) {
                test.assertTrue(state.getFluidState().isSource(), "Flowing water at " + pos);
                water++;
                continue;
            }
            if (state.getFluidState().isSource()) wet++;
            var cost = ItemRequirement.of(state, null);
            if (state.is(hoop()) && state.getValue(FRAME.getPIECE()) != HoopPiece.BASE) {
                test.assertTrue(cost.isInvalid(), "Extra hoop cost at " + pos);
                generated++;
                continue;
            }
            test.assertTrue(!cost.isInvalid() && !cost.isEmpty() && cost.getRequiredItems().size() == 1,
                    "Unexpected printer cost at " + pos);
            var stack = cost.getRequiredItems().getFirst().stack;
            test.assertTrue(stack.is(state.getBlock().asItem()) && stack.getCount() == 1, "Wrong item for " + state);
            materials++;
        }
        test.assertTrue(materials == 636 && water == 485 && wet == 47 && generated == 24, "Recheck Reef Run materials");
        for (var pos : BlockPos.betweenClosed(2, 6, 2, 20, 6, 8))
            test.assertTrue(test.getBlockState(pos).isAir(), "Blocked surface at " + pos);
    }

    @GameTest(template = "reef_run", batch = "slalom_lane", timeoutTicks = 155)
    public static void reefRun(GameTestHelper test) {
        var feet = new BlockPos[] {new BlockPos(5, 2, 4), new BlockPos(11, 2, 6), new BlockPos(17, 2, 4)};
        test.runAfterDelay(5, () -> {
            auditCourse(test);
            for (var base : feet) frame(test, base, Direction.EAST, true);
        });
        var start = Vec3.atCenterOf(test.absolutePos(new BlockPos(3, 3, 4)));
        var p = swimmer(test, start);
        // Follow the two bends one swimming step per tick, including the diagonals at each rim.
        for (int i = 1; i <= 80; i++) {
            int step = i;
            test.runAfterDelay(5 + step, () -> {
                double dz = step <= 10 || step > 70 ? 0 : step <= 40 ? 1.0 / 15 : -1.0 / 15;
                p.baseTick();
                p.move(MoverType.PLAYER, new Vec3(.2, 0, dz));
                test.assertTrue(Math.abs(p.getX() - start.x - .2 * step) < .002 && p.isUnderWater(),
                        "Slalom blocked at step " + step);
                if (step == 13 || step == 43 || step == 73) {
                    var base = feet[(step - 13) / 30];
                    test.assertBlockProperty(base, TRIGGERED, true);
                    test.assertBlockProperty(base.below(), LIT, true);
                }
            });
        }
        test.runAfterDelay(99, () -> {
            for (var base : feet) {
                test.assertBlockProperty(base, TRIGGERED, false);
                test.assertBlockProperty(base.below(), LIT, false);
            }
            test.succeed();
        });
    }

    @GameTest(template = "reef_run", batch = "slalom_seam", timeoutTicks = 180)
    public static void hoopSeam(GameTestHelper test) {
        var level = test.getLevel();
        int x = 3; // Leaves the entire span above the water for all sixteen batch origins.
        while ((test.absolutePos(new BlockPos(x, 6, 5)).getX() & 15) != 15) x++;
        var base = new BlockPos(x, 6, 5);
        var edge = base.east();
        var player = builder(test, base);
        test.setBlock(base.below(), Blocks.STONE);
        test.setBlock(edge, Blocks.WATER);
        test.assertTrue(place(test, player, base), "Could not bridge a loaded seam");
        var panel = test.getBlockState(edge);
        test.assertTrue(panel.is(hoop()) && panel.getValue(WATERLOGGED), "Lost source at boundary");
        test.runAfterDelay(6, () -> {
            test.assertTrue(level.getBlockTicks().hasScheduledTick(test.absolutePos(edge), hoop()), "Missing seam check");
            level.destroyBlock(test.absolutePos(base), true);
            test.assertBlockPresent(Blocks.WATER, edge);
            test.assertItemEntityCountIs(hoop().asItem(), base, 2, 1);
            // Recreate the state a missing neighbor restores after the foot was dismantled.
            test.setBlock(edge, panel);
        });
        test.runAfterDelay(132, () -> {
            test.assertBlockPresent(Blocks.WATER, edge);
            test.assertTrue(test.getBlockState(edge).getFluidState().isSource(), "Orphan lost its water");
            var far = test.absolutePos(base).east(1_000_000);
            test.assertTrue(!level.isLoaded(far) && !FRAME.complete(level, far, Direction.NORTH, true, false) &&
                    !level.isLoaded(far), "A frame check loaded the missing chunk");
            test.succeed();
        });
    }
}
