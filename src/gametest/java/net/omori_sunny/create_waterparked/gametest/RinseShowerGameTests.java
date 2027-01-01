package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.fluids.FluidPropagator;
import com.simibubi.create.content.fluids.pipes.FluidPipeBlock;
import com.simibubi.create.content.fluids.pump.PumpBlockEntity;
import com.simibubi.create.api.schematic.state.SchematicStateFilter;
import com.simibubi.create.content.schematics.SchematicProcessor;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;
import static net.omori_sunny.create_waterparked.content.pool.BrassRinseShowerBlock.Companion;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class RinseShowerGameTests {
    private static final BlockPos HEAD = new BlockPos(2, 4, 2);
    private static final BlockPos FEET = HEAD.below(2);

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", name))
                .orElseThrow();
    }

    private static FluidStack water(int amount) {
        return new FluidStack(Fluids.WATER, amount);
    }

    private static IFluidHandler port(GameTestHelper test) {
        var pipe = test.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(HEAD), Direction.UP);
        test.assertTrue(pipe != null, "No top inlet");
        return pipe;
    }

    private static IFluidHandler setup(GameTestHelper test, int water) {
        test.setBlock(HEAD.south(), Blocks.STONE);
        test.setBlock(FEET.below(), Blocks.STONE);
        test.setBlock(HEAD, block("brass_rinse_shower"));
        var pipe = port(test);
        if (water > 0) test.assertTrue(pipe.fill(water(water), EXECUTE) == water, "Incorrect initial fill");
        return pipe;
    }

    private static int amount(GameTestHelper test) {
        return port(test).getFluidInTank(0).getAmount();
    }

    private static Player visitor(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(FEET)));
        return player;
    }

    private static void use(GameTestHelper test, Player player, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        test.useBlock(HEAD, player);
    }

    private static void assertStatus(GameTestHelper test, int expected, boolean running) {
        test.assertTrue(amount(test) == expected, "Incorrect stored water, expected " + expected + ", got " + amount(test));
        test.assertBlockProperty(HEAD, Companion.getSPRAYING(), running);
        test.assertBlockProperty(HEAD, Companion.getRINSES(), expected / 250);
    }

    @GameTest(template = "pool_test")
    public static void topPortAndPipe(GameTestHelper test) {
        var pipe = setup(test, 0);
        var level = test.getLevel();
        var pos = test.absolutePos(HEAD);
        var state = test.getBlockState(HEAD);
        test.assertTrue(FluidPropagator.hasFluidCapability(level, pos, Direction.UP) &&
                FluidPipeBlock.canConnectTo(level, pos, state, Direction.DOWN), "Create pipe cannot connect from above");
        for (var side : Direction.values()) {
            if (side != Direction.UP) test.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side) == null,
                    "Side port " + side);
        }
        test.assertTrue(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null) == null, "Unsided port");
        var named = water(250);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Test"));
        test.assertTrue(pipe.fill(named, EXECUTE) == 0 && pipe.fill(new FluidStack(Fluids.LAVA, 500), EXECUTE) == 0,
                "Accepted non-plain water");
        test.assertTrue(pipe.fill(water(2_750), SIMULATE) == 2_000 && amount(test) == 0, "Simulation changed tank");
        test.assertTrue(pipe.fill(water(2_750), EXECUTE) == 2_000 && pipe.fill(water(1), EXECUTE) == 0, "Overflow");
        test.assertTrue(state.getAnalogOutputSignal(level, pos) == 15, "Full comparator");
        pipe.getFluidInTank(0).setAmount(1);
        test.assertTrue(pipe.drain(named, EXECUTE).isEmpty() && pipe.drain(1_500, SIMULATE).getAmount() == 1_500 &&
                amount(test) == 2_000, "Mutable or invalid drain");
        test.assertTrue(pipe.drain(water(1_999), EXECUTE).getAmount() == 1_999 &&
                state.getAnalogOutputSignal(level, pos) == 1, "Partial drain");
        test.assertTrue(pipe.drain(Integer.MAX_VALUE, EXECUTE).getAmount() == 1 &&
                state.getAnalogOutputSignal(level, pos) == 0, "Last drop stranded");
        pipe.fill(water(600), EXECUTE);
        test.setBlock(HEAD, Blocks.AIR);
        test.setBlock(HEAD, state);
        test.assertTrue(pipe.drain(100, EXECUTE).isEmpty() && pipe.fill(water(500), EXECUTE) == 0 &&
                pipe.getFluidInTank(0).isEmpty() && amount(test) == 0, "Stale pipe capability");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void bucketTransactions(GameTestHelper test) {
        var pipe = setup(test, 0);
        var player = visitor(test);
        use(test, player, new ItemStack(Items.WATER_BUCKET));
        test.assertTrue(player.getMainHandItem().is(Items.BUCKET), "Water bucket not returned");
        assertStatus(test, 1_000, false);
        pipe.fill(water(1), EXECUTE);
        use(test, player, new ItemStack(Items.WATER_BUCKET));
        test.assertTrue(player.getMainHandItem().is(Items.WATER_BUCKET) && amount(test) == 1_001,
                "Partial transfer consumed a bucket");
        for (int i = 1; i < 36; i++) player.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        use(test, player, new ItemStack(Items.BUCKET, 3));
        test.assertTrue(player.getMainHandItem().getCount() == 3 && amount(test) == 1_001, "Full inventory consumed water");
        test.assertItemEntityNotPresent(Items.WATER_BUCKET);
        player.getInventory().setItem(12, ItemStack.EMPTY);
        test.useBlock(HEAD, player);
        test.assertTrue(player.getMainHandItem().getCount() == 2 && player.getInventory().countItem(Items.WATER_BUCKET) == 1,
                "Stacked buckets did not exchange exactly one");
        assertStatus(test, 1, false);
        test.useBlock(HEAD, player);
        test.assertTrue(player.getMainHandItem().getCount() == 2 && amount(test) == 1, "Partial bucket collected");
        var decorated = new ItemStack(Items.WATER_BUCKET);
        decorated.set(DataComponents.CUSTOM_NAME, Component.literal("Keep this"));
        use(test, player, decorated);
        test.assertTrue(player.getMainHandItem() == decorated && amount(test) == 1, "Decorated bucket lost its components");
        var fake = FakePlayerFactory.getMinecraft(test.getLevel());
        var previous = fake.getMainHandItem();
        try {
            use(test, fake, new ItemStack(Items.WATER_BUCKET));
            test.assertTrue(fake.getMainHandItem().is(Items.WATER_BUCKET) && amount(test) == 1, "Fake player filled tank");
        } finally {
            fake.setItemInHand(InteractionHand.MAIN_HAND, previous);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void safeRinseColumn(GameTestHelper test) {
        setup(test, 1_000);
        var player = visitor(test);
        test.setBlock(HEAD.below(), Blocks.OAK_TRAPDOOR);
        test.useBlock(HEAD, player);
        test.assertTrue(amount(test) == 1_000, "Charged through a trapdoor");
        test.setBlock(HEAD.below(), Blocks.AIR);
        var under = test.spawn(EntityType.PIG, FEET);
        var next = test.spawn(EntityType.PIG, FEET.east());
        under.setRemainingFireTicks(200);
        next.setRemainingFireTicks(200);
        under.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100));
        test.useBlock(HEAD, player);
        test.useBlock(HEAD, player);
        assertStatus(test, 750, true);
        test.assertTrue(!under.isOnFire() && under.hasEffect(MobEffects.MOVEMENT_SPEED) && next.isOnFire(),
                "Rinse missed, removed effects or reached another bay");
        test.setBlock(HEAD.below(), Blocks.STONE);
        under.setRemainingFireTicks(200);
        test.runAfterDelay(7, () -> {
            assertStatus(test, 750, false);
            test.assertTrue(under.isOnFire(), "Rinse passed through an obstruction");
            test.succeed();
        });
    }

    @GameTest(template = "pool_test", timeoutTicks = 80)
    public static void meteredPulse(GameTestHelper test) {
        var pipe = setup(test, 249);
        var wire = HEAD.east();
        test.setBlock(wire, Blocks.REDSTONE_BLOCK);
        test.assertTrue(amount(test) == 249, "Started with too little water");
        pipe.fill(water(751), EXECUTE);
        test.runAfterDelay(7, () -> {
            assertStatus(test, 1_000, false);
            test.setBlock(wire, Blocks.AIR);
            test.setBlock(wire, Blocks.REDSTONE_BLOCK);
            assertStatus(test, 750, true);
            test.runAfterDelay(10, () -> {
                test.setBlock(wire, Blocks.AIR);
                test.setBlock(wire, Blocks.REDSTONE_BLOCK);
                assertStatus(test, 750, true);
            });
            test.runAfterDelay(39, () -> assertStatus(test, 750, true));
            test.runAfterDelay(43, () -> {
                assertStatus(test, 750, false);
                test.assertBlockProperty(HEAD, POWERED, true);
                test.assertTrue(!test.getLevel().getBlockTicks().hasScheduledTick(test.absolutePos(HEAD), block("brass_rinse_shower")),
                        "Idle shower still ticking");
                test.setBlock(wire, Blocks.AIR);
                test.setBlock(wire, Blocks.REDSTONE_BLOCK);
                assertStatus(test, 500, true);
                test.succeed();
            });
        });
    }

    private static void restore(GameTestHelper test, BlockState state, CompoundTag saved) {
        test.setBlock(HEAD, Blocks.AIR);
        test.setBlock(HEAD, state);
        var entity = test.getBlockEntity(HEAD);
        if (saved != null) entity.loadWithComponents(saved.copy(), test.getLevel().registryAccess());
    }

    @GameTest(template = "pool_test", timeoutTicks = 90)
    public static void saveAndSchematic(GameTestHelper test) {
        setup(test, 1_000);
        test.useBlock(HEAD, visitor(test));
        var level = test.getLevel();
        var current = test.getBlockEntity(HEAD);
        var state = test.getBlockState(HEAD);
        var saved = current.saveWithFullMetadata(level.registryAccess());
        var proposed = BlockHelper.prepareBlockEntityData(level, state, current);
        var picked = new ItemStack(state.getBlock());
        current.saveToItem(picked, level.registryAccess());
        test.assertTrue(!picked.has(DataComponents.BLOCK_ENTITY_DATA), "Pick-block copied the tank");
        test.assertTrue(proposed == null || !proposed.contains("WaterMb") && !proposed.contains("RinseUntil"),
                "Cannon copied water or run");
        var record = new StructureTemplate.StructureBlockInfo(test.absolutePos(HEAD), state, saved.copy());
        var processed = SchematicProcessor.INSTANCE.process(level, BlockPos.ZERO, BlockPos.ZERO, record, record,
                new StructurePlaceSettings(), new StructureTemplate());
        test.assertTrue(processed != null, "Schematic lost shower block");
        var filter = (SchematicStateFilter) state.getBlock();
        var dry = filter.filterStates(null, state.setValue(POWERED, true));
        test.assertTrue(dry.getValue(Companion.getRINSES()) == 0 && !dry.getValue(Companion.getSPRAYING())
                && !dry.getValue(POWERED), "Copied shower has a false gauge or trigger");
        test.assertTrue(filter.filterStates(current, dry) == state, "Reprinting erased a running shower");
        current.loadWithComponents(processed.nbt() == null ? new CompoundTag() : processed.nbt().copy(), level.registryAccess());
        assertStatus(test, 750, true);
        test.runAfterDelay(12, () -> restore(test, state, saved));
        test.runAfterDelay(17, () -> assertStatus(test, 750, true));
        test.runAfterDelay(43, () -> {
            assertStatus(test, 750, false);
            restore(test, state, saved);
        });
        test.runAfterDelay(49, () -> {
            assertStatus(test, 750, false);
            restore(test, state, processed.nbt());
        });
        test.runAfterDelay(55, () -> {
            assertStatus(test, 0, false);
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void wallAttachment(GameTestHelper test) {
        var pipe = setup(test, 500);
        var level = test.getLevel();
        var pos = test.absolutePos(HEAD);
        var state = test.getBlockState(HEAD);
        test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos), "Wet tank allowed on a contraption");
        test.setBlock(HEAD.south(), block("brass_changing_partition"));
        test.setBlock(HEAD, Blocks.AIR);
        test.setBlock(HEAD, state);
        test.assertBlockProperty(HEAD.south(), NORTH, true);
        test.assertTrue(pipe.drain(500, EXECUTE).isEmpty(), "Broken fixture drained");
        pipe = port(test);
        pipe.fill(water(123), EXECUTE);
        var player = visitor(test);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        var context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
        AllItems.WRENCH.get().useOn(context);
        test.assertTrue(amount(test) == 123, "Wrench silently discarded water");
        player.setShiftKeyDown(false);
        test.setBlock(HEAD.west(), Blocks.STONE);
        AllItems.WRENCH.get().useOn(context);
        test.assertBlockProperty(HEAD, HORIZONTAL_FACING, Direction.EAST);
        test.assertTrue(amount(test) == 123, "Turning emptied the tank");
        for (var mirror : Mirror.values()) {
            var turn = Rotation.CLOCKWISE_90;
            var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
            test.assertTrue(transform.apply(state) == state.mirror(mirror).rotate(level, pos, turn), "Schematic orientation");
        }
        test.setBlock(HEAD.west(), Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, HEAD);
        test.succeed();
    }

    @GameTest(template = "seabreeze", batch = "rinse_build", timeoutTicks = 90)
    public static void dualRinseBay(GameTestHelper test) {
        // Structure-relative Y starts one block above the GameTest origin.
        var west = new BlockPos(3, 4, 5);
        var east = new BlockPos(7, 4, 5);
        test.runAfterDelay(6, () -> {
            for (var head : new BlockPos[] { west, east }) {
                var pos = test.absolutePos(head);
                var state = test.getBlockState(head);
                test.assertTrue(state.is(block("brass_rinse_shower")) && state.canSurvive(test.getLevel(), pos),
                        "Missing wall fixture");
                test.assertBlockProperty(head, HORIZONTAL_FACING, Direction.NORTH);
                test.assertBlockProperty(head, Companion.getRINSES(), 0);
                test.assertBlockProperty(head.above(), PipeBlock.DOWN, true);
                test.assertBlockProperty(head.above(), PipeBlock.SOUTH, true);
                for (int j = 1; j <= 2; j++) {
                    var at = head.above().south(j);
                    test.assertBlockProperty(at, PipeBlock.NORTH, true);
                    test.assertBlockProperty(at, PipeBlock.SOUTH, true);
                }
                for (int z = 0; z <= 5; z++) {
                    var feet = new BlockPos(head.getX(), 2, z);
                    test.assertTrue(test.getBlockState(feet).isAir() && test.getBlockState(feet.above()).isAir(),
                            "Obstructed bay approach");
                }
                var user = test.makeMockPlayer(GameType.SURVIVAL);
                user.setPos(Vec3.atBottomCenterOf(pos.below(2)));
                user.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
                test.useBlock(head, user);
                test.assertBlockProperty(head, Companion.getRINSES(), 4);
            }
            test.useBlock(west.west(), visitor(test));
            test.assertBlockProperty(west, Companion.getSPRAYING(), true);
            test.assertBlockProperty(west, Companion.getRINSES(), 3);
            test.assertBlockProperty(west.west().south(), LIT, true);
            test.assertBlockProperty(east, Companion.getSPRAYING(), false);
            test.assertBlockProperty(east, Companion.getRINSES(), 4);
            test.assertBlockProperty(east.east().south(), LIT, false);
        });
        test.runAfterDelay(52, () -> {
            test.assertBlockProperty(west, Companion.getSPRAYING(), false);
            test.assertBlockProperty(west.west().south(), LIT, false);
            test.assertBlockProperty(west, Companion.getRINSES(), 3);
            test.assertBlockProperty(east, Companion.getRINSES(), 4);
            test.succeed();
        });
    }

    @GameTest(template = "seabreeze", batch = "rinse_pump", timeoutTicks = 220)
    public static void poweredCreateTransfer(GameTestHelper test) {
        // Replace the last two pipe segments with a test rig entirely inside the structure bounds.
        var east = new BlockPos(7, 4, 5);
        var pump = east.above().south();
        var tank = pump.south();
        var motor = tank.east();
        var wheel = pump.east();
        var level = test.getLevel();
        var at = test.absolutePos(pump);
        test.setBlock(tank, AllBlocks.FLUID_TANK.get());
        test.setBlock(pump, AllBlocks.MECHANICAL_PUMP.get().defaultBlockState().setValue(FACING, Direction.NORTH));
        test.setBlock(wheel, AllBlocks.COGWHEEL.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z));
        test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.NORTH));
        test.runAfterDelay(8, () -> {
            var source = level.getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(tank), Direction.NORTH);
            test.assertTrue(source != null && source.fill(water(250), EXECUTE) == 250, "Cannot charge the Create test tank");
        });
        test.runAfterDelay(98, () -> {
            var source = level.getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(tank), Direction.NORTH);
            var target = level.getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(east), Direction.UP);
            var drive = (PumpBlockEntity) test.getBlockEntity(pump);
            test.assertTrue(drive.getSpeed() != 0, "Mechanical pump is not turning");
            test.assertTrue(source.getFluidInTank(0).isEmpty() && target.getFluidInTank(0).getAmount() == 250,
                    "Create supply failed at " + drive.getSpeed() + " RPM, tank " + source.getFluidInTank(0).getAmount() +
                            ", shower " + target.getFluidInTank(0).getAmount());
            var operator = visitor(test);
            operator.setPos(Vec3.atBottomCenterOf(at.above()));
            operator.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            var hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
            AllItems.WRENCH.get().useOn(new UseOnContext(operator, InteractionHand.MAIN_HAND, hit));
        });
        test.runAfterDelay(196, () -> {
            var source = level.getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(tank), Direction.NORTH);
            var target = level.getCapability(Capabilities.FluidHandler.BLOCK, test.absolutePos(east), Direction.UP);
            test.assertBlockProperty(pump, FACING, Direction.SOUTH);
            test.assertTrue(source.getFluidInTank(0).getAmount() == 250 && target.getFluidInTank(0).isEmpty(),
                    "Reverse pump lost water");
            test.succeed();
        });
    }
}
