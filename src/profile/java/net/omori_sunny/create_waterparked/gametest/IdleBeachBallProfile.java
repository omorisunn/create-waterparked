package net.omori_sunny.create_waterparked.gametest;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity;
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes;

/** Opt-in server-thread benchmark of complete, stationary ball ticks. Only
 * invoked by poolIdleProfile. The world's game clock is fixed during sampling. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class IdleBeachBallProfile {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int STEPS = 256;
    private static final int WARMUP = 80;
    private static final int MEASUREMENTS = 31;
    private static final int BALLS = 8;

    private static final class Group {
        private final String name;
        private final BeachBallEntity[] balls = new BeachBallEntity[BALLS];
        private final Vec3[] positions = new Vec3[BALLS];
        private final long[] nanos = new long[MEASUREMENTS];
        private final long[] bytes = new long[MEASUREMENTS];

        Group(String name, ServerLevel level, BlockPos corner, int row, double offset, boolean dry) {
            this.name = name;
            for (int i = 0; i < balls.length; i++) {
                var tile = corner.offset(2 + 3 * (i % 4), 0, row + 2 * (i / 4));
                var ball = new BeachBallEntity(ModEntityTypes.INSTANCE.getBEACH_BALL(), level);
                double depth = level.getFluidState(tile).getHeight(level, tile);
                double settle = i % 2 == 0 ? 0 : .0005;
                positions[i] = Vec3.atBottomCenterOf(tile).add(offset, dry ? 0.0 : depth - .375 + settle, offset);
                ball.setPos(positions[i]);
                if (!level.addFreshEntity(ball)) throw new IllegalStateException("Could not add ball " + i);
                balls[i] = ball;
            }
        }

        Group forceMove() {
            // Exercise the fallback in this same VM, with the same fluid and
            // buoyancy samples. A nonzero stuck multiplier rejects the fast
            // path, but stays below vanilla's 1e-7 squared activation limit.
            for (var ball : balls) ball.makeStuckInBlock(Blocks.WATER.defaultBlockState(), new Vec3(1e-9, 0.0, 0.0));
            return this;
        }

        void run(ThreadMXBean metrics, int round) {
            final long thread = Thread.currentThread().threadId();
            long allocated = metrics.getThreadAllocatedBytes(thread);
            long cpu = metrics.getCurrentThreadCpuTime();
            for (int step = 0; step < STEPS; step++) {
                for (BeachBallEntity ball : balls) {
                    ball.tickCount++;
                    ball.tick();
                }
            }
            cpu = metrics.getCurrentThreadCpuTime() - cpu;
            allocated = metrics.getThreadAllocatedBytes(thread) - allocated;
            if (round >= 0) {
                nanos[round] = cpu / (STEPS * BALLS);
                bytes[round] = allocated / (STEPS * BALLS);
            }
            for (int i = 0; i < balls.length; i++) {
                var ball = balls[i];
                if (!ball.isAlive() || !ball.position().equals(positions[i]) || ball.getDeltaMovement().lengthSqr() > 1e-10) {
                    throw new IllegalStateException(name + " drifted from " + positions[i] + " to " + ball.position() +
                            " with velocity " + ball.getDeltaMovement());
                }
            }
        }

        void report() {
            Arrays.sort(nanos);
            Arrays.sort(bytes);
            int mid = MEASUREMENTS / 2;
            System.out.printf("BALL_PROFILE case=%s balls=%d warmup=%d measured=%d cpu_ns=%d q1=%d q3=%d bytes=%d%n",
                    name, BALLS, BALLS * WARMUP * STEPS, BALLS * MEASUREMENTS * STEPS, nanos[mid],
                    nanos[MEASUREMENTS / 4], nanos[3 * MEASUREMENTS / 4], bytes[mid]);
        }

        void close() {
            for (var ball : balls) ball.discard();
        }
    }

    @GameTest(template = "current_basin", batch = "idle_beach_balls", timeoutTicks = 200)
    public static void steadyPool(GameTestHelper test) {
        var level = test.getLevel();
        var metrics = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (metrics == null || !metrics.isThreadAllocatedMemorySupported() || !metrics.isCurrentThreadCpuTimeSupported()) {
            throw new IllegalStateException("This profile requires CPU and allocation counters on a HotSpot JVM");
        }
        if (!metrics.isThreadAllocatedMemoryEnabled()) metrics.setThreadAllocatedMemoryEnabled(true);
        if (!metrics.isThreadCpuTimeEnabled()) metrics.setThreadCpuTimeEnabled(true);
        var corner = test.absolutePos(new BlockPos(2, 3, 1));
        for (int z = 0; z <= 16; z++) for (int x = 0; x <= 14; x++) {
            var cell = corner.offset(x, 0, z);
            var block = x == 0 || x == 14 || z == 0 || z == 10 ? Blocks.STONE : z < 10 ? Blocks.WATER : Blocks.AIR;
            level.setBlock(cell.below(), Blocks.STONE.defaultBlockState(), FLAGS);
            level.setBlock(cell, block.defaultBlockState(), FLAGS);
            level.setBlock(cell.above(), Blocks.AIR.defaultBlockState(), FLAGS);
        }
        var groups = new Group[]{
                new Group("source", level, corner, 2, 0.0, false),
                new Group("source_with_move", level, corner, 1, 0.0, false).forceMove(),
                new Group("seam", level, corner, 6, .375, false),
                new Group("seam_with_move", level, corner, 5, .375, false).forceMove(),
                new Group("deck", level, corner, 12, 0.0, true)
        };
        try {
            for (int round = -WARMUP; round < MEASUREMENTS; round++) {
                for (int i = 0; i < groups.length; i++) groups[(i + round + WARMUP) % groups.length].run(metrics, round);
            }
            for (var group : groups) group.report();
        } finally {
            for (var group : groups) group.close();
        }
        test.succeed();
    }
}
