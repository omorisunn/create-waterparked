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
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassPoolSignBlock;
import net.omori_sunny.create_waterparked.content.pool.PoolSignSymbol;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class WayfindingGameTests {
    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", path)).orElseThrow();
    }

    private static InteractionResult wrench(Player player, BlockHitResult hit) {
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        return AllItems.WRENCH.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
    }

    @GameTest(template = "pool_test")
    public static void wayfindingTransforms(GameTestHelper test) {
        var symbol = BrassPoolSignBlock.Companion.getSYMBOL();
        for (String id : new String[]{"brass_pool_sign", "floating_lane_rope"}) {
            var block = block(id);
            test.assertTrue(test.getLevel().getRecipeManager().byKey(BuiltInRegistries.BLOCK.getKey(block)).isPresent(),
                    "No survival recipe for " + id);
            for (var state : block.getStateDefinition().getPossibleStates()) {
                var copy = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), NbtUtils.writeBlockState(state));
                test.assertTrue(copy == state && !state.hasBlockEntity(), "State lost during schematic copy " + state);
                var turned = state.rotate(Rotation.CLOCKWISE_90);
                test.assertTrue(turned.rotate(Rotation.COUNTERCLOCKWISE_90) == state, "Irreversible rotation");
                for (var mirror : Mirror.values()) {
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_90, mirror);
                    test.assertTrue(transform.apply(copy) == state.mirror(mirror).rotate(Rotation.CLOCKWISE_90),
                            "Create schematic changed wayfinding state " + state);
                }
                if (state.hasProperty(HORIZONTAL_AXIS)) {
                    test.assertTrue(turned.getValue(HORIZONTAL_AXIS) != state.getValue(HORIZONTAL_AXIS), "Rope did not turn");
                    continue;
                }
                var facing = state.getValue(HORIZONTAL_FACING);
                test.assertTrue(turned.getValue(HORIZONTAL_FACING) == facing.getClockWise(), "Sign did not turn");
                for (var mirror : Mirror.values()) {
                    var reflected = state.mirror(mirror);
                    var expected = mirror == Mirror.NONE ? state.getValue(symbol) : state.getValue(symbol).reflected();
                    test.assertTrue(reflected.getValue(symbol) == expected && reflected.getValue(HORIZONTAL_FACING) == mirror.mirror(facing),
                            "Mirror changed the indicated direction " + state);
                    test.assertTrue(reflected.mirror(mirror) == state, "Double mirror changed sign");
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void signSupportAndSymbols(GameTestHelper test) {
        var sign = block("brass_pool_sign");
        var symbol = BrassPoolSignBlock.Companion.getSYMBOL();
        var pos = new BlockPos(2, 2, 2);
        var absolute = test.absolutePos(pos);
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atCenterOf(absolute).add(0, 0, -1.5));
        player.setYRot(0);
        test.setBlock(pos.below(), block("brass_pool_railing"));
        test.setBlock(pos, Blocks.WATER);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(absolute), Direction.UP, absolute.below(), false);
        var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(sign), hit);
        var state = sign.getStateForPlacement(context);
        test.assertTrue(state != null && state.getValue(ATTACH_FACE) == AttachFace.FLOOR &&
                state.getValue(HORIZONTAL_FACING) == Direction.NORTH && state.getValue(WATERLOGGED),
                "Sign could not mount on a railing in water");
        test.setBlock(pos, state);
        var face = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.NORTH, absolute, false);
        test.assertTrue(state.useWithoutItem(level, player, face).consumesAction(), "Could not read sign");
        test.assertBlockProperty(pos, symbol, PoolSignSymbol.AHEAD);
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK));
        test.assertTrue(state.useWithoutItem(level, player, face) == InteractionResult.PASS, "Changed sign while holding an item");
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        test.assertTrue(state.useWithoutItem(level, player, face).consumesAction(), "Could not change sign");
        test.assertBlockProperty(pos, symbol, PoolSignSymbol.LEFT);
        test.assertBlockProperty(pos, WATERLOGGED, true);
        player.setPos(Vec3.atCenterOf(absolute).add(0, 0, 1.5));
        test.getBlockState(pos).useWithoutItem(level, player, face.withDirection(Direction.SOUTH));
        test.assertBlockProperty(pos, symbol, PoolSignSymbol.SWIMMING);
        player.setShiftKeyDown(false);
        test.assertTrue(wrench(player, face.withDirection(Direction.SOUTH)).consumesAction(), "Wrench could not turn a wet sign");
        test.assertBlockProperty(pos, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(pos, symbol, PoolSignSymbol.SWIMMING);
        test.assertBlockProperty(pos, WATERLOGGED, true);
        test.setBlock(pos.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, pos);
        test.assertItemEntityCountIs(sign.asItem(), pos, 1.0, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void wallAndCeilingSigns(GameTestHelper test) {
        var sign = block("brass_pool_sign");
        var pos = new BlockPos(2, 2, 2);
        var absolute = test.absolutePos(pos);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atCenterOf(absolute).add(0, 0, -1.5));
        player.setYRot(0);
        var face = new BlockHitResult(Vec3.atCenterOf(absolute), Direction.NORTH, absolute, false);

        // With only a wall behind the sign, a wrench must not rotate it into thin air.
        test.setBlock(pos.south(), Blocks.STONE);
        var wallHit = new BlockHitResult(Vec3.atCenterOf(absolute.south()), Direction.NORTH, absolute.south(), false);
        var wall = sign.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(sign), wallHit));
        test.assertTrue(wall != null && wall.getValue(ATTACH_FACE) == AttachFace.WALL, "Cannot mount a wall sign");
        test.setBlock(pos, wall);
        test.assertTrue(wrench(player, face) == InteractionResult.PASS && test.getBlockState(pos) == wall,
                "Wrench ignored missing wall support");
        test.setBlock(pos.south(), Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, pos);

        test.setBlock(pos.above(), Blocks.STONE);
        var ceilingHit = new BlockHitResult(Vec3.atBottomCenterOf(absolute.above()), Direction.DOWN, absolute.above(), false);
        var hanging = sign.getStateForPlacement(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(sign), ceilingHit));
        test.assertTrue(hanging != null && hanging.getValue(ATTACH_FACE) == AttachFace.CEILING, "Cannot hang a ceiling sign");
        test.setBlock(pos, hanging);
        test.assertTrue(wrench(player, face).consumesAction(), "Wrench could not turn a hanging sign");
        test.assertBlockProperty(pos, HORIZONTAL_FACING, Direction.EAST);
        test.setBlock(pos.above(), Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, pos);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void laneRopeWater(GameTestHelper test) {
        var level = test.getLevel();
        var rope = block("floating_lane_rope");
        var surface = new BlockPos(2, 1, 2);
        var pos = surface.above();
        var waterPos = test.absolutePos(surface);
        var absolute = test.absolutePos(pos);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(absolute));
        player.setYRot(0);
        player.setXRot(89);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(rope, 2));
        test.setBlock(surface, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 2));
        test.assertTrue(!rope.defaultBlockState().canSurvive(level, absolute), "Rope attached to flowing water");
        test.setBlock(surface, Blocks.WATER);
        var result = player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
        test.assertTrue(result.getResult().consumesAction() && player.getMainHandItem().getCount() == 1,
                "Surface placement did not consume exactly one rope");
        test.assertBlockPresent(rope, pos);
        test.assertBlockProperty(pos, HORIZONTAL_AXIS, Direction.Axis.Z);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(absolute), Direction.UP, absolute, false);
        test.assertTrue(wrench(player, hit).consumesAction(), "Wrench could not turn rope");
        test.assertBlockProperty(pos, HORIZONTAL_AXIS, Direction.Axis.X);
        var state = test.getBlockState(pos);
        test.assertTrue(state.getCollisionShape(level, absolute).isEmpty(), "Rope blocks swimmers or boats");
        level.destroyBlock(absolute, false);
        test.assertTrue(level.getFluidState(waterPos).isSourceOfType(Fluids.WATER), "Removing rope drained the source");
        test.setBlock(pos, state);
        var bucket = ((BucketPickup) Blocks.WATER).pickupBlock(player, level, waterPos, level.getBlockState(waterPos));
        test.assertTrue(bucket.is(Items.WATER_BUCKET), "Could not collect water under rope");
        test.assertBlockPresent(Blocks.AIR, pos);
        test.assertItemEntityCountIs(rope.asItem(), pos, 1.0, 1);
        test.succeed();
    }
}
