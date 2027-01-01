package net.omori_sunny.create_waterparked.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class GardensGameTests {
    // Pool NW at (17,0,0). The combined schematic adds a five-block margin on both axes.
    private static BlockPos park(int x, int y, int z) {
        return new BlockPos(x + 5, y + 1, z + 5);
    }

    @GameTest(template = "driftwater", timeoutTicks = 180)
    public static void driftwaterGardens(GameTestHelper test) {
        var lever = park(27, 2, 20);
        test.runAfterDelay(25, () -> {
            test.pullLever(lever);
            for (var x : new int[] {26, 28}) {
                test.assertBlockProperty(park(x, 1, 20), FenceGateBlock.OPEN, true);
                walkNorth(test, x, 28, 12);
            }
            walkNorth(test, 8, 15, 0);
            walkNorth(test, 34, 22, 18);
            test.pullLever(lever);
        });
        test.runAfterDelay(100, () -> {
            int solids = 0;
            int crowns = 0;
            int springs = 0;
            for (var p : BlockPos.betweenClosed(park(-5, 0, -5), park(42, 13, 30))) {
                var state = test.getBlockState(p);
                if (!state.isAir() && !state.is(Blocks.WATER)) solids++;
                if (state.is(BlockTags.LEAVES)) {
                    test.assertTrue(state.getValue(LeavesBlock.PERSISTENT), "Non-persistent foliage at " + p);
                    crowns++;
                }
                if (state.getFluidState().isSourceOfType(Fluids.WATER)) springs++;
                if (p.getZ() < 21 || state.getFluidState().isEmpty()) continue;
                int dx = Math.abs(p.getX() - 13);
                int dz = Math.abs(p.getZ() - 26);
                test.assertTrue(Math.max(dx, dz) < 4 && dx + dz < 6, "Fountain overflow at " + p);
            }
            test.assertTrue(solids == 3289 && crowns == 347, "Garden has " + solids + " solids and " + crowns + " leaves");
            test.assertTrue(springs == 426, "Garden has " + springs + " water sources");
            for (int x : new int[] {26, 28}) test.assertBlockProperty(park(x, 1, 20), FenceGateBlock.OPEN, false);
            test.succeed();
        });
    }

    /** Sweep the full width of a standing player up a flight of steps. */
    private static void walkNorth(GameTestHelper test, int x, int fromZ, int toZ) {
        double feet = 1;
        for (double z = fromZ + .5; z >= toZ + .5; z -= .125) {
            double floor = Double.NEGATIVE_INFINITY;
            double ceiling = Double.POSITIVE_INFINITY;
            for (int cell = (int) Math.floor(z - .3); cell <= (int) Math.floor(z + .3); cell++) {
                for (int y = 0; y <= 5; y++) {
                    var p = park(x, y, cell);
                    var shape = test.getBlockState(p).getCollisionShape(test.getLevel(), test.absolutePos(p));
                    for (var box : shape.toAabbs()) {
                        if (box.maxX <= .2 || box.minX >= .8 || cell + box.minZ >= z + .3 || cell + box.maxZ <= z - .3)
                            continue;
                        if (y + box.maxY <= feet + .6) floor = Math.max(floor, y + box.maxY);
                        else ceiling = Math.min(ceiling, y + box.minY);
                    }
                }
            }
            test.assertTrue(Math.abs(floor - feet) <= .6 && floor + 1.8 <= ceiling,
                    "Obstruction at x=" + x + ", z=" + z + " from " + feet + " to " + floor + " below " + ceiling);
            feet = floor;
        }
    }
}
