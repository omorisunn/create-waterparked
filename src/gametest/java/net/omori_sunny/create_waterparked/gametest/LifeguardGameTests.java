package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassLifeguardChairBlock;
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock;
import net.omori_sunny.create_waterparked.content.pool.ReelLine;
import net.omori_sunny.create_waterparked.content.pool.ReelPhase;

import java.util.Arrays;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class LifeguardGameTests {
    // Leave the guard a block behind the guide, inside the 5×5 template's barrier.
    private static final BlockPos REEL = new BlockPos(2, 3, 3);
    private static final BlockPos SEAT = new BlockPos(1, 2, 2);
    private static final BooleanProperty DUTY = BrassLifeguardChairBlock.Companion.getON_DUTY();
    private static final EnumProperty<ReelPhase> PHASE = BrassRescueReelBlock.Companion.getPHASE();

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id))
                .orElseThrow();
    }

    private static void use(GameTestHelper test, BlockPos relative, Player player) {
        var pos = test.absolutePos(relative);
        test.useBlock(relative, player, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static void reel(GameTestHelper test) {
        test.setBlock(REEL.below(), Blocks.STONE);
        test.setBlock(REEL, block("brass_rescue_reel"));
    }

    private static void indicator(GameTestHelper test, BlockPos reader) {
        test.setBlock(reader.below(), Blocks.STONE);
        test.setBlock(reader, Blocks.COMPARATOR.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.WEST));
        test.setBlock(reader.east(), Blocks.REDSTONE_LAMP);
    }

    private static Player swimmer(GameTestHelper test, BlockPos feet, int air) {
        var level = test.getLevel();
        if (!test.getBlockState(feet).getFluidState().isSourceOfType(Fluids.WATER)) test.setBlock(feet, Blocks.WATER);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(feet)));
        test.assertTrue(level.addFreshEntity(player), "Could not add swimmer");
        player.baseTick();
        test.assertTrue(player.isInWater(), "Swimmer did not enter the water");
        player.setAirSupply(air);
        return player;
    }

    @GameTest(template = "pool_test")
    public static void dutySignal(GameTestHelper test) {
        var chair = block("brass_lifeguard_chair");
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        var entry = Vec3.atBottomCenterOf(test.absolutePos(SEAT.south()));
        guard.setPos(entry);
        var lamp = SEAT.east(3);
        test.setBlock(SEAT.below(), Blocks.STONE);
        test.setBlock(SEAT.east(), Blocks.STONE);
        indicator(test, SEAT.east(2));
        test.setBlock(SEAT, chair);
        use(test, SEAT, FakePlayerFactory.getMinecraft(test.getLevel()));
        test.assertBlockProperty(SEAT, DUTY, false);
        use(test, SEAT, guard);
        test.assertTrue(guard.getVehicle() instanceof SeatEntity, "No Create seat");
        test.assertBlockProperty(SEAT, DUTY, true);
        // A pasted, idle seat at the same position must not permanently clear a live guard.
        test.setBlock(SEAT, chair.defaultBlockState());
        test.runAfterDelay(8, () -> {
            test.assertBlockProperty(lamp, LIT, true);
            guard.stopRiding();
        });
        test.runAfterDelay(23, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            test.assertBlockProperty(SEAT, DUTY, false);
            use(test, SEAT, guard);
            test.assertBlockProperty(SEAT, DUTY, true);
            guard.setHealth(0);
        });
        test.runAfterDelay(38, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            test.assertBlockProperty(SEAT, DUTY, false);
            guard.stopRiding();
        });
        var next = test.makeMockPlayer(GameType.SURVIVAL);
        next.setPos(entry);
        test.runAfterDelay(42, () -> use(test, SEAT, next));
        test.runAfterDelay(51, () -> {
            test.assertBlockProperty(lamp, LIT, true);
            test.setBlock(SEAT.below(), Blocks.AIR);
            test.assertTrue(test.getBlockState(SEAT).isAir() && !next.isPassenger(), "Broken seat retained its rider");
        });
        test.runAfterDelay(63, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            test.setBlock(SEAT.below(), Blocks.STONE);
            test.setBlock(SEAT, chair.defaultBlockState().setValue(DUTY, true));
        });
        test.runAfterDelay(78, () -> {
            test.assertBlockProperty(SEAT, DUTY, false);
            test.assertBlockProperty(lamp, LIT, false);
            test.succeed();
        });
    }

    private static void aimAndThrow(GameTestHelper test, Player guard, Player swimmer) {
        var ring = ReelLine.Companion.at(test.getLevel(), test.absolutePos(REEL));
        test.assertTrue(ring != null && ring.getOwner() == guard, "Missing held ring");
        guard.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, swimmer.getEyePosition());
        ReelLine.Companion.throwHeld(guard, ring.getId(), ring.getUUID());
        for (int step = 0; step < 25 && ring.isAlive(); step++) ring.tick();
        test.assertTrue(ring.isRemoved(), "Ring did not return");
    }

    @GameTest(template = "pool_test")
    public static void rescueFollowsTheGuardsAim(GameTestHelper test) {
        reel(test);
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        guard.setPos(Vec3.atBottomCenterOf(test.absolutePos(REEL.south())));
        var other = swimmer(test, new BlockPos(4, 2, 2), 1);
        var aimed = swimmer(test, new BlockPos(2, 2, 1), 105);
        try {
            aimed.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 900, 1));
            var before = aimed.position();
            var velocity = aimed.getDeltaMovement();
            use(test, REEL, FakePlayerFactory.getMinecraft(test.getLevel()));
            use(test, REEL, test.makeMockPlayer(GameType.SPECTATOR));
            test.assertBlockProperty(REEL, PHASE, ReelPhase.READY);
            use(test, REEL, guard);
            test.assertBlockProperty(REEL, PHASE, ReelPhase.OUT);
            test.assertTrue(aimed.getAirSupply() == 105 && other.getAirSupply() == 1, "Grabbing cast the ring");
            aimAndThrow(test, guard, aimed);
            test.assertBlockProperty(REEL, PHASE, ReelPhase.REWINDING);
            test.assertTrue(aimed.getAirSupply() == 255 && other.getAirSupply() == 1, "Wrong swimmer or multiple rescues");
            test.assertTrue(before.equals(aimed.position()) && velocity.equals(aimed.getDeltaMovement()), "Pulled a player");
            var active = aimed.getEffect(MobEffects.WATER_BREATHING);
            test.assertTrue(active != null && active.getDuration() == 900 && active.getAmplifier() == 1,
                    "Shortened stronger water breathing");
            use(test, REEL, guard);
            test.setBlock(REEL.west(), Blocks.REDSTONE_BLOCK);
            test.assertBlockProperty(REEL, PHASE, ReelPhase.REWINDING);
        } finally {
            other.discard();
            aimed.discard();
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void rescueRespectsGlass(GameTestHelper test) {
        reel(test);
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        guard.setPos(Vec3.atBottomCenterOf(test.absolutePos(REEL.south())));
        var hidden = swimmer(test, new BlockPos(2, 2, 1), 10);
        var visible = swimmer(test, new BlockPos(4, 2, 1), 110);
        try {
            for (int y = 2; y <= 4; ++y) test.setBlock(new BlockPos(2, y, 2), Blocks.GLASS);
            use(test, REEL, guard);
            aimAndThrow(test, guard, hidden);
            test.assertBlockProperty(REEL, PHASE, ReelPhase.MISSED);
            test.assertTrue(hidden.getAirSupply() == 10 && visible.getAirSupply() == 110,
                    "A blocked throw reached a swimmer or selected a replacement");
        } finally {
            hidden.discard();
            visible.discard();
        }
        test.succeed();
    }

    @GameTest(template = "pool_test", timeoutTicks = 450)
    public static void onlyAManualHitDrivesTheReelComparator(GameTestHelper test) {
        reel(test);
        var source = REEL.west();
        var lamp = REEL.east(2);
        indicator(test, REEL.east());
        test.setBlock(source, Blocks.REDSTONE_BLOCK);
        test.assertBlockProperty(REEL, PHASE, ReelPhase.READY);
        test.runAfterDelay(14, () -> {
            test.assertBlockProperty(lamp, LIT, false);
            var swimmer = swimmer(test, new BlockPos(2, 2, 1), 30);
            try {
                test.setBlock(source, Blocks.AIR);
                test.setBlock(source, Blocks.REDSTONE_BLOCK);
                test.assertBlockProperty(REEL, PHASE, ReelPhase.READY);
                test.assertTrue(swimmer.getAirSupply() == 30, "Pulse launched the ring");
                var guard = test.makeMockPlayer(GameType.SURVIVAL);
                guard.setPos(Vec3.atBottomCenterOf(test.absolutePos(REEL.south())));
                use(test, REEL, guard);
                aimAndThrow(test, guard, swimmer);
                test.assertTrue(swimmer.getAirSupply() == 180, "Direct hit missed swimmer");
            } finally {
                swimmer.discard();
            }
        });
        test.runAfterDelay(25, () -> test.assertBlockProperty(lamp, LIT, true));
        test.runAfterDelay(407, () -> test.assertBlockProperty(REEL, PHASE, ReelPhase.REWINDING));
        test.runAfterDelay(430, () -> {
            test.assertBlockProperty(REEL, PHASE, ReelPhase.READY);
            test.assertBlockProperty(lamp, LIT, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void stationTransforms(GameTestHelper test) {
        var pos = test.absolutePos(SEAT);
        var level = test.getLevel();
        var miner = test.makeMockPlayer(GameType.SURVIVAL);
        for (var name : new String[]{"brass_rescue_reel", "brass_lifeguard_chair"}) {
            var part = block(name);
            test.assertTrue(level.getRecipeManager().byKey(BuiltInRegistries.BLOCK.getKey(part)).isPresent(), "Missing recipe " + name);
            for (var state : part.getStateDefinition().getPossibleStates()) {
                test.assertTrue(!state.hasBlockEntity() && NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),
                        NbtUtils.writeBlockState(state)) == state, "Lost station properties");
                test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos), "Mobile rescue station");
                var drops = Block.getDrops(state, level, pos, null, miner, new ItemStack(Items.IRON_PICKAXE));
                test.assertTrue(drops.size() == 1 && drops.getFirst().is(part.asItem()) && drops.getFirst().getCount() == 1,
                        "Lost or duplicated hardware");
                for (var mirror : Mirror.values()) {
                    var turn = Rotation.CLOCKWISE_90;
                    var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                    var moved = transform.apply(state);
                    test.assertTrue(moved == state.mirror(mirror).rotate(level, pos, turn), "Create transform of " + state);
                    test.assertTrue(moved.getValue(WATERLOGGED) == state.getValue(WATERLOGGED), "Lost water");
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void wetReelAndWrench(GameTestHelper test) {
        var part = block("brass_rescue_reel");
        var wet = part.defaultBlockState().setValue(WATERLOGGED, true);
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        var pos = test.absolutePos(REEL);
        test.assertTrue(!wet.canSurvive(test.getLevel(), pos), "Floating reel");
        test.setBlock(REEL.below(), Blocks.STONE);
        test.setBlock(REEL, wet);
        test.assertBlockProperty(REEL, PHASE, ReelPhase.READY);
        guard.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        var context = new UseOnContext(guard, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        test.assertTrue(AllItems.WRENCH.get().useOn(context).consumesAction(), "Wrench did not turn reel");
        test.assertBlockProperty(REEL, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(REEL, WATERLOGGED, true);
        guard.setShiftKeyDown(true);
        test.assertTrue(AllItems.WRENCH.get().useOn(context).consumesAction(), "Wrench did not recover reel");
        test.assertTrue(test.getBlockState(REEL).is(Blocks.WATER), "Lost the water source");
        test.assertTrue(guard.getInventory().countItem(part.asItem()) == 1, "Lost or doubled reel");
        test.assertItemEntityCountIs(part.asItem(), REEL, 1, 0);
        test.succeed();
    }

    private static void recipe(GameTestHelper test, String name, String... inputs) {
        var level = test.getLevel();
        var stacks = Arrays.stream(inputs).map(i -> i.isEmpty() ? ItemStack.EMPTY : new ItemStack(
                BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(i)).orElseThrow())).toList();
        var grid = CraftingInput.of(3, 3, stacks);
        var craft = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow().value();
        var result = craft.assemble(grid, level.registryAccess());
        test.assertTrue(result.is(block(name).asItem()) && result.getCount() == 1, "Wrong recipe output for " + name);
        test.assertTrue(craft.getRemainingItems(grid).stream().allMatch(ItemStack::isEmpty), "Duplicated part");
    }

    @GameTest(template = "pool_test")
    public static void stationRecipes(GameTestHelper test) {
        var rail = "create_waterparked:brass_pool_railing";
        recipe(test, "brass_lifeguard_chair",
                "", "create_waterparked:red_pool_awning", "",
                "create:brass_nugget", "create_waterparked:slatted_pool_bench", "create:brass_nugget",
                rail, "minecraft:redstone", rail);
        recipe(test, "brass_rescue_reel",
                "", "minecraft:string", "",
                "create:hand_crank", "create_waterparked:rescue_ring", "create:brass_sheet",
                "", rail, "");
        test.succeed();
    }

    @GameTest(template = "driftwater", batch = "lifeguard")
    public static void lookoutRetrofit(GameTestHelper test) {
        // Coordinates include the structure block beneath Driftwater's bottom layer.
        var seat = new BlockPos(38, 7, 21);
        var post = new BlockPos(38, 8, 19);
        var level = test.getLevel();
        var mount = test.absolutePos(post);
        test.assertTrue(test.getBlockState(seat).is(block("red_pool_tile_stairs")), "No Lookout stair");
        test.assertTrue(test.getBlockState(post.below()).is(block("brass_pool_railing")), "No Lookout rail");
        var reel = block("brass_rescue_reel").defaultBlockState();
        test.assertTrue(reel.canSurvive(level, mount), "Reel cannot sit on Lookout's front rail");
        test.setBlock(post, reel);
        test.setBlock(seat, block("brass_lifeguard_chair"));
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        guard.setPos(Vec3.atBottomCenterOf(test.absolutePos(seat.east())));
        use(test, seat, guard);
        test.assertTrue(guard.getVehicle() instanceof SeatEntity, "Cannot sit under Lookout roof");
        var lane = new BlockPos(38, 3, 13);
        var outside = lane.west(3);
        var distant = lane.north(4);
        for (var water : new BlockPos[]{lane, outside, distant}) {
            test.assertTrue(test.getBlockState(water).getFluidState().isSourceOfType(Fluids.WATER), "Missing lane water");
        }
        var swimmer = swimmer(test, lane, 45);
        var wide = swimmer(test, outside, 10);
        var far = swimmer(test, distant, 5);
        try {
            guard.getVehicle().positionRider(guard);
            var eyes = guard.getEyePosition();
            var target = Vec3.atCenterOf(mount).add(.0, .25, .0);
            var hit = level.clip(new ClipContext(eyes, target, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, guard));
            test.assertTrue(eyes.distanceTo(target) < 4.5 && hit.getType() == HitResult.Type.BLOCK &&
                    hit.getBlockPos().equals(mount), "Seated guard cannot reach reel");
            test.assertTrue(reel.useWithoutItem(level, guard, hit).consumesAction(), "Guard could not grab the ring");
            test.assertBlockProperty(post, PHASE, ReelPhase.OUT);
            test.assertTrue(swimmer.getAirSupply() == 45 && wide.getAirSupply() == 10 && far.getAirSupply() == 5,
                    "A seated guard launched without aiming");
            guard.setShiftKeyDown(true);
            ReelLine.Companion.at(level, mount).tick();
            test.assertBlockProperty(post, PHASE, ReelPhase.READY);
        } finally {
            far.discard();
            wide.discard();
            swimmer.discard();
            guard.stopRiding();
        }
        test.succeed();
    }
}
