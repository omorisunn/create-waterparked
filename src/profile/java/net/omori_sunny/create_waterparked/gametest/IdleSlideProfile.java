package net.omori_sunny.create_waterparked.gametest;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex;
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController;
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation;

/**
 * Opt-in isolated server fixture. The only moving clock is the test world's game time.
 * Keep this class out of normal suites, worlds and production jars.
 */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public final class IdleSlideProfile {
    private static final int STEPS = 5_000;
    private static final int WARMUP = 40;
    private static final int MEASUREMENTS = 21;

    @GameTest(template = "pool_test", timeoutTicks = 200)
    public static void emptyServer(GameTestHelper test) {
        var server = test.getLevel().getServer();
        if (server.getPlayerCount() != 0) throw new IllegalStateException("Expected no players");
        var event = new ServerTickEvent.Post(() -> true, server);
        var clock = (ServerLevelData) server.overworld().getLevelData();
        long startTick = clock.getGameTime();
        int dimensions = 0;
        for (var level : server.getAllLevels()) {
            if (!ServerWaterSimulation.INSTANCE.fields(level).isEmpty() ||
                    !SlideAnchorIndex.INSTANCE.all(level).isEmpty()) {
                throw new IllegalStateException("Expected an empty slide network in " + level.dimension());
            }
            dimensions++;
        }
        var metrics = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (metrics == null || !metrics.isThreadAllocatedMemorySupported() || !metrics.isCurrentThreadCpuTimeSupported()) {
            throw new IllegalStateException("This profile requires CPU and allocation counters on a HotSpot JVM");
        }
        if (!metrics.isThreadAllocatedMemoryEnabled()) metrics.setThreadAllocatedMemoryEnabled(true);
        if (!metrics.isThreadCpuTimeEnabled()) metrics.setThreadCpuTimeEnabled(true);
        var nanos = new long[MEASUREMENTS];
        var bytes = new long[MEASUREMENTS];
        long thread = Thread.currentThread().threadId();
        long tick = startTick;
        try {
            for (int round = -WARMUP; round < MEASUREMENTS; round++) {
                long allocated = metrics.getThreadAllocatedBytes(thread);
                long cpu = metrics.getCurrentThreadCpuTime();
                for (int i = 0; i < STEPS; i++) {
                    clock.setGameTime(++tick);
                    PlayerSlideController.INSTANCE.onServerTick(event);
                }
                cpu = (metrics.getCurrentThreadCpuTime() - cpu) / STEPS;
                allocated = (metrics.getThreadAllocatedBytes(thread) - allocated) / STEPS;
                if (round >= 0) {
                    nanos[round] = cpu;
                    bytes[round] = allocated;
                }
                if (round >= 0 || round % 10 == 0) {
                    System.out.printf("SLIDE_PROFILE round=%d cpu_ns=%d bytes=%d%n", round, cpu, allocated);
                }
            }
        } finally {
            clock.setGameTime(startTick);
        }
        Arrays.sort(nanos);
        Arrays.sort(bytes);
        System.out.printf("SLIDE_PROFILE dimensions=%d players=0 warmup=%d measured=%d cpu_ns=%d bytes=%d%n",
                dimensions, WARMUP * STEPS, MEASUREMENTS * STEPS, nanos[MEASUREMENTS / 2], bytes[MEASUREMENTS / 2]);
        test.succeed();
    }
}
