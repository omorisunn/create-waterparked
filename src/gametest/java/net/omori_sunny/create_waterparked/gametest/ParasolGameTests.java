package net.omori_sunny.create_waterparked.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;
import com.simibubi.create.content.schematics.SchematicProcessor;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.utility.BlockHelper;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout;
import net.omori_sunny.create_waterparked.content.pool.ParasolMode;
import net.omori_sunny.create_waterparked.content.pool.ParasolPiece;
import net.omori_sunny.create_waterparked.content.pool.ParasolTrim;
import net.omori_sunny.create_waterparked.game.LoadedSignalKt;

import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class ParasolGameTests {
    private static final BlockPos ROOT = new BlockPos(2, 2, 2);
    private static final BlockPos TOP = ROOT.above(2);
    private static final ParasolLayout LAYOUT = ParasolLayout.INSTANCE;
    private static final String STORE = "MountedParasol";

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("create_waterparked", name);
    }

    private static Block stand() {
        return BuiltInRegistries.BLOCK.getOptional(id("brass_parasol_stand")).orElseThrow();
    }

    private static ItemStack parasol() {
        var stack = new ItemStack(BuiltInRegistries.ITEM.getOptional(id("sun_parasol")).orElseThrow());
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Marina · 7"));
        var tag = new CompoundTag();
        tag.putInt("BeachClub", 71);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static Player user(GameTestHelper test, BlockPos pos) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(test.absolutePos(pos.north(2))));
        return player;
    }

    private static Player setup(GameTestHelper test, BlockPos pos) {
        test.setBlock(pos.below(), Blocks.STONE);
        test.setBlock(pos, stand());
        return user(test, pos);
    }

    private static void mount(GameTestHelper test, BlockPos pos, Player player) {
        player.setItemInHand(MAIN_HAND, parasol());
        test.useBlock(pos, player);
        test.assertTrue(player.getMainHandItem().isEmpty(), "Stand did not take the item");
        test.assertBlockProperty(pos, LAYOUT.getMODE(), ParasolMode.FOLDED);
    }

    private static void check(GameTestHelper test, BlockPos pos, ParasolMode mode, ParasolTrim trim) {
        test.assertBlockProperty(pos, LAYOUT.getMODE(), mode);
        test.assertBlockProperty(pos, LAYOUT.getTRIM(), trim);
        for (var part : ParasolPiece.values()) {
            if (part.inMode(mode) != part) continue;
            var cell = part.at(pos);
            test.assertBlockProperty(cell, LAYOUT.getPIECE(), part);
            test.assertBlockProperty(cell, LAYOUT.getTRIM(), trim);
            if (part.getOuter()) {
                var state = test.getBlockState(cell);
                var at = test.absolutePos(cell);
                test.assertTrue(state.getCollisionShape(test.getLevel(), at).isEmpty(), "Solid fabric");
                test.assertTrue(state.getLightBlock(test.getLevel(), at) == 5, "Missing shade");
            }
        }
    }

    @GameTest(template = "pool_test")
    public static void namedParasol(GameTestHelper test) {
        var player = setup(test, ROOT);
        var level = test.getLevel();
        var pos = test.absolutePos(ROOT);
        mount(test, ROOT, player);
        var second = parasol();
        player.setItemInHand(MAIN_HAND, second);
        test.useBlock(ROOT, player);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()), "Second parasol lost");
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        test.useBlock(ROOT.above(), player);
        check(test, ROOT, ParasolMode.OPEN, ParasolTrim.CYAN);
        var unsupported = new ItemStack(Items.BLUE_DYE);
        player.setItemInHand(MAIN_HAND, unsupported);
        test.useBlock(ROOT, player);
        test.assertTrue(unsupported.getCount() == 1, "Unsupported dye consumed");
        var dye = new ItemStack(Items.RED_DYE, 2);
        player.setItemInHand(MAIN_HAND, dye);
        test.useBlock(TOP.south().west(), player);
        check(test, ROOT, ParasolMode.OPEN, ParasolTrim.RED);
        test.useBlock(TOP, player);
        test.assertTrue(dye.getCount() == 1, "Repeated dye was consumed");
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        test.useBlock(ROOT, player);
        check(test, ROOT, ParasolMode.FOLDED, ParasolTrim.RED);
        for (var side : Direction.values())
            test.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side) == null, "Exposed item handler");
        player.setShiftKeyDown(true);
        test.useBlock(TOP, player);
        check(test, ROOT, ParasolMode.EMPTY, ParasolTrim.RED);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()), "Lost name or data components");
        test.assertTrue(test.getBlockState(TOP).isAir() && test.getBlockState(ROOT.above()).isAir(), "Left mast");
        test.assertItemEntityCountIs(parasol().getItem(), ROOT, 2, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void blockedShade(GameTestHelper test) {
        var player = setup(test, ROOT);
        player.setItemInHand(MAIN_HAND, parasol());
        test.setBlock(TOP, Blocks.GLASS);
        test.useBlock(ROOT, player);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()) && test.getBlockState(ROOT.above()).isAir(),
                "Partial installation or lost gear");
        test.setBlock(TOP, Blocks.AIR);
        var passing = test.spawn(EntityType.COW, ROOT.above());
        test.useBlock(ROOT, player);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()), "Installed through a visitor");
        passing.discard();
        test.useBlock(ROOT, player);
        test.assertBlockProperty(ROOT, LAYOUT.getMODE(), ParasolMode.FOLDED);

        var corner = TOP.north().east();
        test.setBlock(corner, Blocks.WATER);
        test.useBlock(ROOT, player);
        test.assertTrue(test.getBlockState(corner).is(Blocks.WATER) && test.getBlockState(TOP.south()).isAir(),
                "Replaced water or left partial canvas");
        test.setBlock(corner, Blocks.AIR);
        test.setBlock(corner.below(), Blocks.OAK_FENCE);
        test.useBlock(ROOT, player);
        test.assertBlockProperty(ROOT, LAYOUT.getMODE(), ParasolMode.FOLDED);
        test.setBlock(corner.below(), Blocks.AIR);
        var tallMob = test.spawn(EntityType.COW, corner.below());
        test.useBlock(ROOT, player);
        test.assertBlockProperty(ROOT, LAYOUT.getMODE(), ParasolMode.FOLDED);
        tallMob.discard();
        test.useBlock(ROOT, player);
        check(test, ROOT, ParasolMode.OPEN, ParasolTrim.CYAN);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void poweredFolds(GameTestHelper test) {
        var player = setup(test, ROOT);
        mount(test, ROOT, player);
        test.useBlock(ROOT, player);
        var wire = ROOT.east();
        test.setBlock(wire, Blocks.REDSTONE_BLOCK);
        test.runAfterDelay(3, () -> {
            check(test, ROOT, ParasolMode.PAUSED, ParasolTrim.CYAN);
            test.assertTrue(test.getBlockState(TOP.west()).isAir(), "Still occupying canopy cells");
            test.useBlock(ROOT, player);
            test.assertBlockProperty(ROOT, LAYOUT.getMODE(), ParasolMode.PAUSED);
            test.setBlock(wire, Blocks.AIR);
        });
        test.runAfterDelay(6, () -> {
            check(test, ROOT, ParasolMode.OPEN, ParasolTrim.CYAN);
            test.setBlock(wire, Blocks.REDSTONE_BLOCK);
        });
        test.runAfterDelay(9, () -> {
            test.setBlock(TOP.east(), Blocks.CHEST);
            test.setBlock(wire, Blocks.AIR);
        });
        test.runAfterDelay(13, () -> {
            check(test, ROOT, ParasolMode.FOLDED, ParasolTrim.CYAN);
            test.assertTrue(test.getBlockState(TOP.east()).is(Blocks.CHEST), "Reopening overwrote a chest");
            test.setBlock(TOP.east(), Blocks.AIR);
            test.setBlock(wire, Blocks.REDSTONE_BLOCK);
        });
        test.runAfterDelay(16, () -> test.setBlock(wire, Blocks.AIR));
        test.runAfterDelay(20, () -> {
            check(test, ROOT, ParasolMode.FOLDED, ParasolTrim.CYAN);
            test.assertTrue(!test.getLevel().getBlockTicks().hasScheduledTick(test.absolutePos(ROOT), stand()),
                    "Idle stand still polling");
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void canopyOwnership(GameTestHelper test) {
        var a = ROOT.west();
        var b = ROOT.east();
        var first = setup(test, a);
        var second = setup(test, b);
        mount(test, a, first);
        mount(test, b, second);
        test.useBlock(a, first);
        test.useBlock(b, second);
        check(test, a, ParasolMode.OPEN, ParasolTrim.CYAN);
        check(test, b, ParasolMode.FOLDED, ParasolTrim.CYAN);
        test.getLevel().destroyBlock(test.absolutePos(b), true);
        check(test, a, ParasolMode.OPEN, ParasolTrim.CYAN);
        test.assertItemEntityCountIs(parasol().getItem(), ROOT, 2, 1);
        test.getLevel().destroyBlock(test.absolutePos(TOP), true);
        test.runAfterDelay(3, () -> {
            check(test, a, ParasolMode.FOLDED, ParasolTrim.CYAN);
            test.assertItemEntityCountIs(parasol().getItem(), ROOT, 2, 1);
            test.getLevel().destroyBlock(test.absolutePos(a.above()), true);
        });
        test.runAfterDelay(7, () -> {
            check(test, a, ParasolMode.EMPTY, ParasolTrim.CYAN);
            var drops = test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(test.absolutePos(ROOT)).inflate(2.5),
                    item -> item.getItem().is(parasol().getItem()));
            test.assertTrue(drops.size() == 2 && drops.stream().allMatch(d -> ItemStack.matches(d.getItem(), parasol())),
                    "Wrong recovery count or changed stack");
            test.succeed();
        });
    }

    @GameTest(template = "pool_test")
    public static void wetStandRecovery(GameTestHelper test) {
        var player = setup(test, ROOT);
        var level = test.getLevel();
        var pos = test.absolutePos(ROOT);
        test.setBlock(ROOT, stand().defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        var fake = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "shade-machine"));
        fake.setItemInHand(MAIN_HAND, parasol());
        test.useBlock(ROOT, fake);
        test.assertTrue(ItemStack.matches(fake.getMainHandItem(), parasol()), "Automation fed a parasol");
        player.setItemInHand(MAIN_HAND, new ItemStack(Items.YELLOW_DYE));
        test.useBlock(ROOT, player);
        mount(test, ROOT, player);
        var mast = pos.above();
        var clone = level.getBlockState(mast).getCloneItemStack(
                new BlockHitResult(Vec3.atCenterOf(mast), Direction.NORTH, mast, false), level, mast, player);
        test.assertTrue(clone.is(stand().asItem()) && !clone.has(DataComponents.BLOCK_ENTITY_DATA), "Picked up stored gear");
        player.setShiftKeyDown(true);
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var wrench = new UseOnContext(player, MAIN_HAND, hit);
        AllItems.WRENCH.get().useOn(wrench);
        test.assertTrue(test.getBlockState(ROOT).is(stand()), "Wrenched through stored gear");
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        test.useBlock(ROOT, player);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()), "Wet retrieval failed");
        player.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        AllItems.WRENCH.get().useOn(wrench);
        test.assertTrue(level.getFluidState(pos).isSource() && player.getInventory().countItem(stand().asItem()) == 1,
                "Wrench lost water or stand");
        var recovered = player.getInventory().items.stream().filter(item -> item.is(stand().asItem())).findFirst().orElseThrow();
        var kept = recovered.get(DataComponents.BLOCK_STATE);
        test.assertTrue(kept != null && kept.get(LAYOUT.getTRIM()) == ParasolTrim.YELLOW &&
                kept.properties().size() == 1, "Wrench should preserve just the trim");
        test.assertItemEntityCountIs(parasol().getItem(), ROOT, 2, 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void schematicAndSave(GameTestHelper test) {
        var player = setup(test, ROOT);
        mount(test, ROOT, player);
        test.useBlock(ROOT, player);
        var level = test.getLevel();
        var pos = test.absolutePos(ROOT);
        var state = test.getBlockState(ROOT);
        var be = test.getBlockEntity(ROOT);
        var snapshot = be.saveWithFullMetadata(level.registryAccess());
        var saved = ItemStack.parse(level.registryAccess(), snapshot.getCompound(STORE)).orElseThrow();
        test.assertTrue(ItemStack.matches(saved, parasol()), "Ordinary save lost custom gear");
        var prepared = BlockHelper.prepareBlockEntityData(level, state, be);
        test.assertTrue(prepared == null || !prepared.contains(STORE), "Cannon copied gear");
        var picked = new ItemStack(stand());
        be.saveToItem(picked, level.registryAccess());
        test.assertTrue(!picked.has(DataComponents.BLOCK_ENTITY_DATA), "Pick-block copied gear");
        var original = new StructureTemplate.StructureBlockInfo(pos, state, snapshot.copy());
        var filtered = SchematicProcessor.INSTANCE.process(level, BlockPos.ZERO, BlockPos.ZERO, original, original,
                new StructurePlaceSettings(), new StructureTemplate());
        test.assertTrue(filtered != null && (filtered.nbt() == null || !filtered.nbt().contains(STORE)),
                "Creative schematic copied gear");
        var copy = ROOT.east(2);
        test.setBlock(copy.below(), Blocks.STONE);
        BlockHelper.placeSchematicBlock(level, state, test.absolutePos(copy), picked, prepared);
        test.assertBlockProperty(copy, LAYOUT.getMODE(), ParasolMode.EMPTY);
        var reset = snapshot.copy();
        reset.put(STORE, new CompoundTag());
        be.loadWithComponents(reset, level.registryAccess());
        test.assertTrue(be.saveWithFullMetadata(level.registryAccess()).getCompound(STORE).isEmpty(), "Clear failed");
        be.loadWithComponents(snapshot, level.registryAccess());
        player.setShiftKeyDown(true);
        test.useBlock(ROOT, player);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), parasol()), "Save/load changed components");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void movingShade(GameTestHelper test) {
        var player = setup(test, ROOT);
        mount(test, ROOT, player);
        test.useBlock(ROOT, player);
        var level = test.getLevel();
        var root = test.absolutePos(ROOT);
        test.assertTrue(!BlockMovementChecks.isMovementAllowed(test.getBlockState(ROOT), level, root), "Movable socket");
        for (var piece : ParasolPiece.values()) {
            if (piece == ParasolPiece.BUNDLE) continue;
            var pos = piece.at(root);
            var state = level.getBlockState(pos);
            test.assertTrue(ItemRequirement.of(state, null).isInvalid(), "Printable helper");
            test.assertTrue(!BlockMovementChecks.isMovementAllowed(state, level, pos), "Movable panel");
            for (var turn : Rotation.values()) for (var mirror : Mirror.values()) {
                var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
                var moved = transform.apply(state);
                test.assertTrue(moved == state.mirror(mirror).rotate(level, pos, turn), "Create transform mismatch");
                var child = transform.apply(pos);
                var expected = transform.apply(root);
                test.assertTrue(moved.getValue(LAYOUT.getPIECE()).root(child).equals(expected), "Wrong transformed owner");
            }
        }
        test.succeed();
    }

    private static void checkSunburst(GameTestHelper test) {
        int materials = 0;
        int water = 0;
        for (var pos : BlockPos.betweenClosed(0, 1, 0, 20, 8, 10)) {
            var state = test.getBlockState(pos);
            if (state.isAir()) continue;
            if (state.is(Blocks.WATER)) {
                test.assertTrue(state.getFluidState().isSource(), "Leaking pool at " + pos);
                water++;
                continue;
            }
            var be = state.hasBlockEntity() ? test.getBlockEntity(pos) : null;
            var cost = ItemRequirement.of(state, be);
            test.assertTrue(!cost.isInvalid() && !cost.isEmpty() && cost.getRequiredItems().size() == 1,
                    "Unexpected Create requirement at " + pos);
            var item = cost.getRequiredItems().getFirst();
            test.assertTrue(item.matches(new ItemStack(state.getBlock())) && item.stack.getCount() == 1,
                    "Unexpected material for " + state);
            materials++;
        }
        test.assertTrue(materials == 375 && water == 30, "Check published Sunburst material counts");
        for (int x = 2; x <= 18; x++) {
            var aisle = new BlockPos(x, 3, 7);
            test.assertTrue(!test.getBlockState(aisle.below()).isAir() && test.getBlockState(aisle).isAir() &&
                    test.getBlockState(aisle.above()).isAir(), "Blocked aisle at " + aisle);
        }
    }

    @GameTest(template = "sunburst", batch = "parasol_island")
    public static void sunburstSeating(GameTestHelper test) {
        test.runAfterDelay(4, () -> {
            checkSunburst(test);
            for (int index = 0; index < 3; index++) {
                var pos = new BlockPos(5 + 5 * index, 3, 5);
                var player = user(test, pos);
                var trim = new ParasolTrim[] {ParasolTrim.RED, ParasolTrim.CYAN, ParasolTrim.YELLOW}[index];
                check(test, pos, ParasolMode.EMPTY, trim);
                mount(test, pos, player);
                test.useBlock(pos, player);
                check(test, pos, ParasolMode.OPEN, trim);
                test.useBlock(pos.west(), player);
                test.assertTrue(player.getVehicle() instanceof SeatEntity, "Canopy blocked a sun lounger");
                player.stopRiding();
                test.assertTrue(!player.isPassenger(), "Could not leave shaded seat");
            }
            test.succeed();
        });
    }

    @GameTest(template = "sunburst", batch = "parasol_boundary", timeoutTicks = 180)
    public static void chunkSeam(GameTestHelper test) {
        var level = test.getLevel();
        // Keep the mast between the two pennant supports for every GameTest batch origin.
        int x = 2;
        while ((test.absolutePos(new BlockPos(x, 6, 5)).getX() & 15) != 15) x++;
        var base = new BlockPos(x, 6, 5);
        var edge = base.above(2).east();
        var player = setup(test, base);
        mount(test, base, player);
        test.useBlock(base, player);
        check(test, base, ParasolMode.OPEN, ParasolTrim.CYAN);
        var panel = test.getBlockState(edge);
        test.runAfterDelay(5, () -> {
            test.assertTrue(level.getBlockTicks().hasScheduledTick(test.absolutePos(edge), panel.getBlock()),
                    "Cross-chunk ownership check missing");
            test.setBlock(base.below(), Blocks.AIR);
            test.assertTrue(test.getBlockState(base).isAir() && test.getBlockState(edge).isAir(), "Floating canopy");
            test.assertItemEntityCountIs(parasol().getItem(), base, 2, 1);
            // Replay the state a neighboring chunk would restore after its stand was removed.
            test.setBlock(edge, panel);
        });
        test.runAfterDelay(135, () -> {
            test.assertTrue(test.getBlockState(edge).isAir(), "Stale cross-chunk fabric survived");
            var far = test.absolutePos(base).east(1_000_000);
            test.assertTrue(!level.isLoaded(far) && LoadedSignalKt.loadedNeighborSignal(level, far) == null && !level.isLoaded(far),
                    "Inspection acquired a chunk");
            test.succeed();
        });
    }
}
