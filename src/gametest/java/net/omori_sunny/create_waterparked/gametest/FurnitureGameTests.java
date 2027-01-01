package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.Backrest;
import net.omori_sunny.create_waterparked.content.pool.BrassCafeTableBlock;
import net.omori_sunny.create_waterparked.content.pool.PoolBenchBlock;
import net.omori_sunny.create_waterparked.content.pool.SunLoungerBlock;

import java.util.List;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class FurnitureGameTests {
    private static final BlockPos CENTER = new BlockPos(2, 2, 2);
    private static final String BENCH = "slatted_pool_bench";
    private static final String TABLE = "brass_cafe_table";
    private static final String[] SEATS = {BENCH, "red_sun_lounger", "cyan_sun_lounger", "yellow_sun_lounger"};

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", name)).orElseThrow();
    }

    private static BlockHitResult hit(BlockPos pos, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(pos).relative(face, .5), face, pos, false);
    }

    private static void use(GameTestHelper test, BlockPos relative, Player player) {
        test.useBlock(relative, player, hit(test.absolutePos(relative), Direction.UP));
    }

    private static SeatEntity sit(GameTestHelper test, BlockPos relative, Player player) {
        var pos = test.absolutePos(relative);
        use(test, relative, player);
        test.assertTrue(player.getVehicle() instanceof SeatEntity && SeatBlock.isSeatOccupied(test.getLevel(), pos),
                "Guest did not board a Create seat at " + relative);
        var seat = (SeatEntity) player.getVehicle();
        seat.positionRider(player);
        var exit = seat.getDismountLocationForPassenger(player);
        test.assertTrue(DismountHelper.canDismountTo(test.getLevel(), exit, player, Pose.STANDING), "Blocked dismount");
        return seat;
    }

    @GameTest(template = "pool_test")
    public static void connectedBenches(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(CENTER);
        var bench = block(BENCH);
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var other = test.makeMockPlayer(GameType.SURVIVAL);
        var left = PoolBenchBlock.Companion.getLEFT();
        var right = PoolBenchBlock.Companion.getRIGHT();
        for (int dx = -1; dx <= 1; dx++) test.setBlock(CENTER.offset(dx, -1, 0), Blocks.STONE);
        test.setBlock(CENTER, bench.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.NORTH));
        other.setYRot(90);
        for (var face : new Direction[]{Direction.WEST, Direction.EAST}) {
            var ctx = new BlockPlaceContext(other, MAIN_HAND, new ItemStack(bench), hit(pos, face));
            var side = bench.getStateForPlacement(ctx);
            test.assertTrue(side != null && side.getValue(HORIZONTAL_FACING) == Direction.NORTH, "End did not align");
            test.setBlock(CENTER.relative(face), side);
        }
        test.assertBlockProperty(CENTER, left, true);
        test.assertBlockProperty(CENTER, right, true);
        test.assertBlockProperty(CENTER.west(), left, false);
        test.assertBlockProperty(CENTER.east(), right, false);

        var first = sit(test, CENTER, guest);
        use(test, CENTER, other);
        test.assertTrue(!other.isPassenger() && first.hasPassenger(guest), "Second player stole the seat");
        test.assertTrue(level.getEntitiesOfClass(SeatEntity.class, new AABB(pos)).size() == 1, "Duplicate seat");
        other.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        var ctx = new UseOnContext(other, MAIN_HAND, hit(pos, Direction.UP));
        var wrench = (IWrenchable) bench;
        var here = test.getBlockState(CENTER);
        test.assertTrue(wrench.onWrenched(here, ctx) == InteractionResult.FAIL &&
            wrench.onSneakWrenched(here, ctx) == InteractionResult.FAIL, "Occupied bench moved");
        test.assertTrue(other.getInventory().countItem(bench.asItem()) == 0, "Wrench duplicated occupied bench");
        other.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        var adjacent = sit(test, CENTER.west(), other);
        var exit = first.getDismountLocationForPassenger(guest);
        guest.stopRiding();
        test.assertTrue(!guest.isPassenger() && guest.position().distanceToSqr(exit) < 1e-6, "Dismount location changed");
        first.tick();
        test.assertTrue(!SeatBlock.isSeatOccupied(level, pos), "Empty seat persisted");
        guest.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        AllItems.WRENCH.get().useOn(new UseOnContext(guest, MAIN_HAND, hit(pos, Direction.UP)));
        test.assertBlockProperty(CENTER, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(CENTER, left, false);
        test.assertBlockProperty(CENTER, right, false);
        test.assertBlockProperty(CENTER.west(), right, false);
        test.assertBlockProperty(CENTER.east(), left, false);
        test.assertTrue(adjacent.hasPassenger(other), "Armrest update ejected the adjacent guest");
        test.setBlock(CENTER.west().below(), Blocks.AIR);
        test.assertTrue(!other.isPassenger() && !adjacent.isAlive(), "Broken bench left a rider attached");
        test.assertItemEntityCountIs(bench.asItem(), CENTER.west(), 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void loungerClearance(GameTestHelper test) {
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var attendant = test.makeMockPlayer(GameType.SURVIVAL);
        var chair = block("cyan_sun_lounger");
        var back = SunLoungerBlock.Companion.getBACKREST();
        var pos = test.absolutePos(CENTER);
        var level = test.getLevel();
        test.setBlock(CENTER.below(), Blocks.STONE);
        test.setBlock(CENTER, chair);
        attendant.setShiftKeyDown(true);
        for (var pose : new Backrest[]{Backrest.RAISED, Backrest.RECLINED, Backrest.FLAT}) {
            test.assertBlockProperty(CENTER, back, pose);
            var seat = sit(test, CENTER, guest);
            use(test, CENTER, attendant);
            test.assertBlockProperty(CENTER, back, pose);
            guest.stopRiding();
            seat.tick();
            use(test, CENTER, attendant);
        }
        test.assertBlockProperty(CENTER, back, Backrest.RAISED);
        test.setBlock(CENTER.above(2), Blocks.STONE);
        use(test, CENTER, guest);
        test.assertTrue(!guest.isPassenger() && !SeatBlock.isSeatOccupied(level, pos), "Low ceiling trapped a guest");
        test.setBlock(CENTER.above(2), Blocks.WATER);
        use(test, CENTER, guest);
        test.assertTrue(!guest.isPassenger(), "Wet standing headroom");
        test.setBlock(CENTER.above(2), Blocks.AIR);
        test.setBlock(CENTER.above(), Blocks.STONE);
        test.assertBlockProperty(CENTER, back, Backrest.RECLINED);
        use(test, CENTER, attendant);
        use(test, CENTER, attendant);
        test.assertBlockProperty(CENTER, back, Backrest.RECLINED);
        test.setBlock(CENTER.above(), Blocks.WATER);
        use(test, CENTER, guest);
        test.assertTrue(!guest.isPassenger(), "Allowed seating with a submerged head");
        test.setBlock(CENTER.above(), Blocks.AIR);
        test.setBlock(CENTER.south(), Blocks.STONE);
        var wet = (SimpleWaterloggedBlock) chair;
        test.assertTrue(wet.placeLiquid(level, pos, test.getBlockState(CENTER), Fluids.WATER.getSource(false)), "Water rejected");
        var active = sit(test, CENTER, guest);
        test.setBlock(CENTER.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, CENTER);
        test.assertTrue(!guest.isPassenger() && !active.isAlive(), "Wet seat survived removal");
        test.assertItemEntityCountIs(chair.asItem(), CENTER, 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void furnitureIsNotCreateDyeInput(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(CENTER);
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        var key = ResourceLocation.fromNamespaceAndPath("create", "seats");
        var vanillaSeats = TagKey.create(Registries.BLOCK, key);
        var seatItems = TagKey.create(Registries.ITEM, key);
        test.setBlock(CENTER.below(), Blocks.STONE);
        for (var id : SEATS) {
            var chair = block(id);
            test.setBlock(CENTER, chair);
            var state = test.getBlockState(CENTER);
            var item = chair.asItem();
            test.assertTrue(!state.is(vanillaSeats) && !new ItemStack(item).is(seatItems), "Leaked into Create seat tags");
            test.assertTrue(item instanceof BlockItem part && part.getBlock() == chair &&
                    BuiltInRegistries.ITEM.getKey(item).equals(BuiltInRegistries.BLOCK.getKey(chair)), "Wrong seat item");
            test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos), "Mobile chair could transport guests");
            for (var color : DyeColor.values()) {
                var dye = new ItemStack(DyeItem.byColor(color), 2);
                guest.setItemInHand(MAIN_HAND, dye);
                use(test, CENTER, guest);
                test.assertTrue(test.getBlockState(CENTER) == state && !guest.isPassenger() && dye.getCount() == 2,
                        "Dye changed " + id + " into a different seat");
            }
            var automated = FakePlayerFactory.getMinecraft(level);
            use(test, CENTER, automated);
            use(test, CENTER, test.makeMockPlayer(GameType.SPECTATOR));
            test.assertTrue(!SeatBlock.isSeatOccupied(level, pos), "Spectator or machine took a seat");
        }
        var calf = test.spawnWithNoFreeWill(EntityType.COW, CENTER);
        calf.setBaby(true);
        calf.setDeltaMovement(.0, -.5, .0);
        test.getBlockState(CENTER).getBlock().updateEntityAfterFallOn(level, calf);
        test.assertTrue(!calf.isPassenger() && calf.getDeltaMovement().y == 0, "Chair captured or bounced a mob");
        calf.discard();
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void furnitureTransforms(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var level = test.getLevel();
        for (var name : new String[]{BENCH, TABLE, "red_sun_lounger", "cyan_sun_lounger", "yellow_sun_lounger"}) {
            var item = block(name);
            test.assertTrue(level.getRecipeManager().byKey(BuiltInRegistries.BLOCK.getKey(item)).isPresent(), "No recipe " + name);
            for (var state : item.getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(copy == state && !state.hasBlockEntity(), "Lost furniture properties");
                for (var mirror : Mirror.values()) {
                    var turn = Rotation.CLOCKWISE_90;
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                    var moved = transform.apply(copy);
                    test.assertTrue(moved == state.mirror(mirror).rotate(level, pos, turn), "Create transform " + state);
                    test.assertTrue(moved.getValue(WATERLOGGED) == state.getValue(WATERLOGGED), "Lost furniture water");
                    if (item instanceof PoolBenchBlock) {
                        var left = PoolBenchBlock.Companion.getLEFT();
                        var right = PoolBenchBlock.Companion.getRIGHT();
                        test.assertTrue(moved.getValue(left) == state.getValue(mirror == Mirror.NONE ? left : right),
                                "Reflected bench put arm on wrong end");
                    }
                }
            }
        }
        test.setBlock(CENTER.below(), Blocks.STONE);
        var table = block(TABLE);
        test.setBlock(CENTER, table);
        test.assertTrue(Block.canSupportCenter(level, pos, Direction.UP), "Café table has no solid center");
        for (var decoration : new Block[]{Blocks.LANTERN, Blocks.FLOWER_POT}) {
            test.assertTrue(decoration.defaultBlockState().canSurvive(level, pos.above()), "Unsupported " + decoration);
            test.setBlock(CENTER.above(), decoration);
            var state = test.getBlockState(CENTER);
            test.setBlock(CENTER, state.rotate(level, pos, Rotation.CLOCKWISE_90));
            test.assertBlockPresent(decoration, CENTER.above());
            test.assertTrue(state.getValue(HORIZONTAL_AXIS) != test.getBlockState(CENTER).getValue(HORIZONTAL_AXIS),
                    "Table grain did not turn");
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void benchAgainstWall(GameTestHelper test) {
        var pos = test.absolutePos(CENTER);
        var level = test.getLevel();
        var seat = block(BENCH);
        var floor = Blocks.OAK_SLAB.defaultBlockState();
        test.setBlock(CENTER.below(), floor);
        test.assertTrue(!seat.defaultBlockState().canSurvive(level, pos), "Accepted a floating half-block gap");
        test.setBlock(CENTER.below(), floor.setValue(SlabBlock.TYPE, SlabType.TOP));
        test.assertTrue(seat.defaultBlockState().canSurvive(level, pos), "Rejected a solid slab top");
        test.setBlock(CENTER, seat);
        for (var wall : new BlockPos[]{CENTER.east(), CENTER.west(), CENTER.south()}) {
            test.setBlock(wall, Blocks.STONE);
            test.setBlock(wall.above(), Blocks.STONE);
        }
        var guest = test.makeMockPlayer(GameType.SURVIVAL);
        test.setBlock(CENTER.above(2), floor);
        use(test, CENTER, guest);
        test.assertTrue(!guest.isPassenger() && !SeatBlock.isSeatOccupied(level, pos), "Slab ceiling obstructs the exit");
        test.setBlock(CENTER.above(2), Blocks.AIR);
        var ride = sit(test, CENTER, guest);
        test.setBlock(CENTER, Blocks.AIR);
        test.assertTrue(!guest.isPassenger() && !ride.isAlive() && !SeatBlock.isSeatOccupied(level, pos),
                "Passenger or mount remained after direct replacement");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void extendCafeTable(GameTestHelper test) {
        var table = block(TABLE);
        var positive = BrassCafeTableBlock.Companion.getPOSITIVE();
        var negative = BrassCafeTableBlock.Companion.getNEGATIVE();
        var pos = test.absolutePos(CENTER);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setYRot(90);
        test.setBlock(CENTER.below(), Blocks.STONE);
        test.setBlock(CENTER, table);
        for (var side : new Direction[]{Direction.WEST, Direction.EAST}) {
            var end = CENTER.relative(side);
            test.setBlock(end.below(), Blocks.STONE);
            var ctx = new BlockPlaceContext(player, MAIN_HAND, new ItemStack(table), hit(pos, side));
            var state = table.getStateForPlacement(ctx);
            test.assertTrue(state != null && state.getValue(HORIZONTAL_AXIS) == Direction.Axis.X, "Table did not align");
            test.setBlock(end, state);
            var shape = state.getCollisionShape(test.getLevel(), pos.relative(side));
            test.assertTrue(side == Direction.WEST ? shape.max(Direction.Axis.X) == 1 : shape.min(Direction.Axis.X) == 0,
                    "Tabletop collision does not reach the joint");
        }
        test.assertBlockProperty(CENTER, negative, true);
        test.assertBlockProperty(CENTER, positive, true);
        test.setBlock(CENTER.above(), Blocks.LANTERN);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        AllItems.WRENCH.get().useOn(new UseOnContext(player, MAIN_HAND, hit(pos, Direction.UP)));
        test.assertBlockProperty(CENTER, HORIZONTAL_AXIS, Direction.Axis.Z);
        test.assertBlockProperty(CENTER, positive, false);
        test.assertBlockProperty(CENTER, negative, false);
        test.assertBlockProperty(CENTER.west(), positive, false);
        test.assertBlockProperty(CENTER.east(), negative, false);
        test.assertBlockPresent(Blocks.LANTERN, CENTER.above());
        test.setBlock(CENTER.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, CENTER.above());
        test.assertItemEntityCountIs(table.asItem(), CENTER, 1, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void recoverAndRecolor(GameTestHelper test) {
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var pos = test.absolutePos(CENTER);
        test.setBlock(CENTER.below(), Blocks.STONE);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        for (var id : SEATS) {
            var seat = block(id);
            test.setBlock(CENTER, seat);
            var context = new UseOnContext(player, MAIN_HAND, hit(pos, Direction.UP));
            test.assertTrue(AllItems.WRENCH.get().useOn(context).consumesAction(), "Wrench could not pick up " + id);
            test.assertBlockPresent(Blocks.AIR, CENTER);
            test.assertTrue(player.getInventory().countItem(seat.asItem()) == 1, "Wrench lost or duplicated " + id);
            test.assertItemEntityCountIs(seat.asItem(), CENTER, 1, 0);
            if (id.equals(BENCH)) continue;
            for (var color : new DyeColor[]{DyeColor.RED, DyeColor.CYAN, DyeColor.YELLOW}) {
                var dye = new ItemStack(DyeItem.byColor(color));
                var grid = CraftingInput.of(2, 1, List.of(new ItemStack(seat), dye));
                var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
                var result = recipe.value().assemble(grid, level.registryAccess());
                var target = block(color.getSerializedName() + "_sun_lounger");
                test.assertTrue(result.is(target.asItem()) && result.getCount() == 1, "Dye recipe replaced " + id);
            }
        }
        test.succeed();
    }

    @GameTest(template = "sundeck")
    public static void sundeck(GameTestHelper test) {
        // GameTest's structure block lies one cell below the bottom layer.
        test.runAfterDelay(8, () -> {
            int seats = 0, wet = 0, tables = 0;
            for (int x = 0; x < 12; ++x) for (int z = 0; z < 9; ++z) {
                var pos = new BlockPos(x, 2, z);
                var state = test.getBlockState(pos);
                if (state.getFluidState().isSourceOfType(Fluids.WATER)) wet++;
                if (state.is(block(TABLE))) tables++;
                if (!(state.getBlock() instanceof SeatBlock)) continue;
                var guest = test.makeMockPlayer(GameType.SURVIVAL);
                var mounted = sit(test, pos, guest);
                guest.stopRiding();
                mounted.tick();
                test.assertTrue(!guest.isPassenger() && !mounted.isAlive(), "Mount left at " + pos);
                seats++;
            }
            test.assertTrue(seats == 14 && tables == 4 && wet == 18, "Sundeck lost furniture or leaked water");
            var bench = new BlockPos(3, 2, 1);
            test.assertBlockProperty(bench, PoolBenchBlock.Companion.getLEFT(), true);
            test.assertBlockProperty(bench, PoolBenchBlock.Companion.getRIGHT(), true);
            test.assertBlockProperty(new BlockPos(3, 2, 5), BrassCafeTableBlock.Companion.getPOSITIVE(), true);
            test.assertBlockProperty(new BlockPos(3, 2, 6), BrassCafeTableBlock.Companion.getNEGATIVE(), true);
            test.assertBlockPresent(Blocks.LANTERN, new BlockPos(5, 3, 1));
            test.assertBlockPresent(Blocks.LANTERN, new BlockPos(3, 3, 5));
            test.succeed();
        });
    }
}
