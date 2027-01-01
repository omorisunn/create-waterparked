package net.omori_sunny.create_waterparked.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.foundation.utility.BlockHelper;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock;
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class SpringboardGameTests {
    // The structure's first layer is one block above the GameTest origin.
    private static final BlockPos BASE = new BlockPos(2, 4, 4);
    private static final BlockPos TIP = BASE.east();

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id))
                .orElseThrow();
    }

    private static Block board() {
        return block("brass_springboard");
    }

    private static BlockHitResult hit(GameTestHelper test, BlockPos pos) {
        var absolute = test.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(absolute), Direction.UP, absolute, false);
    }

    private static void stand(GameTestHelper test, Player player) {
        player.setPos(Vec3.atCenterOf(test.absolutePos(TIP)));
        player.setOnGround(true);
        player.setDeltaMovement(Vec3.ZERO);
    }

    private static Player visitor(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        stand(test, player);
        return player;
    }

    private static void forward(Player player, boolean held, int ticksAgo) {
        long tick = player.level().getGameTime() - ticksAgo;
        if (held && DivingPlatform.INSTANCE.session(player) == null)
            DivingPlatform.input(player, 1, DivingPlatform.Action.ENTER, tick);
        var action = held ? DivingPlatform.Action.CHARGE : DivingPlatform.Action.RELEASE;
        DivingPlatform.input(player, 1, action, tick);
    }

    private static Vec3 jump(Player player, int ticks) {
        forward(player, true, ticks);
        forward(player, false, 0);
        return player.getDeltaMovement();
    }

    @GameTest(template = "skipjack", batch = "springboard")
    public static void plungeFlight(GameTestHelper test) {
        var level = test.getLevel();
        var tip = test.absolutePos(TIP);
        var player = visitor(test);
        var rest = test.getBlockState(TIP);
        test.assertTrue(rest.is(board()) && rest.canSurvive(level, tip), "Missing cantilever");
        test.assertTrue(!level.getBlockTicks().hasScheduledTick(tip, board()), "Idle board scheduled work");
        board().stepOn(level, tip, rest, player);
        var loaded = test.getBlockState(TIP);
        test.assertTrue(loaded != rest && player.getDeltaMovement().equals(Vec3.ZERO), "Stepping launched the player");
        test.assertTrue(!loaded.useWithoutItem(level, player, hit(test, TIP)).consumesAction(),
                "Right-click still triggered a launch");
        test.assertTrue(jump(player, 30).y > .7, "Full charge did not launch");
        var rebound = test.getBlockState(TIP);
        test.assertTrue(rebound != loaded && rebound != rest && player.hurtMarked, "Missing rebound or velocity sync");
        var launched = player.getDeltaMovement();
        forward(player, false, 0);
        test.assertTrue(player.getDeltaMovement().equals(launched) && test.getBlockState(TIP) == rebound,
                "Repeated release changed the launch");

        // Exercise vanilla friction, gravity, collision and fluid contact. The mock has no automatic world tick.
        double y = player.getY();
        double x = player.getX();
        double top = y;
        for (int tick = 0; tick < 26 && !player.isInWater(); tick++) {
            player.travel(Vec3.ZERO);
            player.baseTick();
            top = Math.max(top, player.getY());
            test.assertTrue(!player.onGround() && !player.horizontalCollision, "Clipped the pool edge");
        }
        test.assertTrue(top > y + 3 && top < y + 3.6, "Unexpected apex " + (top - y));
        test.assertTrue(player.isInWater() && player.getX() > x + 2 && player.getX() < x + 4.5,
                "Missed the plunge pool, travel " + (player.getX() - x));
        test.assertTrue(player.fallDistance == 0 && player.getHealth() == player.getMaxHealth(), "Hard landing");
        test.runAfterDelay(10, () -> {
            stand(test, player);
            forward(player, false, 0);
            test.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "Spring launched on landing");
        });
        test.runAfterDelay(25, () -> {
            test.assertTrue(test.getBlockState(TIP) == rest && !level.getBlockTicks().hasScheduledTick(tip, board()),
                    "Spring did not settle");
            test.succeed();
        });
    }

    @GameTest(template = "skipjack", batch = "springboard")
    public static void landingConditionsDoNotGateLaunch(GameTestHelper test) {
        var player = visitor(test);
        player.setOnGround(false);
        player.setDeltaMovement(.1, -.9, 0);
        player.fallDistance = 17;
        test.assertTrue(jump(player, 30).equals(new Vec3(.1, -.9, 0)), "Charged while airborne");
        test.assertTrue(player.fallDistance == 17, "Erased fall distance");
        player.fallDistance = 0;
        stand(test, player);
        player.setPos(Vec3.atCenterOf(test.absolutePos(BASE)).add(-.34, 0, 0));
        test.setBlock(BASE.above(3), Blocks.STONE);
        test.setBlock(TIP.east().above(3), Blocks.GLASS);
        test.setBlock(TIP.east(2).below(), Blocks.STONE);
        var swimmer = test.spawn(EntityType.COW, TIP.east(3).below(2));
        var boat = test.spawn(EntityType.BOAT, TIP.east(2));
        var full = jump(player, 95);
        test.assertTrue(full.x > .39 && full.y > .71 && full.z == 0, "Blocked lane vetoed a launch from the base");
        test.assertTrue(test.getBlockState(BASE.above(3)).is(Blocks.STONE), "Altered a real collision block");
        swimmer.discard();
        boat.discard();
        test.succeed();
    }

    @GameTest(template = "skipjack", batch = "springboard")
    public static void chargeFollowsBothHalves(GameTestHelper test) {
        var player = visitor(test);
        for (var hand : InteractionHand.values()) player.setItemInHand(hand, new ItemStack(Items.STICK));
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100));
        player.setPos(Vec3.atCenterOf(test.absolutePos(BASE)));
        forward(player, true, 5);
        player.setPos(Vec3.atCenterOf(test.absolutePos(TIP)));
        forward(player, true, 2);
        forward(player, false, 0);
        var shortHop = player.getDeltaMovement();
        test.assertTrue(shortHop.y > .42 && shortHop.y < .6, "Walking from the base to the tip reset power");
        player.setDeltaMovement(Vec3.ZERO);
        forward(player, false, 0);
        test.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "Launched twice");
        forward(player, true, 30);
        player.setPos(Vec3.atCenterOf(test.absolutePos(BASE.west())));
        forward(player, false, 0);
        test.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "Walked off and still launched");
        var server = new ServerPlayer(test.getLevel().getServer(), test.getLevel(),
                new GameProfile(UUID.randomUUID(), "diver"), ClientInformation.createDefault()) {
            @Override public void displayClientMessage(Component message, boolean actionBar) {}
        };
        stand(test, server);
        var boots = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse("create:copper_diving_boots")).orElseThrow();
        server.setItemSlot(EquipmentSlot.FEET, new ItemStack(boots));
        var full = jump(server, 30);
        test.assertTrue(full.y > shortHop.y && full.x > shortHop.x && server.hurtMarked, "Missing player velocity sync");
        test.succeed();
    }

    private static Player builder(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(BASE.west())));
        player.setYRot(-90);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(board()));
        return player;
    }

    private static boolean place(GameTestHelper test, Player player) {
        var context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit(test, BASE.below()));
        return player.getMainHandItem().useOn(context).consumesAction();
    }

    @GameTest(template = "pool_test")
    public static void twoPartPlacement(GameTestHelper test) {
        test.setBlock(BASE.below(), Blocks.STONE);
        var player = builder(test);
        test.setBlock(TIP, Blocks.STONE);
        test.assertTrue(!place(test, player) && test.getBlockState(BASE).isAir(), "Overwrote a wall");
        test.setBlock(TIP, Blocks.AIR);
        var cow = test.spawn(EntityType.COW, TIP);
        test.assertTrue(!place(test, player), "Placed through a visitor");
        cow.discard();
        var held = player.getMainHandItem();
        held.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(BED_PART, BedPart.HEAD));
        test.assertTrue(!place(test, player), "Placed a detached tip");
        held.remove(DataComponents.BLOCK_STATE);
        test.assertTrue(held.getCount() == 1 && place(test, player) && held.isEmpty(), "Incorrect item cost");
        test.assertBlockProperty(BASE, BED_PART, BedPart.FOOT);
        test.assertBlockProperty(TIP, BED_PART, BedPart.HEAD);
        var level = test.getLevel();
        for (var pos : new BlockPos[] {BASE, TIP}) {
            var state = test.getBlockState(pos);
            test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, test.absolutePos(pos)), "Movable half");
            for (var mirror : Mirror.values()) for (var turn : Rotation.values()) {
                var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                test.assertTrue(transform.apply(state) == state.mirror(mirror).rotate(level, test.absolutePos(pos), turn),
                        "Wrong transformed pair");
            }
        }
        level.destroyBlock(test.absolutePos(TIP), true);
        test.assertTrue(test.getBlockState(BASE).isAir(), "Base survived tip loss");
        test.assertItemEntityCountIs(board().asItem(), BASE, 2, 1);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void copiedRebound(GameTestHelper test) {
        test.setBlock(BASE.below(), Blocks.STONE);
        test.assertTrue(place(test, builder(test)), "Missing template anchor");
        var player = visitor(test);
        var rest = test.getBlockState(TIP);
        test.setBlock(TIP, rest.setValue(BrassSpringboardBlock.Companion.getFLEX(), BrassSpringboardBlock.Flex.REBOUND));
        test.runAfterDelay(22, () -> {
            test.assertTrue(test.getBlockState(TIP) == rest, "Imported state stayed active");
            test.assertTrue(player.getDeltaMovement().equals(Vec3.ZERO), "Imported spring launched by itself");
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void printedAnchor(GameTestHelper test) {
        test.setBlock(BASE.below(), Blocks.STONE);
        var level = test.getLevel();
        var foot = board().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST);
        for (int pass = 0; pass < 2; pass++) {
            BlockHelper.placeSchematicBlock(level, foot, test.absolutePos(BASE), new ItemStack(board()), null);
            test.assertBlockProperty(TIP, BED_PART, BedPart.HEAD);
            test.assertItemEntityCountIs(board().asItem(), BASE, 2, 0);
        }
        var player = builder(test);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        var use = new UseOnContext(player, InteractionHand.MAIN_HAND, hit(test, TIP));
        AllItems.WRENCH.get().useOn(use);
        test.assertTrue(test.getBlockState(BASE) == foot && player.getDeltaMovement().equals(Vec3.ZERO), "Wrench launched");
        player.setShiftKeyDown(true);
        AllItems.WRENCH.get().useOn(use);
        test.assertTrue(test.getBlockState(BASE).isAir() && test.getBlockState(TIP).isAir(), "Incomplete pickup");
        test.assertTrue(player.getInventory().countItem(board().asItem()) == 1, "Duplicated or lost board");
        test.assertItemEntityCountIs(board().asItem(), BASE, 2, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void boardRecovery(GameTestHelper test) {
        var level = test.getLevel();
        var base = new BlockPos(2, 2, 2);
        var pivot = test.absolutePos(base);
        var creative = test.makeMockPlayer(GameType.CREATIVE);
        test.setBlock(base.below(), Blocks.STONE);
        for (var facing : Direction.Plane.HORIZONTAL) {
            var foot = board().defaultBlockState().setValue(HORIZONTAL_FACING, facing);
            BlockHelper.placeSchematicBlock(level, foot, pivot, new ItemStack(board()), null);
            var tip = base.relative(facing);
            var state = test.getBlockState(tip);
            test.assertTrue(state.is(board()) && state.getValue(BED_PART) == BedPart.HEAD, "Misoriented cantilever");
            board().playerWillDestroy(level, test.absolutePos(tip), state, creative);
            level.destroyBlock(test.absolutePos(tip), false);
            test.assertTrue(test.getBlockState(base).isAir(), "Orphaned creative anchor");
            test.assertItemEntityCountIs(board().asItem(), base, 2, 0);
        }
        var anchor = board().defaultBlockState();
        BlockHelper.placeSchematicBlock(level, anchor, pivot, new ItemStack(board()), null);
        level.destroyBlock(pivot, true);
        test.assertTrue(test.getBlockState(base.north()).isAir(), "Floating tip");
        test.assertItemEntityCountIs(board().asItem(), base, 2, 1);
        BlockHelper.placeSchematicBlock(level, anchor, pivot, new ItemStack(board()), null);
        test.setBlock(base.below(), Blocks.AIR);
        test.assertTrue(test.getBlockState(base).isAir() && test.getBlockState(base.north()).isAir(),
                "Board survived loss of support");
        test.assertItemEntityCountIs(board().asItem(), base, 2, 2);

        test.setBlock(base.below(), Blocks.STONE);
        test.setBlock(base.north(), Blocks.DIAMOND_BLOCK);
        BlockHelper.placeSchematicBlock(level, anchor, pivot, new ItemStack(board()), null);
        test.assertTrue(test.getBlockState(base).isAir() && test.getBlockState(base.north()).is(Blocks.DIAMOND_BLOCK),
                "Late schematic overwrote a new occupant");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void handrailSupport(GameTestHelper test) {
        var level = test.getLevel();
        var grate = block("brass_walkway_grate").defaultBlockState();
        test.setBlock(BASE.below(), grate.setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF,
                net.minecraft.world.level.block.state.properties.Half.TOP));
        var rail = block("brass_deck_handrail").defaultBlockState().setValue(WATERLOGGED, true);
        test.setBlock(BASE, rail);
        var pos = test.absolutePos(BASE);
        test.assertTrue(rail.canSurvive(level, pos) && level.getFluidState(pos).isSource(), "Grate rejected handrail");
        for (var mirror : Mirror.values()) for (var turn : Rotation.values()) {
            var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
            test.assertTrue(transform.apply(rail) == rail.mirror(mirror).rotate(level, pos, turn), "Bad handrail transform");
        }
        var player = builder(test);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        var wrench = new UseOnContext(player, InteractionHand.MAIN_HAND, hit(test, BASE));
        var cow = test.spawn(EntityType.COW, BASE);
        AllItems.WRENCH.get().useOn(wrench);
        test.assertTrue(test.getBlockState(BASE) == rail, "Rotated through a cow");
        cow.discard();
        AllItems.WRENCH.get().useOn(wrench);
        test.assertBlockProperty(BASE, HORIZONTAL_FACING, Direction.EAST);
        test.assertBlockProperty(BASE, WATERLOGGED, true);
        test.setBlock(BASE.below(), Blocks.AIR);
        test.assertTrue(!test.getBlockState(BASE).is(rail.getBlock()) && level.getFluidState(pos).isSource(),
                "Unsupported rail or lost water");
        test.succeed();
    }
}
