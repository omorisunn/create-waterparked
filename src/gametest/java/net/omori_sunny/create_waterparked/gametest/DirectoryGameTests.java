package net.omori_sunny.create_waterparked.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.schematics.SchematicProcessor;
import com.simibubi.create.foundation.utility.BlockHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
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
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardEntity;
import net.omori_sunny.create_waterparked.content.pool.DirectoryArrow;
import net.omori_sunny.create_waterparked.content.pool.ParkDestination;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import static net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardBlock.Companion;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class DirectoryGameTests {
    private static final BlockPos PIVOT = new BlockPos(2, 2, 2);

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id))
                .orElseThrow();
    }

    private static Block board() { return block("brass_directory_board"); }
    private static Block post() { return block("brass_directory_post"); }

    private static Player builder(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(PIVOT.north(2))));
        return p;
    }

    private static BlockHitResult hit(GameTestHelper test, BlockPos pos, Direction side) {
        var at = test.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(at).relative(side, .5), side, at, false);
    }

    private static boolean use(GameTestHelper test, Player p, BlockPos pos, Direction side) {
        var ctx = new UseOnContext(p, MAIN_HAND, hit(test, pos, side));
        return p.getMainHandItem().getItem().useOn(ctx).consumesAction();
    }

    private static void floor(GameTestHelper test) {
        test.setBlock(PIVOT.below(), post());
        test.setBlock(PIVOT, board());
    }

    private static BrassDirectoryBoardEntity enamel(GameTestHelper test) {
        return test.getBlockEntity(PIVOT);
    }

    private static void dye(GameTestHelper test, Player p) {
        test.getBlockState(PIVOT).useItemOn(p.getMainHandItem(), test.getLevel(), p, MAIN_HAND,
                hit(test, PIVOT, Direction.NORTH));
    }

    @GameTest(template = "pool_test")
    public static void directoryRecipes(GameTestHelper test) {
        var level = test.getLevel();
        var lamp = new ItemStack(block("brass_pool_lamp"));
        var pipe = new ItemStack(block("brass_awning_post"));
        var sign = new ItemStack(block("brass_pool_sign"));
        var nugget = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", "brass_nugget")));
        var empty = ItemStack.EMPTY;
        for (var target : new Block[]{board(), post()}) {
            var grid = target == board()
                    ? CraftingInput.of(3, 3, java.util.List.of(empty, nugget, empty, sign, lamp, sign, empty, nugget, empty))
                    : CraftingInput.of(1, 3, java.util.List.of(pipe, lamp, pipe));
            var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
            var result = recipe.value().assemble(grid, level.registryAccess());
            test.assertTrue(result.is(target.asItem()) && result.getCount() == 2, "Unexpected directory recipe");
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void stackedBrackets(GameTestHelper test) {
        var p = builder(test);
        test.setBlock(PIVOT, post());
        p.setItemInHand(MAIN_HAND, new ItemStack(post()));
        test.assertTrue(use(test, p, PIVOT, Direction.UP), "Cannot extend post");
        test.assertBlockProperty(PIVOT, UP, true);
        test.assertBlockProperty(PIVOT.above(), DOWN, true);
        for (var base : new BlockPos[]{PIVOT, PIVOT.above()}) {
            var sign = base.equals(PIVOT) ? board() : block("brass_pool_sign");
            p.setItemInHand(MAIN_HAND, new ItemStack(sign));
            test.assertTrue(use(test, p, base, Direction.NORTH), "Cannot mount " + sign);
            test.assertBlockPresent(sign, base.north());
            test.assertBlockProperty(base.north(), ATTACH_FACE, AttachFace.WALL);
            test.assertBlockProperty(base.north(), HORIZONTAL_FACING, Direction.NORTH);
            test.assertBlockProperty(base, NORTH, true);
        }
        p.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.assertTrue(!use(test, p, PIVOT.north(), Direction.NORTH), "Wall mount turned");
        test.setBlock(PIVOT, Blocks.AIR);
        test.assertBlockPresent(Blocks.AIR, PIVOT.north());
        test.assertItemEntityCountIs(board().asItem(), PIVOT.north(), 2, 1);
        test.assertBlockPresent(block("brass_pool_sign"), PIVOT.above().north());
        test.assertBlockProperty(PIVOT.above(), DOWN, false);
        test.setBlock(PIVOT.above().north(), Blocks.AIR);
        test.assertBlockProperty(PIVOT.above(), NORTH, false);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void overheadMounts(GameTestHelper test) {
        var p = builder(test);
        p.setXRot(-65);
        for (var beam : new Block[]{block("brass_awning_post"), block("brass_ridge_light"), Blocks.STONE}) {
            var support = beam.defaultBlockState();
            if (support.hasProperty(AXIS)) support = support.setValue(AXIS, Direction.Axis.X);
            test.setBlock(PIVOT.above(), support);
            p.setItemInHand(MAIN_HAND, new ItemStack(board()));
            test.assertTrue(use(test, p, PIVOT.above(), Direction.DOWN), "Beam refused board");
            test.assertBlockProperty(PIVOT, ATTACH_FACE, AttachFace.CEILING);
            test.assertBlockProperty(PIVOT, HORIZONTAL_FACING, Direction.NORTH);
            test.setBlock(PIVOT.above(), Blocks.AIR);
            test.assertBlockPresent(Blocks.AIR, PIVOT);
        }
        test.assertItemEntityCountIs(board().asItem(), PIVOT, 2, 3);
        test.succeed();
    }

    private static InteractionResult read(GameTestHelper test, Player visitor, double offset) {
        var pos = test.absolutePos(PIVOT);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(offset, 0, 0), Direction.NORTH, pos, false);
        return test.getBlockState(PIVOT).useWithoutItem(test.getLevel(), visitor, hit);
    }

    @GameTest(template = "pool_test")
    public static void bothFaces(GameTestHelper test) {
        floor(test);
        var p = builder(test);
        test.assertTrue(read(test, p, .25).consumesAction(), "Cannot read");
        test.assertBlockProperty(PIVOT, Companion.getDESTINATION(), ParkDestination.POOL);
        p.setShiftKeyDown(true);
        for (int i = 0; i < 8; i++) {
            read(test, p, .25);
            test.assertBlockProperty(PIVOT, Companion.getDESTINATION(), ParkDestination.values()[(i + 1) % 8]);
            test.assertBlockProperty(PIVOT, Companion.getARROW(), DirectoryArrow.UP);
        }
        read(test, p, -.25);
        test.assertBlockProperty(PIVOT, Companion.getARROW(), DirectoryArrow.RIGHT);
        p.setPos(Vec3.atBottomCenterOf(test.absolutePos(PIVOT.south(2))));
        read(test, p, -.25);
        test.assertBlockProperty(PIVOT, Companion.getDESTINATION(), ParkDestination.STAIRS);
        read(test, p, .25);
        test.assertBlockProperty(PIVOT, Companion.getARROW(), DirectoryArrow.UP);
        read(test, p, .25);
        test.assertBlockProperty(PIVOT, Companion.getARROW(), DirectoryArrow.LEFT);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void directoryPermissions(GameTestHelper test) {
        floor(test);
        for (var mode : new GameType[]{GameType.ADVENTURE, GameType.SPECTATOR}) {
            var p = test.makeMockPlayer(mode);
            // makeMockPlayer overrides mode queries without populating the vanilla abilities.
            mode.updatePlayerAbilities(p.getAbilities());
            p.setPos(Vec3.atCenterOf(test.absolutePos(PIVOT.north())));
            p.setShiftKeyDown(true);
            test.assertTrue(!read(test, p, .25).consumesAction(), "Protected board changed");
            p.setShiftKeyDown(false);
            p.setItemInHand(MAIN_HAND, new ItemStack(Items.GREEN_DYE));
            dye(test, p);
            test.assertTrue(p.getMainHandItem().getCount() == 1, "Consumed a blocked dye");
        }
        var p = builder(test);
        p.setShiftKeyDown(true);
        p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(Items.STICK));
        test.assertTrue(!read(test, p, -.25).consumesAction(), "Occupied off hand");
        test.assertBlockProperty(PIVOT, Companion.getDESTINATION(), ParkDestination.POOL);
        test.assertTrue(enamel(test).getEnamel() == DyeColor.CYAN, "Unauthorized paint");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void paintedPickup(GameTestHelper test) {
        var p = builder(test);
        test.setBlock(PIVOT.below(), post());
        test.setBlock(PIVOT, Blocks.WATER);
        p.setXRot(60);
        p.setItemInHand(MAIN_HAND, new ItemStack(board()));
        test.assertTrue(use(test, p, PIVOT.below(), Direction.UP), "Wet board refused");
        test.assertBlockProperty(PIVOT, WATERLOGGED, true);
        for (var color : DyeColor.values()) {
            p.setItemInHand(MAIN_HAND, new ItemStack(DyeItem.byColor(color), 2));
            dye(test, p);
            dye(test, p);
            test.assertTrue(enamel(test).getEnamel() == color, "Dye ignored");
            test.assertTrue(p.getMainHandItem().getCount() == 1, "Dye charged twice");
        }
        p.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack());
        test.assertTrue(use(test, p, PIVOT, Direction.NORTH), "Wrench refused");
        test.assertBlockProperty(PIVOT, HORIZONTAL_FACING, Direction.EAST);
        test.assertTrue(enamel(test).getEnamel() == DyeColor.BLACK, "Lost enamel on turn");
        p.setShiftKeyDown(true);
        test.assertTrue(use(test, p, PIVOT, Direction.NORTH), "Cannot collect");
        test.assertBlockPresent(Blocks.WATER, PIVOT);
        test.assertTrue(p.getInventory().countItem(board().asItem()) == 1, "Board refund");
        var recovered = p.getInventory().items.stream().filter(stack -> stack.is(board().asItem())).findFirst().orElseThrow();
        test.assertTrue(recovered.get(DataComponents.BASE_COLOR) == DyeColor.BLACK, "Wrench lost enamel");
        p.setShiftKeyDown(false);
        var stack = recovered.copy();
        recovered.shrink(1);
        p.setItemInHand(MAIN_HAND, stack);
        test.assertTrue(use(test, p, PIVOT.below(), Direction.UP), "Cannot replant");
        test.assertTrue(enamel(test).getEnamel() == DyeColor.BLACK, "Placement lost enamel");
        test.setBlock(PIVOT.below(), Blocks.AIR);
        test.assertBlockPresent(Blocks.WATER, PIVOT);
        var drops = test.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(test.absolutePos(PIVOT)).inflate(1));
        test.assertTrue(drops.size() == 1 && drops.getFirst().getItem().get(DataComponents.BASE_COLOR) == DyeColor.BLACK,
                "Incorrect fall-off drop");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void directorySchematic(GameTestHelper test) {
        floor(test);
        var level = test.getLevel();
        var state = test.getBlockState(PIVOT);
        var paint = enamel(test);
        test.assertTrue(paint.paint(DyeColor.WHITE), "Did not recolor");
        var saved = paint.saveWithFullMetadata(level.registryAccess());
        var proposed = BlockHelper.prepareBlockEntityData(level, state, paint);
        test.assertTrue(proposed != null && proposed.getString("Enamel").equals("white"), "Cannon lost enamel");
        var picked = new ItemStack(board());
        paint.saveToItem(picked, level.registryAccess());
        test.assertTrue(!picked.has(DataComponents.BLOCK_ENTITY_DATA)
                && picked.get(DataComponents.BASE_COLOR) == DyeColor.WHITE, "Pick block copied raw block data");
        var record = new StructureTemplate.StructureBlockInfo(test.absolutePos(PIVOT), state, saved.copy());
        var processed = SchematicProcessor.INSTANCE.process(level, BlockPos.ZERO, BlockPos.ZERO, record, record,
                new StructurePlaceSettings(), new StructureTemplate());
        test.assertTrue(processed != null && processed.nbt() != null
                && processed.nbt().getString("Enamel").equals("white"), "Direct schematic lost enamel");
        var next = PIVOT.east();
        test.setBlock(next.below(), post());
        test.setBlock(next, Blocks.WATER);
        BlockHelper.placeSchematicBlock(level, state, test.absolutePos(next), picked, proposed);
        test.assertBlockProperty(next, WATERLOGGED, true);
        BrassDirectoryBoardEntity copy = test.getBlockEntity(next);
        test.assertTrue(copy.getEnamel() == DyeColor.WHITE, "Cannon printed the wrong background");
        var bad = new CompoundTag();
        bad.putString("Enamel", "missing");
        bad.putString("Text", "ignored");
        paint.loadWithComponents(bad, level.registryAccess());
        var clean = paint.getUpdateTag(level.registryAccess());
        test.assertTrue(clean.size() == 1 && clean.getString("Enamel").equals("cyan"), "Unsafe paint payload");
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void directoryTransforms(GameTestHelper test) {
        for (var turn : Rotation.values()) for (var mirror : Mirror.values()) {
            var transform = new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror);
            for (var side : Direction.Plane.HORIZONTAL) {
                var vector = transform.apply(BlockPos.ZERO.relative(side)).subtract(transform.apply(BlockPos.ZERO));
                var expected = Direction.fromDelta(vector.getX(), 0, vector.getZ());
                var bracket = post().defaultBlockState().setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), true);
                var moved = transform.apply(bracket);
                test.assertTrue(moved.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(expected)), "Unmoved bracket");
                for (var face : AttachFace.values()) for (var arrow : DirectoryArrow.values()) {
                    var state = board().defaultBlockState().setValue(HORIZONTAL_FACING, side)
                            .setValue(ATTACH_FACE, face).setValue(Companion.getDESTINATION(), ParkDestination.FOOD)
                            .setValue(Companion.getARROW(), arrow).setValue(WATERLOGGED, true);
                    var changed = transform.apply(state);
                    test.assertTrue(changed.getValue(HORIZONTAL_FACING) == expected && changed.getValue(ATTACH_FACE) == face
                            && changed.getValue(WATERLOGGED) && changed.getValue(Companion.getDESTINATION()) == ParkDestination.FOOD,
                            "Mount or destination changed");
                    test.assertTrue(changed.getValue(Companion.getARROW()) == (mirror == Mirror.NONE ? arrow : arrow.reflected()),
                            "Mirrored direction changed");
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void unsupportedDirectory(GameTestHelper test) {
        var state = board().defaultBlockState();
        var at = test.absolutePos(PIVOT);
        for (var face : AttachFace.values())
            test.assertTrue(!state.setValue(ATTACH_FACE, face).canSurvive(test.getLevel(), at), "Unsupported mount");
        BlockHelper.placeSchematicBlock(test.getLevel(), state, at, new ItemStack(board()), null);
        test.runAfterDelay(4, () -> {
            test.assertBlockPresent(Blocks.AIR, PIVOT);
            test.succeed();
        });
    }

    @GameTest(template = "compass", batch = "directory")
    public static void compassCourt(GameTestHelper test) {
        test.runAfterDelay(12, () -> {
            var level = test.getLevel();
            int count = 0;
            for (var pos : BlockPos.betweenClosed(0, 1, 0, 16, 8, 12)) {
                var state = test.getBlockState(pos);
                test.assertTrue(state.canSurvive(level, test.absolutePos(pos)), "Unsupported fixture at " + pos);
                if (state.is(board())) count++;
                if (state.is(post())) for (var side : Direction.Plane.HORIZONTAL) {
                    var other = test.getBlockState(pos.relative(side));
                    var supported = other.is(board()) && other.getValue(ATTACH_FACE) == AttachFace.WALL
                            && other.getValue(HORIZONTAL_FACING) == side;
                    test.assertTrue(state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side)) == supported,
                            "Bracket at " + pos);
                }
            }
            test.assertTrue(count == 11, "Missing boards in the plaza");
            var colors = new DyeColor[]{DyeColor.CYAN, DyeColor.BLUE, DyeColor.YELLOW};
            var directions = new DirectoryArrow[]{DirectoryArrow.LEFT, DirectoryArrow.UP, DirectoryArrow.RIGHT};
            for (int i = 0; i < 3; i++) {
                var pos = new BlockPos(i + 7, 5, 9);
                BrassDirectoryBoardEntity panel = test.getBlockEntity(pos);
                test.assertTrue(panel.getEnamel() == colors[i], "Wrong enamel at " + pos);
                test.assertBlockProperty(pos, Companion.getARROW(), directions[i]);
            }
            for (int y = 2; y <= 4; y++) {
                for (int x = 0; x <= 16; x++) for (int z = 5; z <= 7; z++)
                    test.assertBlockPresent(Blocks.AIR, new BlockPos(x, y, z));
                for (int x = 7; x <= 9; x++) for (int z = 3; z <= 12; z++)
                    test.assertBlockPresent(Blocks.AIR, new BlockPos(x, y, z));
            }
            test.succeed();
        });
    }
}
